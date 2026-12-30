package com.praiseview.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.EdECPoint;
import java.security.spec.EdECPublicKeySpec;
import java.security.spec.NamedParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Handles online activation, signed local receipts and periodic online revalidation. */
public final class LicenseService {
    public enum State { NOT_LICENSED, LICENSED, GRACE, EXPIRED }

    public record Status(State state, String parishName, String message, Instant nextCheckAt, Instant graceUntil) {
        public boolean permitsLicensedFeatures() { return state == State.LICENSED || state == State.GRACE; }
    }

    private static final String WORKER_URL = "https://praiseview-licensing.fernandes-jason120.workers.dev";
    private static final String PUBLIC_JWK_X = "Ew2t6Lt1XXLsvLEe6Eitkhw1ezmHkf52qvUEudmjhkU";
    private static final String ISSUER = "praiseview-licensing";
    private static final long CHECK_INTERVAL_SECONDS = 30L * 24 * 60 * 60;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).build();
    private static final Path DATA_DIRECTORY = appDataDirectory();
    private static final Path INSTALLATION_ID_FILE = DATA_DIRECTORY.resolve("installation.id");
    private static final Path RECEIPT_FILE = DATA_DIRECTORY.resolve("license-receipt.jwt");

    public Status status() {
        try {
            String token = readReceipt();
            if (token == null) return notLicensed("No license has been activated on this computer.");
            JsonNode payload = verifyAndReadPayload(token);
            if (payload == null) return notLicensed("The saved license receipt is invalid.");
            if (!installationId().equals(payload.path("installationId").asText())) {
                return notLicensed("The saved license belongs to another installation.");
            }
            String parish = payload.path("parishName").asText("Parish");
            Instant next = Instant.parse(payload.path("nextCheckAt").asText());
            Instant grace = Instant.parse(payload.path("graceUntil").asText());
            Instant now = Instant.now();
            if (!now.isAfter(next)) return new Status(State.LICENSED, parish, "Licensed to " + parish, next, grace);
            if (!now.isAfter(grace)) return new Status(State.GRACE, parish, "Licensed to " + parish + " · reconnect to refresh", next, grace);
            return new Status(State.EXPIRED, parish, "License check overdue · licensed features unavailable", next, grace);
        } catch (Exception e) {
            return notLicensed("License status could not be read.");
        }
    }

    public boolean checkIsDue() {
        Status current = status();
        return current.nextCheckAt() != null && Instant.now().isAfter(current.nextCheckAt());
    }

    public String parishId() {
        try { JsonNode payload=verifyAndReadPayload(readReceipt()); return payload==null?"":payload.path("parishId").asText(""); }
        catch(Exception ignored) { return ""; }
    }

    public Status activate(String licenseCode) throws Exception {
        if (licenseCode == null || !licenseCode.trim().matches("(?i)[A-Z2-9]{4}(?:-[A-Z2-9]{4}){3}")) {
            throw new IllegalArgumentException("Enter the 16-character license code in XXXX-XXXX-XXXX-XXXX format.");
        }
        ObjectNode request = MAPPER.createObjectNode();
        request.put("licenseCode", licenseCode.trim().toUpperCase());
        request.put("installationId", installationId());
        request.put("installationName", computerName());
        String receipt = post("/v1/license/activate", request).path("receipt").asText(null);
        storeVerifiedReceipt(receipt);
        return status();
    }

    public Status refreshIfDue() throws Exception {
        if (!checkIsDue()) return status();
        String receipt = readReceipt();
        ObjectNode request = MAPPER.createObjectNode();
        request.put("receipt", receipt);
        String renewed = post("/v1/license/check", request).path("receipt").asText(null);
        storeVerifiedReceipt(renewed);
        return status();
    }

    public void releaseCurrentInstallation() throws Exception {
        String receipt = readReceipt();
        if (receipt == null || verifyAndReadPayload(receipt) == null) throw new IllegalStateException("There is no valid license receipt to release.");
        ObjectNode request = MAPPER.createObjectNode();
        request.put("receipt", receipt);
        post("/v1/license/release", request);
        Files.deleteIfExists(RECEIPT_FILE);
    }

    public JsonNode pushLibraryChange(String type, String id, String payload, boolean deleted, int baseRevision, String mutationId) throws Exception {
        String receipt=readReceipt();
        ObjectNode body=MAPPER.createObjectNode(); body.put("receipt",receipt);
        ObjectNode change=body.putObject("change"); change.put("itemType",type); change.put("itemId",id); change.put("payload",payload);
        change.put("deleted",deleted); change.put("baseRevision",baseRevision); change.put("mutationId",mutationId);
        return post("/v1/library/push",body);
    }

    public JsonNode pullLibraryChanges(long cursor) throws Exception {
        ObjectNode body=MAPPER.createObjectNode(); body.put("receipt",readReceipt()); body.put("cursor",cursor);
        return post("/v1/library/pull",body);
    }

    public JsonNode listCloudServices() throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("receipt", readReceipt());
        return post("/v1/services/list", body);
    }

    public JsonNode getCloudService(String serviceId) throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("receipt", readReceipt());
        body.put("serviceId", serviceId);
        return post("/v1/services/get", body);
    }

    public JsonNode saveCloudService(String serviceId, String revisionId, String name, long expectedRevision,
                                     String snapshot, ArrayNode images) throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("receipt", readReceipt());
        body.put("serviceId", serviceId);
        body.put("revisionId", revisionId);
        body.put("name", name);
        body.put("expectedRevision", expectedRevision);
        body.put("snapshot", snapshot);
        body.set("images", images);
        return post("/v1/services/save", body);
    }

    public void uploadCloudServiceImage(String serviceId, String revisionId, String sha256,
                                        Path imageFile, String contentType) throws Exception {
        String receipt = readReceipt();
        if (receipt == null) throw new IOException("Activate a parish license before saving a cloud service.");
        final int chunkBytes = 1_000_000;
        byte[] image = Files.readAllBytes(imageFile);
        int chunkCount = (image.length + chunkBytes - 1) / chunkBytes;
        for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
            int start = chunkIndex * chunkBytes;
            int end = Math.min(image.length, start + chunkBytes);
            byte[] chunk = java.util.Arrays.copyOfRange(image, start, end);
            HttpRequest request = HttpRequest.newBuilder(URI.create(WORKER_URL + "/v1/services/image/upload/"
                            + serviceId + "/" + revisionId + "/" + sha256 + "/" + chunkIndex + "/" + chunkCount))
                    .timeout(Duration.ofSeconds(45))
                    .header("X-PraiseView-Receipt", receipt)
                    .header("Content-Type", "application/octet-stream")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(chunk))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            ensureSuccess(response.statusCode(), response.body());
        }
    }

    public byte[] downloadCloudServiceImage(String serviceId, String sha256) throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("receipt", readReceipt());
        body.put("serviceId", serviceId);
        body.put("sha256", sha256);
        HttpRequest request = HttpRequest.newBuilder(URI.create(WORKER_URL + "/v1/services/image/download"))
                .timeout(Duration.ofMinutes(2))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)))
                .build();
        HttpResponse<byte[]> response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            ensureSuccess(response.statusCode(), new String(response.body(), StandardCharsets.UTF_8));
        }
        return response.body();
    }

    private JsonNode post(String path, JsonNode body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(WORKER_URL + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        JsonNode result = MAPPER.readTree(response.body());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException(errorMessage(response.statusCode(), result));
        }
        return result;
    }

    private void ensureSuccess(int statusCode, String body) throws IOException {
        if (statusCode >= 200 && statusCode < 300) return;
        JsonNode result;
        try { result = MAPPER.readTree(body); }
        catch (Exception ignored) { result = MAPPER.createObjectNode(); }
        throw new IOException(errorMessage(statusCode, result));
    }

    private static String errorMessage(int statusCode, JsonNode result) {
        String reason = result.path("error").asText("request_failed");
        return switch (reason) {
            case "invalid_license" -> "That license code was not recognized or is no longer active.";
            case "installation_limit_reached" -> "This parish has used all available computer installations.";
            case "invalid_receipt", "installation_not_active" -> "This computer's license could not be renewed. Activate it again or contact support.";
            case "service_unavailable" -> serviceFailureMessage(result.path("diagnostic").asText("worker_internal_error"));
            case "invalid_request" -> "The license request was rejected. Check that the code is in XXXX-XXXX-XXXX-XXXX format.";
            case "library_conflict" -> "Another computer has a newer version of this library item. Your local copy is safe; sync stopped so it will not overwrite the parish copy.";
            case "service_conflict" -> "This cloud service was updated on another computer. Reload it before saving your changes.";
            case "service_images_too_large" -> "The service images exceed the 25 MB cloud limit.";
            case "invalid_image", "invalid_image_chunk", "invalid_image_manifest", "service_image_missing" -> "One of the service images could not be uploaded. Check that the image files still exist and try again.";
            case "service_not_found" -> "That cloud service is no longer available. It may have expired or been removed.";
            default -> "License or cloud service request failed (HTTP " + statusCode + ", " + reason + "). Check the connection and try again.";
        };
    }

    private static String serviceFailureMessage(String diagnostic) {
        return switch (diagnostic) {
            case "github_app_pem_missing_header_or_footer" -> "The Worker secret is missing the PEM BEGIN/END lines. Re-enter the complete downloaded .pem file.";
            case "github_app_pem_invalid_base64" -> "The Worker secret contains invalid PEM text. Paste the downloaded .pem file exactly, without added backslashes or quotes.";
            case "github_app_pem_unsupported_type" -> "The Worker secret is not a supported GitHub App RSA private key. Use the .pem file downloaded from the GitHub App settings.";
            case "github_app_pem_invalid_der" -> "The PEM text was read, but its RSA key data is invalid. Download a fresh GitHub App private key and update the Worker secret.";
            case "github_app_private_key_invalid" -> "The Worker could not read its GitHub App private key. Replace the secret with the complete downloaded .pem file.";
            case "github_app_auth_failed" -> "The PEM parsed, but GitHub rejected the App credentials. Check that the App ID and Installation ID belong to this app and that it is installed on the private registry repository.";
            case "github_app_config_missing" -> "A GitHub App setting is missing from the Worker secrets. Check the App ID, Installation ID, and private key secrets.";
            case "registry_read_failed" -> "GitHub authentication worked, but the Worker could not read licenses.json. Check the app installation and repository permissions.";
            case "registry_config_missing" -> "The Worker is missing its private registry repository settings.";
            case "remote_database_migration_missing" -> "The remote D1 tables are missing. Run the remote database migration from the licensing folder.";
            case "license_signing_key_invalid" -> "The Worker could not use its license signing key. Check LICENSE_SIGNING_PRIVATE_JWK.";
            default -> "The licensing Worker reported " + diagnostic + ". Check the Worker deployment and configuration.";
        };
    }

    private void storeVerifiedReceipt(String token) throws Exception {
        JsonNode payload = verifyAndReadPayload(token);
        if (payload == null || !installationId().equals(payload.path("installationId").asText())) {
            throw new IOException("The licensing service returned an invalid receipt.");
        }
        Files.createDirectories(DATA_DIRECTORY);
        Path temp = RECEIPT_FILE.resolveSibling(RECEIPT_FILE.getFileName() + ".tmp");
        Files.writeString(temp, token, StandardCharsets.US_ASCII);
        try {
            Files.move(temp, RECEIPT_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException unsupported) {
            Files.move(temp, RECEIPT_FILE, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private JsonNode verifyAndReadPayload(String token) throws Exception {
        if (token == null || token.length() > 8192) return null;
        String[] parts = token.split("\\.");
        if (parts.length != 3) return null;
        JsonNode header = MAPPER.readTree(decode(parts[0]));
        JsonNode payload = MAPPER.readTree(decode(parts[1]));
        if (!"EdDSA".equals(header.path("alg").asText()) || !"JWT".equals(header.path("typ").asText())
                || !ISSUER.equals(payload.path("iss").asText()) || !"active".equals(payload.path("status").asText())) return null;
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey());
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        return verifier.verify(decode(parts[2])) ? payload : null;
    }

    private static java.security.PublicKey publicKey() throws Exception {
        byte[] encoded = Base64.getUrlDecoder().decode(PUBLIC_JWK_X);
        boolean xOdd = (encoded[encoded.length - 1] & 0x80) != 0;
        encoded[encoded.length - 1] &= 0x7f;
        byte[] bigEndian = new byte[encoded.length];
        for (int i = 0; i < encoded.length; i++) bigEndian[i] = encoded[encoded.length - 1 - i];
        BigInteger y = new BigInteger(1, bigEndian);
        EdECPublicKeySpec spec = new EdECPublicKeySpec(NamedParameterSpec.ED25519, new EdECPoint(xOdd, y));
        return KeyFactory.getInstance("Ed25519").generatePublic(spec);
    }

    private String installationId() throws IOException {
        Files.createDirectories(DATA_DIRECTORY);
        if (Files.exists(INSTALLATION_ID_FILE)) {
            String existing = Files.readString(INSTALLATION_ID_FILE, StandardCharsets.US_ASCII).trim();
            if (!existing.isBlank()) return existing;
        }
        String created = UUID.randomUUID().toString();
        Files.writeString(INSTALLATION_ID_FILE, created, StandardCharsets.US_ASCII);
        return created;
    }

    private String readReceipt() throws IOException {
        return Files.exists(RECEIPT_FILE) ? Files.readString(RECEIPT_FILE, StandardCharsets.US_ASCII).trim() : null;
    }

    private static String computerName() {
        String name = System.getenv("COMPUTERNAME");
        return name == null || name.isBlank() ? "PraiseView computer" : name;
    }

    private static byte[] decode(String value) { return Base64.getUrlDecoder().decode(value); }
    private static Status notLicensed(String message) { return new Status(State.NOT_LICENSED, "", message, null, null); }

    private static Path appDataDirectory() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) return Path.of(localAppData, "PraiseView");
        return Path.of(System.getProperty("user.home"), "AppData", "Local", "PraiseView");
    }
}

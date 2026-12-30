package com.praiseview.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.praiseview.model.MediaItem;
import com.praiseview.model.ServiceItem;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Transfers parish service snapshots and image assets through the licensed Worker API. */
public final class CloudServiceClient {
    public static final long MAX_IMAGE_BYTES = 20L * 1024 * 1024;
    public static final long MAX_SERVICE_IMAGE_BYTES = 25L * 1024 * 1024;
    private static final int MAX_IMAGE_COUNT = 64;
    private static final int MAX_SNAPSHOT_BYTES = 1_500_000;
    private static final String IMAGE_REFERENCE_PREFIX = "praiseview-cloud-image:";
    private static final Path CLOUD_IMAGE_DIRECTORY = appDataDirectory().resolve("cloud-services");

    public record CloudServiceSummary(String id, String name, long revision, Instant updatedAt, Instant expiresAt) {
        @Override public String toString() {
            return name + " · updated " + updatedAt + " · expires " + expiresAt;
        }
    }

    public record LoadedCloudService(CloudServiceSummary summary, List<ServiceItem> items) {}

    private record ImageAsset(String hash, String name, long size, String contentType, Path file) {}

    private final LicenseService license;
    private final ObjectMapper mapper = new ObjectMapper();

    public CloudServiceClient(LicenseService license) {
        this.license = license;
    }

    public List<CloudServiceSummary> list() throws Exception {
        JsonNode response = license.listCloudServices();
        List<CloudServiceSummary> services = new ArrayList<>();
        for (JsonNode service : response.path("services")) {
            services.add(new CloudServiceSummary(
                    service.path("service_id").asText(),
                    service.path("name").asText("Service"),
                    service.path("revision").asLong(),
                    Instant.parse(service.path("updated_at").asText()),
                    Instant.parse(service.path("expires_at").asText())));
        }
        return services;
    }

    public CloudServiceSummary save(String serviceId, long expectedRevision, String name,
                                    List<ServiceItem> serviceItems) throws Exception {
        String revisionId = UUID.randomUUID().toString();
        JsonNode snapshot = mapper.valueToTree(new ArrayList<>(serviceItems));
        Map<String, ImageAsset> images = new LinkedHashMap<>();
        long totalBytes = 0;
        for (int index = 0; index < serviceItems.size(); index++) {
            ServiceItem item = serviceItems.get(index);
            if (item == null || !(item.getContent() instanceof MediaItem media) || media.getMediaType() != MediaItem.MediaType.IMAGE) continue;
            if (media.getFilePath() == null || media.getFilePath().isBlank()) {
                throw new IOException("Image file is unavailable: " + media.getTitle());
            }
            Path imageFile = Path.of(media.getFilePath());
            if (!Files.isRegularFile(imageFile) || !Files.isReadable(imageFile)) {
                throw new IOException("Image file is unavailable: " + imageFile.getFileName());
            }
            long size = Files.size(imageFile);
            if (size < 1 || size > MAX_IMAGE_BYTES) {
                throw new IOException("Image " + imageFile.getFileName() + " exceeds the 20 MB cloud image limit.");
            }
            String hash = sha256(imageFile);
            ImageAsset asset = images.get(hash);
            if (asset == null) {
                asset = new ImageAsset(hash, imageFile.getFileName().toString(), size, contentType(imageFile), imageFile);
                images.put(hash, asset);
                totalBytes += size;
            }
            JsonNode serviceItemNode = snapshot.get(index);
            JsonNode contentNode = serviceItemNode == null ? null : serviceItemNode.get("content");
            if (!(contentNode instanceof ObjectNode content)) throw new IOException("Could not prepare the service image reference.");
            content.put("filePath", IMAGE_REFERENCE_PREFIX + hash);
        }
        if (images.size() > MAX_IMAGE_COUNT) throw new IOException("A cloud service can contain up to 64 images.");
        if (totalBytes > MAX_SERVICE_IMAGE_BYTES) throw new IOException("The service images exceed the 25 MB cloud limit.");
        String snapshotJson = mapper.writeValueAsString(snapshot);
        if (snapshotJson.getBytes(StandardCharsets.UTF_8).length > MAX_SNAPSHOT_BYTES) {
            throw new IOException("The service data exceeds the 1.5 MB cloud limit.");
        }

        ArrayNode manifest = mapper.createArrayNode();
        for (ImageAsset image : images.values()) {
            license.uploadCloudServiceImage(serviceId, revisionId, image.hash(), image.file(), image.contentType());
            ObjectNode metadata = manifest.addObject();
            metadata.put("sha256", image.hash());
            metadata.put("name", image.name());
            metadata.put("size", image.size());
            metadata.put("contentType", image.contentType());
        }
        JsonNode saved = license.saveCloudService(serviceId, revisionId, name, expectedRevision, snapshotJson, manifest);
        return new CloudServiceSummary(serviceId, saved.path("name").asText(name), saved.path("revision").asLong(),
                Instant.parse(saved.path("updatedAt").asText()), Instant.parse(saved.path("expiresAt").asText()));
    }

    public LoadedCloudService load(String serviceId) throws Exception {
        JsonNode response = license.getCloudService(serviceId);
        String snapshotJson = response.path("snapshot").asText(null);
        if (snapshotJson == null) throw new IOException("The cloud service did not include its service data.");
        Map<String, Path> localImages = new LinkedHashMap<>();
        for (JsonNode image : response.path("images")) {
            String hash = image.path("sha256").asText();
            String name = image.path("name").asText("image");
            if (!hash.matches("(?i)[a-f0-9]{64}")) throw new IOException("The cloud service contains an invalid image reference.");
            Path imagePath = localImagePath(hash.toLowerCase(), name);
            if (!Files.isRegularFile(imagePath) || !sha256(imagePath).equalsIgnoreCase(hash)) {
                byte[] bytes = license.downloadCloudServiceImage(serviceId, hash);
                if (bytes.length != image.path("size").asLong() || !sha256(bytes).equalsIgnoreCase(hash)) {
                    throw new IOException("A downloaded service image failed its integrity check: " + name);
                }
                Files.createDirectories(imagePath.getParent());
                Path temporary = imagePath.resolveSibling(imagePath.getFileName() + ".download");
                Files.write(temporary, bytes);
                try {
                    Files.move(temporary, imagePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException unsupported) {
                    Files.move(temporary, imagePath, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            localImages.put(hash.toLowerCase(), imagePath);
        }

        JsonNode snapshot = mapper.readTree(snapshotJson);
        if (!snapshot.isArray()) throw new IOException("The cloud service data is not a valid service list.");
        for (JsonNode item : snapshot) {
            JsonNode contentNode = item.get("content");
            if (!(contentNode instanceof ObjectNode content)) continue;
            String path = content.path("filePath").asText("");
            if (!path.startsWith(IMAGE_REFERENCE_PREFIX)) continue;
            String hash = path.substring(IMAGE_REFERENCE_PREFIX.length()).toLowerCase();
            Path localPath = localImages.get(hash);
            if (localPath == null) throw new IOException("A service image is missing from its cloud backup.");
            content.put("filePath", localPath.toString());
        }
        List<ServiceItem> items = mapper.readerForListOf(ServiceItem.class).readValue(snapshot.traverse(mapper));
        CloudServiceSummary summary = new CloudServiceSummary(response.path("serviceId").asText(),
                response.path("name").asText("Service"), response.path("revision").asLong(),
                Instant.parse(response.path("updatedAt").asText()), Instant.parse(response.path("expiresAt").asText()));
        return new LoadedCloudService(summary, items);
    }

    private static Path localImagePath(String hash, String originalName) {
        String leaf = Path.of(originalName).getFileName().toString();
        String extension = "";
        int dot = leaf.lastIndexOf('.');
        if (dot >= 0 && dot < leaf.length() - 1) {
            extension = leaf.substring(dot).replaceAll("[^a-zA-Z0-9.]", "");
        }
        return CLOUD_IMAGE_DIRECTORY.resolve(hash + extension.toLowerCase());
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static String contentType(Path path) throws IOException {
        String detected = Files.probeContentType(path);
        if (detected != null && detected.toLowerCase().startsWith("image/")) return detected;
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".gif")) return "image/gif";
        if (name.endsWith(".bmp")) return "image/bmp";
        if (name.endsWith(".tif") || name.endsWith(".tiff")) return "image/tiff";
        return "image/octet-stream";
    }

    private static Path appDataDirectory() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) return Path.of(localAppData, "PraiseView");
        return Path.of(System.getProperty("user.home"), "AppData", "Local", "PraiseView");
    }
}

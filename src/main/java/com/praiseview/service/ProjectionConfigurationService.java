package com.praiseview.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.praiseview.model.ProjectionOutputConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Reads and writes projection settings in the user's PraiseView data directory. */
public class ProjectionConfigurationService {
    private final Path settingsFile;
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public ProjectionConfigurationService() {
        this(defaultSettingsPath());
    }

    public ProjectionConfigurationService(Path settingsFile) {
        this.settingsFile = settingsFile;
    }

    private static Path defaultSettingsPath() {
        String userHome = System.getProperty("user.home", ".");
        Path appData = Paths.get(userHome, "AppData", "Local", "PraiseView");
        try {
            Files.createDirectories(appData);
            return appData.resolve("projections.json");
        } catch (IOException e) {
            return Paths.get("projections.json").toAbsolutePath();
        }
    }

    public List<ProjectionOutputConfig> load() throws IOException {
        if (!Files.exists(settingsFile)) return new ArrayList<>();
        JsonNode root = mapper.readTree(settingsFile.toFile());
        boolean migrated = false;
        if (root instanceof ArrayNode entries) {
            for (JsonNode entry : entries) {
                if (!(entry instanceof ObjectNode output)) continue;
                String sourceType = output.path("sourceType").asText("");
                if ("YOUTUBE_URL".equals(sourceType)) {
                    output.put("sourceType", "NONE");
                    output.put("sourceId", "");
                    output.remove("sourceAddress");
                    migrated = true;
                } else if ("USB_VIDEO".equals(sourceType) || "PHONE_NETWORK".equals(sourceType)) {
                    output.put("sourceType", "USB_VIDEO".equals(sourceType) ? "LOCAL_VIDEO_DEVICE" : "COMPANION_PHONE");
                    migrated = true;
                }
                if (!output.has("sourceId") && output.has("sourceAddress")) {
                    output.set("sourceId", output.get("sourceAddress"));
                    output.remove("sourceAddress");
                    migrated = true;
                }
            }
        }
        ProjectionOutputConfig[] loaded = mapper.treeToValue(root, ProjectionOutputConfig[].class);
        List<ProjectionOutputConfig> configs = new ArrayList<>();
        if (loaded != null) {
            for (ProjectionOutputConfig config : loaded) {
                if (config != null && config.getId() != null && !config.getName().isBlank()) configs.add(config);
            }
        }
        if (migrated) save(configs);
        return configs;
    }

    public void save(List<ProjectionOutputConfig> configurations) throws IOException {
        Path parent = settingsFile.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temp = settingsFile.resolveSibling(settingsFile.getFileName() + ".tmp");
        mapper.writeValue(temp.toFile(), configurations);
        try {
            Files.move(temp, settingsFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicMoveUnsupported) {
            Files.move(temp, settingsFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public Path getSettingsFile() { return settingsFile; }
}

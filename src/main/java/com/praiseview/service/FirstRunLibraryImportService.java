package com.praiseview.service;

import com.praiseview.db.DatabaseService;
import com.praiseview.model.Prayer;
import com.praiseview.model.Song;
import com.praiseview.util.AppLogger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** Downloads the published starter song and prayer libraries once per local PraiseView profile. */
public final class FirstRunLibraryImportService {
    private static final String SONGS_URL = "https://raw.githubusercontent.com/jasonfernandes420/praiseview-privacy-policy/main/joyful_celebration.json";
    private static final String PRAYERS_URL = "https://raw.githubusercontent.com/jasonfernandes420/praiseview-privacy-policy/main/prayers_export.json";
    private static final int MAX_DOWNLOAD_BYTES = 20 * 1024 * 1024;
    private final JsonService jsonService = new JsonService();
    private final Path stateFile = Paths.get(System.getProperty("user.home", "."),
            "AppData", "Local", "PraiseView", "starter-library-import.properties");

    public boolean shouldPrompt() {
        Properties state = readState();
        return !Boolean.parseBoolean(state.getProperty("skipped", "false"))
                && !(Boolean.parseBoolean(state.getProperty("songsImported", "false"))
                && Boolean.parseBoolean(state.getProperty("prayersImported", "false")));
    }

    public void markSkipped() throws IOException {
        Properties state = readState();
        state.setProperty("skipped", "true");
        saveState(state);
    }

    public ImportResult importMissing(DatabaseService database, Set<String> existingSongIds,
                                      Set<String> existingPrayerIds) {
        int importedSongs = 0;
        int importedPrayers = 0;
        List<String> errors = new ArrayList<>();
        Properties state = readState();

        if (!Boolean.parseBoolean(state.getProperty("songsImported", "false"))) {
            try {
                List<Song> songs = jsonService.importSongs(download(SONGS_URL));
                if (songs == null) throw new IOException("The song file could not be read as a PraiseView song export.");
                Set<String> seen = new HashSet<>(existingSongIds);
                for (Song song : songs) {
                    if (song == null || song.getTitle() == null || song.getTitle().isBlank()) continue;
                    if (song.getId() == null || song.getId().isBlank()) song.setId(UUID.randomUUID().toString());
                    if (seen.add(song.getId())) {
                        database.saveSong(song);
                        importedSongs++;
                    }
                }
                state.setProperty("songsImported", "true");
                saveState(state);
            } catch (Exception e) {
                errors.add("Songs: " + safeMessage(e));
                AppLogger.log("First-run song import failed: " + e.getMessage());
            }
        }

        if (!Boolean.parseBoolean(state.getProperty("prayersImported", "false"))) {
            try {
                List<Prayer> prayers = jsonService.importPrayers(download(PRAYERS_URL));
                if (prayers == null) throw new IOException("The prayer file could not be read as a PraiseView prayer export.");
                Set<String> seen = new HashSet<>(existingPrayerIds);
                for (Prayer prayer : prayers) {
                    if (prayer == null || prayer.getTitle() == null || prayer.getTitle().isBlank()) continue;
                    if (prayer.getId() == null || prayer.getId().isBlank()) prayer.setId(UUID.randomUUID().toString());
                    if (seen.add(prayer.getId())) {
                        database.savePrayer(prayer);
                        importedPrayers++;
                    }
                }
                state.setProperty("prayersImported", "true");
                saveState(state);
            } catch (Exception e) {
                errors.add("Prayers: " + safeMessage(e));
                AppLogger.log("First-run prayer import failed: " + e.getMessage());
            }
        }

        return new ImportResult(importedSongs, importedPrayers,
                Boolean.parseBoolean(state.getProperty("songsImported", "false")),
                Boolean.parseBoolean(state.getProperty("prayersImported", "false")), errors);
    }

    private byte[] download(String source) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(source).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(12_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "PraiseView");
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45);
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub returned HTTP " + status + ".");
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("The library download did not remain on a secure connection.");
            }
            try (InputStream body = connection.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = body.read(buffer)) != -1) {
                if (System.nanoTime() > deadline) throw new IOException("The download exceeded the 45-second time limit.");
                if (bytes.size() + count > MAX_DOWNLOAD_BYTES) throw new IOException("The file exceeds the 20 MB import limit.");
                bytes.write(buffer, 0, count);
            }
            return bytes.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private Properties readState() {
        Properties state = new Properties();
        if (!Files.isRegularFile(stateFile)) return state;
        try (InputStream input = Files.newInputStream(stateFile)) {
            state.load(input);
        } catch (IOException e) {
            AppLogger.log("Could not read first-run library import state: " + e.getMessage());
        }
        return state;
    }

    private void saveState(Properties state) throws IOException {
        Files.createDirectories(stateFile.getParent());
        Path temporary = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
        try (var output = Files.newOutputStream(temporary)) {
            state.store(output, "PraiseView starter library import status");
        }
        try {
            Files.move(temporary, stateFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temporary, stateFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
    }

    public record ImportResult(int importedSongs, int importedPrayers, boolean songsComplete,
                               boolean prayersComplete, List<String> errors) { }
}

package com.praiseview.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

/** Persisted operator configuration for one projection destination. */
public class ProjectionOutputConfig {
    public enum Mode { STAGE_EXTENSION, BROWSER_VIDEO }
    public enum SourceType { NONE, LOCAL_VIDEO_DEVICE, COMPANION_PHONE }

    private String id = UUID.randomUUID().toString();
    private String name = "Projection";
    private Mode mode = Mode.STAGE_EXTENSION;
    private String displayId = "";
    private SourceType sourceType = SourceType.NONE;
    private String sourceId = "";
    private String themeId = "";
    private int browserPort = 8765;
    private String pinSalt = "";
    private String pinHash = "";
    private boolean blankOnConnect;
    private double videoOpacity = 0.50;
    private double textOpacity = 1.0;
    private int videoWidth = 1280;
    private int videoHeight = 720;
    private int videoFrameRate = 15;

    public ProjectionOutputConfig() { }

    public String getId() { return id; }
    public void setId(String id) { this.id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name == null ? "" : name.trim(); }
    public Mode getMode() { return mode; }
    public void setMode(Mode mode) { this.mode = mode == null ? Mode.STAGE_EXTENSION : mode; }
    public String getDisplayId() { return displayId; }
    public void setDisplayId(String displayId) { this.displayId = displayId == null ? "" : displayId.trim(); }
    public SourceType getSourceType() { return sourceType; }
    public void setSourceType(SourceType sourceType) { this.sourceType = sourceType == null ? SourceType.NONE : sourceType; }
    public String getSourceId() { return sourceId; }
    public void setSourceId(String sourceId) { this.sourceId = sourceId == null ? "" : sourceId.trim(); }
    public String getThemeId() { return themeId; }
    public void setThemeId(String themeId) { this.themeId = themeId == null ? "" : themeId.trim(); }
    public int getBrowserPort() { return browserPort; }
    public void setBrowserPort(int browserPort) { this.browserPort = browserPort; }
    public String getPinSalt() { return pinSalt; }
    public void setPinSalt(String pinSalt) { this.pinSalt = pinSalt == null ? "" : pinSalt; }
    public String getPinHash() { return pinHash; }
    public void setPinHash(String pinHash) { this.pinHash = pinHash == null ? "" : pinHash; }
    public boolean isBlankOnConnect() { return blankOnConnect; }
    public void setBlankOnConnect(boolean blankOnConnect) { this.blankOnConnect = blankOnConnect; }
    public double getVideoOpacity() { return videoOpacity; }
    public void setVideoOpacity(double videoOpacity) { this.videoOpacity = clampOpacity(videoOpacity, 0.50); }
    public double getTextOpacity() { return textOpacity; }
    public void setTextOpacity(double textOpacity) { this.textOpacity = clampOpacity(textOpacity, 1.0); }
    public int getVideoWidth() { return videoWidth; }
    public void setVideoWidth(int videoWidth) { this.videoWidth = clampDimension(videoWidth, 1280); }
    public int getVideoHeight() { return videoHeight; }
    public void setVideoHeight(int videoHeight) { this.videoHeight = clampDimension(videoHeight, 720); }
    public int getVideoFrameRate() { return videoFrameRate; }
    public void setVideoFrameRate(int videoFrameRate) { this.videoFrameRate = videoFrameRate == 24 || videoFrameRate == 30 ? videoFrameRate : 15; }

    private static double clampOpacity(double value, double fallback) {
        return Double.isFinite(value) ? Math.max(0.0, Math.min(1.0, value)) : fallback;
    }

    private static int clampDimension(int value, int fallback) {
        return value >= 320 && value <= 3840 ? value : fallback;
    }

    /** Store only a salted PBKDF2 hash; the entered PIN is never serialized or logged. */
    public void setViewerPin(char[] pin) throws GeneralSecurityException {
        if (pin == null || pin.length < 4 || pin.length > 12) {
            throw new IllegalArgumentException("PIN must contain between 4 and 12 digits.");
        }
        for (char digit : pin) {
            if (!Character.isDigit(digit)) throw new IllegalArgumentException("PIN must contain digits only.");
        }
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        this.pinSalt = Base64.getEncoder().encodeToString(salt);
        this.pinHash = Base64.getEncoder().encodeToString(derivePin(pin, salt));
        Arrays.fill(salt, (byte) 0);
    }

    @JsonIgnore
    public boolean hasViewerPin() { return !pinSalt.isBlank() && !pinHash.isBlank(); }

    @JsonIgnore
    public boolean verifyViewerPin(char[] pin) throws GeneralSecurityException {
        if (!hasViewerPin() || pin == null) return false;
        byte[] salt = Base64.getDecoder().decode(pinSalt);
        byte[] expected = Base64.getDecoder().decode(pinHash);
        byte[] actual = derivePin(pin, salt);
        try {
            return java.security.MessageDigest.isEqual(expected, actual);
        } finally {
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(expected, (byte) 0);
            Arrays.fill(actual, (byte) 0);
        }
    }

    private static byte[] derivePin(char[] pin, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pin, salt, 120_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    @Override
    public String toString() {
        String state = blankOnConnect ? "Blank on connect" : "Manual connect";
        return name + "  ·  " + (mode == Mode.STAGE_EXTENSION ? "Stage Extension" : "Browser Video") + "  ·  " + state;
    }
}

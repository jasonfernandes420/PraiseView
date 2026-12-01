package com.praiseview.service;

import java.util.List;
import com.github.sarxos.webcam.Webcam;
import com.github.eduramiba.webcamcapture.drivers.NativeDriver;
import java.util.concurrent.TimeUnit;

/** Lists camera devices exposed by the selected Webcam Capture driver. */
public final class VideoInputDiscovery {
    private static boolean initialized;
    private static boolean nativeDriverSelected;

    private VideoInputDiscovery() { }

    /** Prefer the native driver, which reports the camera's actual Media Foundation modes on Windows. */
    public static synchronized void initializeDriver() {
        if (initialized) return;
        initialized = true;
        try {
            Webcam.setDriver(new NativeDriver());
            nativeDriverSelected = true;
        } catch (RuntimeException | LinkageError error) {
            nativeDriverSelected = false;
            try { Webcam.resetDriver(); } catch (RuntimeException | LinkageError ignored) { }
            com.praiseview.util.AppLogger.log("Native camera driver unavailable; using the built-in camera driver: " + error.getMessage());
        }
    }

    public static List<VideoInput> discover() throws InterruptedException {
        initializeDriver();
        try {
            return Webcam.getWebcams(4_000, TimeUnit.MILLISECONDS).stream()
                    .map(webcam -> {
                        java.awt.Dimension[] sizes = webcam.getViewSizes();
                        java.util.List<VideoMode> modes = java.util.Arrays.stream(sizes == null ? new java.awt.Dimension[0] : sizes)
                                .filter(size -> size.width >= 320 && size.height >= 240 && size.width <= 3840 && size.height <= 2160)
                                .map(size -> new VideoMode(size.width, size.height))
                                .distinct()
                                .sorted(java.util.Comparator.comparingLong(mode -> (long) mode.width() * mode.height()))
                                .toList();
                        return new VideoInput(webcam.getName(), webcam.getName(), modes);
                    })
                    .toList();
        } catch (java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException("Camera discovery timed out. Check device permissions and refresh.", e);
        }
    }

    static boolean isNativeDriverSelected() { return nativeDriverSelected; }

    public record VideoMode(int width, int height) {
        @Override public String toString() { return width + " × " + height; }
    }

    public record VideoInput(String name, String id, List<VideoMode> modes) {
        public VideoInput(String name, String id) { this(name, id, List.of()); }
        @Override public String toString() { return name; }
    }
}

package com.praiseview.service;

import com.github.sarxos.webcam.Webcam;
import com.github.eduramiba.webcamcapture.drivers.WebcamDeviceWithBufferOperations;
import com.github.eduramiba.webcamcapture.drivers.WebcamDeviceWithBufferOperations.RawFramePixelFormat;
import com.praiseview.model.ProjectionOutputConfig;

import javax.imageio.ImageIO;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;

/** Opens each local camera once and fans its JPEG frames out to browser projections. */
public final class VideoInputCaptureService {
    private static final Map<String, SourceCapture> SOURCES = new ConcurrentHashMap<>();
    private static final Map<String, String> OUTPUT_SOURCES = new ConcurrentHashMap<>();
    private static final ExecutorService ATTACHER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "PraiseView-Camera-Attach");
        thread.setDaemon(true);
        return thread;
    });

    private VideoInputCaptureService() { }

    public static void attach(ProjectionOutputConfig config, BrowserProjectionServer server) {
        detach(config.getId());
        if (config.getSourceType() != ProjectionOutputConfig.SourceType.LOCAL_VIDEO_DEVICE) return;
        String sourceId = config.getSourceId();
        if (sourceId == null || sourceId.isBlank()) return;
        ATTACHER.execute(() -> {
            try {
                VideoInputDiscovery.initializeDriver();
                if (BrowserProjectionServer.get(config.getId()) != server) return;
                Webcam webcam = Webcam.getWebcams(4_000, TimeUnit.MILLISECONDS).stream()
                        .filter(candidate -> sourceId.equals(candidate.getName()))
                        .findFirst().orElse(null);
                if (webcam == null) {
                    server.setVideoSourceError("The selected camera is not connected.");
                    return;
                }
                synchronized (VideoInputCaptureService.class) {
                    if (BrowserProjectionServer.get(config.getId()) != server) return;
                    SourceCapture capture = SOURCES.computeIfAbsent(sourceId, ignored -> new SourceCapture(webcam));
                    capture.outputs.put(config.getId(), server);
                    capture.configs.put(config.getId(), config);
                    capture.refreshRequestedSize();
                    OUTPUT_SOURCES.put(config.getId(), sourceId);
                    capture.start();
                }
            } catch (Exception e) {
                server.setVideoSourceError("Camera discovery failed. Check connected devices and camera permission.");
            }
        });
    }

    public static synchronized void detach(String outputId) {
        String sourceId = OUTPUT_SOURCES.remove(outputId);
        if (sourceId == null) return;
        SourceCapture capture = SOURCES.get(sourceId);
        if (capture == null) return;
        capture.outputs.remove(outputId);
        capture.configs.remove(outputId);
        if (capture.outputs.isEmpty()) {
            SOURCES.remove(sourceId);
            capture.stop();
        } else capture.refreshRequestedSize();
    }

    public static synchronized void stopAll() {
        OUTPUT_SOURCES.clear();
        SOURCES.values().forEach(SourceCapture::stop);
        SOURCES.clear();
    }

    private static final class SourceCapture {
        private final Webcam webcam;
        private final Map<String, BrowserProjectionServer> outputs = new ConcurrentHashMap<>();
        private final Map<String, ProjectionOutputConfig> configs = new ConcurrentHashMap<>();
        private final ScheduledExecutorService executor;
        private volatile ScheduledFuture<?> captureTask;
        private volatile long retryAfter;
        private volatile Dimension requestedViewSize;

        private SourceCapture(Webcam webcam) {
            this.webcam = webcam;
            this.executor = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "PraiseView-Camera-" + safeThreadName(webcam.getName()));
                thread.setDaemon(true);
                return thread;
            });
        }

        private synchronized void start() {
            if (captureTask != null && !captureTask.isCancelled()) return;
            captureTask = executor.scheduleWithFixedDelay(this::captureFrame, 0, 20, TimeUnit.MILLISECONDS);
        }

        private synchronized void captureFrame() {
            if (System.currentTimeMillis() < retryAfter) return;
            try {
                if (!webcam.isOpen()) {
                    applyRequestedCaptureMode();
                    webcam.open();
                } else if (requestedViewSize != null && !requestedViewSize.equals(webcam.getViewSize())) {
                    webcam.close();
                    applyRequestedCaptureMode();
                    webcam.open();
                }
                int requestedFps = configs.values().stream().mapToInt(ProjectionOutputConfig::getVideoFrameRate).max().orElse(15);
                long minimumInterval = 1000L / Math.max(1, requestedFps);
                long now = System.currentTimeMillis();
                if (now - lastFrameAt < minimumInterval) return;
                lastFrameAt = now;
                BufferedImage image = readFrame();
                if (image == null) throw new IOException("The selected camera returned no image.");
                byte[] jpeg;
                try { jpeg = encodeJpeg(image); }
                finally { image.flush(); }
                for (BrowserProjectionServer output : outputs.values()) output.setVideoFrame(jpeg);
                java.util.Arrays.fill(jpeg, (byte) 0);
                retryAfter = 0;
            } catch (Exception e) {
                for (BrowserProjectionServer output : outputs.values())
                    output.setVideoSourceError("Camera unavailable. Check the device and camera permission.");
                try { if (webcam.isOpen()) webcam.close(); } catch (Exception ignored) { }
                retryAfter = System.currentTimeMillis() + 1500;
            }
        }

        private volatile long lastFrameAt;

        private void refreshRequestedSize() {
            try {
                Dimension[] sizes = webcam.getViewSizes();
                ProjectionOutputConfig requested = configs.values().stream()
                        .max(java.util.Comparator.comparingLong(c -> (long) c.getVideoWidth() * c.getVideoHeight()))
                        .orElse(null);
                Dimension best = null;
                if (requested != null && sizes != null) {
                    for (Dimension size : sizes) if (size.width <= requested.getVideoWidth() && size.height <= requested.getVideoHeight()
                            && (best == null || (long) size.width * size.height > (long) best.width * best.height)) best = size;
                    if (best == null) for (Dimension size : sizes) if (best == null || Math.abs((long) size.width * size.height - (long) requested.getVideoWidth() * requested.getVideoHeight())
                            < Math.abs((long) best.width * best.height - (long) requested.getVideoWidth() * requested.getVideoHeight())) best = size;
                }
                requestedViewSize = best;
            } catch (Exception ignored) { }
        }

        private void applyRequestedCaptureMode() {
            if (requestedViewSize != null) webcam.setViewSize(requestedViewSize);
        }

        /** The native backend exposes RGB bytes directly; its BufferedImage adapter can mis-map channels on some cameras. */
        private BufferedImage readFrame() throws IOException {
            if (webcam.getDevice() instanceof WebcamDeviceWithBufferOperations device
                    && device.getRawFramePixelFormat() == RawFramePixelFormat.BYTE_RGB) {
                ByteBuffer frame = webcam.getImageBytes();
                Dimension size = webcam.getViewSize();
                int stride = device.getRawFrameBytesPerRow();
                if (frame == null || size == null || stride < size.width * 3
                        || frame.capacity() < stride * size.height) {
                    throw new IOException("The camera returned an incomplete RGB frame.");
                }
                ByteBuffer rgbBytes = frame.asReadOnlyBuffer();
                rgbBytes.position(0);
                BufferedImage rgb = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
                int[] pixels = new int[size.width * size.height];
                for (int y = 0; y < size.height; y++) {
                    int row = y * stride;
                    for (int x = 0; x < size.width; x++) {
                        int offset = row + x * 3;
                        int red = Byte.toUnsignedInt(rgbBytes.get(offset));
                        int green = Byte.toUnsignedInt(rgbBytes.get(offset + 1));
                        int blue = Byte.toUnsignedInt(rgbBytes.get(offset + 2));
                        pixels[y * size.width + x] = (red << 16) | (green << 8) | blue;
                    }
                }
                rgb.setRGB(0, 0, size.width, size.height, pixels, 0, size.width);
                java.util.Arrays.fill(pixels, 0);
                return rgb;
            }
            return webcam.getImage();
        }

        private static byte[] encodeJpeg(BufferedImage image) throws IOException {
            BufferedImage rgb = image;
            if (image.getType() != BufferedImage.TYPE_INT_RGB) {
                rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = rgb.createGraphics();
                graphics.drawImage(image, 0, 0, null);
                graphics.dispose();
            }
            try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                if (!ImageIO.write(rgb, "jpg", bytes)) throw new IOException("JPEG encoding is unavailable.");
                return bytes.toByteArray();
            }
        }

        private synchronized void stop() {
            if (captureTask != null) captureTask.cancel(true);
            executor.shutdownNow();
            try { if (webcam.isOpen()) webcam.close(); } catch (Exception ignored) { }
        }

        private static String safeThreadName(String value) {
            return value.replaceAll("[^A-Za-z0-9_-]", "_");
        }
    }
}

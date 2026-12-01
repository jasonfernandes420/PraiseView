package com.praiseview.service;

import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.SnapshotParameters;
import javafx.scene.transform.Scale;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import com.praiseview.service.PhoneRemoteServer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.TargetDataLine;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Streams a single Browser Video projection composite and one selected OS audio input over RTMP(S). */
public final class YouTubeStreamingService {
    public enum State { STARTING, STREAMING, STOPPED, FAILED }
    private static final int DEFAULT_WIDTH = 1280;
    private static final int DEFAULT_HEIGHT = 720;
    private static final int DEFAULT_FPS = 15;
    private static final int AUDIO_CHUNK_BYTES = 4096;
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();

    private YouTubeStreamingService() { }

    public static java.util.List<AudioInputDiscovery.AudioInput> discoverAudioInputs() {
        return AudioInputDiscovery.discover();
    }

    public static void start(String projectionId, String serverUrl, char[] streamKey,
                             String audioInputId, int width, int height, int fps, Consumer<State> status) throws Exception {
        if (projectionId == null || projectionId.isBlank()) throw new IllegalArgumentException("Select a Browser Video projection.");
        if (!BrowserProjectionServer.isRunning(projectionId)) throw new IllegalStateException("Connect the Browser Video projection before starting YouTube streaming.");
        if (serverUrl == null || serverUrl.isBlank())
            throw new IllegalArgumentException("Enter the YouTube stream server URL.");
        String key;
        try { key = streamKey == null ? "" : new String(streamKey).trim(); }
        finally { if (streamKey != null) Arrays.fill(streamKey, '\0'); }
        if (key.isEmpty() || key.contains("/") || key.contains("\\") || key.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Enter a valid YouTube stream key.");
        stop(projectionId);
        String base = serverUrl.trim().replaceAll("/+$", "");
        URI endpoint;
        try { endpoint = URI.create(base); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Enter a valid YouTube RTMP or RTMPS server URL."); }
        String scheme = endpoint.getScheme();
        if (scheme == null || endpoint.getHost() == null
                || !(scheme.equalsIgnoreCase("rtmp") || scheme.equalsIgnoreCase("rtmps")))
            throw new IllegalArgumentException("Enter a valid YouTube RTMP or RTMPS server URL.");
        // YouTube's stream key is the final RTMP(S) path segment. Never persist or log this URL.
        String target = base + "/" + key;
        if (audioInputId == null || audioInputId.isBlank())
            throw new IllegalArgumentException("Select one audio input before starting the YouTube stream.");
        String companionAudioProjectionId = audioInputId.startsWith("companion:")
                ? audioInputId.substring("companion:".length()) : null;
        AudioInputDiscovery.OpenAudioInput input;
        if (companionAudioProjectionId != null) {
            PhoneRemoteServer remoteServer = PhoneRemoteServer.getInstance();
            if (remoteServer == null || !remoteServer.isVideoSourceConnected(companionAudioProjectionId))
                throw new IllegalStateException("Connect the Companion camera before selecting its microphone.");
            input = null;
        } else {
            input = AudioInputDiscovery.open(audioInputId);
        }
        boolean validSize = (width == 640 && height == 360) || (width == 854 && height == 480)
                || (width == 1280 && height == 720) || (width == 1920 && height == 1080);
        int safeWidth = validSize ? width : DEFAULT_WIDTH;
        int safeHeight = validSize ? height : DEFAULT_HEIGHT;
        int safeFps = fps == 24 || fps == 30 ? fps : DEFAULT_FPS;
        Session session = new Session(projectionId, target, input, companionAudioProjectionId,
                safeWidth, safeHeight, safeFps,
                status == null ? ignored -> { } : status);
        SESSIONS.put(projectionId, session);
        try { session.start(); }
        catch (RuntimeException e) {
            SESSIONS.remove(projectionId, session);
            session.stop();
            throw e;
        }
    }

    public static boolean isStreaming(String projectionId) {
        Session session = SESSIONS.get(projectionId);
        return session != null && session.running.get();
    }

    public static State getState(String projectionId) {
        Session session = SESSIONS.get(projectionId);
        return session == null ? null : session.currentState;
    }

    public static void submitFrame(String projectionId, WritableImage image) {
        Session session = SESSIONS.get(projectionId);
        if (session == null || !session.running.get() || image == null) return;
        long now = System.nanoTime();
        long interval = 1_000_000_000L / session.fps;
        if (now - session.lastVideoAtNanos < interval) return;
        session.lastVideoAtNanos = now;
        PixelReader reader = image.getPixelReader();
        if (reader == null || image.getWidth() < 1 || image.getHeight() < 1) return;
        int sourceWidth = Math.max(1, (int) image.getWidth());
        int sourceHeight = Math.max(1, (int) image.getHeight());
        int[] pixels = new int[sourceWidth * sourceHeight];
        reader.getPixels(0, 0, sourceWidth, sourceHeight, PixelFormat.getIntArgbInstance(), pixels, 0, sourceWidth);
        BufferedImage source = new BufferedImage(sourceWidth, sourceHeight, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, sourceWidth, sourceHeight, pixels, 0, sourceWidth);
        Arrays.fill(pixels, 0);
        int width = session.width;
        int height = session.height;
        BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D graphics = output.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setColor(java.awt.Color.BLACK);
        graphics.fillRect(0, 0, width, height);
        double scale = Math.min((double) width / sourceWidth, (double) height / sourceHeight);
        int drawWidth = Math.max(1, (int) Math.round(sourceWidth * scale));
        int drawHeight = Math.max(1, (int) Math.round(sourceHeight * scale));
        graphics.drawImage(source, (width - drawWidth) / 2, (height - drawHeight) / 2, drawWidth, drawHeight, null);
        graphics.dispose();
        source.flush();
        session.offerVideo(output);
    }

    public static void submitCompanionAudio(String sourceProjectionId, int sampleRate, int channels, byte[] pcm) {
        if (sourceProjectionId == null || pcm == null || pcm.length == 0) return;
        for (Session session : SESSIONS.values()) {
            if (sourceProjectionId.equals(session.companionAudioProjectionId))
                session.offerCompanionAudio(sampleRate, channels, pcm);
        }
    }

    public static void companionAudioUnavailable(String sourceProjectionId) {
        if (sourceProjectionId == null) return;
        for (Session session : SESSIONS.values()) {
            if (sourceProjectionId.equals(session.companionAudioProjectionId)) session.fail();
        }
    }

    public static void stop(String projectionId) {
        if (projectionId == null) return;
        Session session = SESSIONS.remove(projectionId);
        if (session != null) session.stop();
    }

    public static void stopAll() {
        for (String id : Set.copyOf(SESSIONS.keySet())) stop(id);
    }

    private sealed interface Event permits VideoEvent, AudioEvent { }
    private record VideoEvent(BufferedImage image) implements Event { }
    private record AudioEvent(short[] samples, int sampleRate, int channels) implements Event { }

    private static final class Session {
        private final String id;
        private final String targetUrl;
        private final AudioInputDiscovery.OpenAudioInput audioInput;
        private final String companionAudioProjectionId;
        private final int width;
        private final int height;
        private final int fps;
        private final int audioSampleRate;
        private final int audioChannels;
        private final Consumer<State> status;
        private final ArrayBlockingQueue<Event> events = new ArrayBlockingQueue<>(90);
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final AtomicBoolean started = new AtomicBoolean(false);
        private final AtomicBoolean requestedStop = new AtomicBoolean(false);
        private final Thread encoderThread;
        private Thread audioThread;
        private volatile FFmpegFrameRecorder recorder;
        private volatile State currentState = State.STARTING;
        private volatile long lastVideoAtNanos;

        private Session(String id, String targetUrl, AudioInputDiscovery.OpenAudioInput audioInput,
                        String companionAudioProjectionId, int width, int height, int fps, Consumer<State> status) {
            this.id = id;
            this.targetUrl = targetUrl;
            this.audioInput = audioInput;
            this.companionAudioProjectionId = companionAudioProjectionId;
            this.width = width;
            this.height = height;
            this.fps = fps;
            this.audioSampleRate = audioInput == null ? 16_000 : (int) audioInput.format().getSampleRate();
            this.audioChannels = audioInput == null ? 1 : audioInput.format().getChannels();
            this.status = status;
            this.encoderThread = new Thread(this::encode, "youtube-encoder-" + id);
            encoderThread.setDaemon(true);
        }

        private void start() {
            publishState(State.STARTING);
            if (audioInput != null) {
                audioInput.line().start();
                audioThread = new Thread(this::captureAudio, "youtube-audio-" + id);
                audioThread.setDaemon(true);
                audioThread.start();
            } else {
                PhoneRemoteServer remoteServer = PhoneRemoteServer.getInstance();
                if (remoteServer == null) throw new IllegalStateException("The Companion phone is not connected.");
                remoteServer.setCompanionAudioCaptureEnabled(companionAudioProjectionId, true);
            }
            encoderThread.start();
        }

        private void offerVideo(BufferedImage image) {
            if (!events.offer(new VideoEvent(image))) {
                Event dropped = events.poll();
                if (dropped instanceof VideoEvent old) old.image().flush();
                if (dropped instanceof AudioEvent old) Arrays.fill(old.samples(), (short) 0);
                events.offer(new VideoEvent(image));
            }
        }

        private void offerCompanionAudio(int sampleRate, int channels, byte[] pcm) {
            if (!running.get() || sampleRate != audioSampleRate || channels != audioChannels || (pcm.length & 1) != 0) return;
            short[] samples = new short[pcm.length / 2];
            ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            if (!events.offer(new AudioEvent(samples, sampleRate, channels))) Arrays.fill(samples, (short) 0);
        }

        private void captureAudio() {
            TargetDataLine line = audioInput.line();
            AudioFormat format = audioInput.format();
            int channels = format.getChannels();
            byte[] bytes = new byte[AUDIO_CHUNK_BYTES];
            try {
                while (running.get()) {
                    int count = line.read(bytes, 0, bytes.length);
                    if (count <= 0) continue;
                    int sampleCount = count / 2;
                    short[] samples = new short[sampleCount];
                    ByteBuffer.wrap(bytes, 0, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
                    if (!events.offer(new AudioEvent(samples, (int) format.getSampleRate(), channels)))
                        Arrays.fill(samples, (short) 0);
                }
            } catch (Exception ignored) {
                // Avoid device/encoder text that could disclose stream credentials.
                if (running.get()) {
                    running.set(false);
                    publishState(State.FAILED);
                    encoderThread.interrupt();
                }
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        }

        private void encode() {
            Java2DFrameConverter converter = new Java2DFrameConverter();
            try {
                avutil.av_log_set_level(avutil.AV_LOG_QUIET);
                int channels = audioChannels;
                recorder = new FFmpegFrameRecorder(targetUrl, width, height, channels);
                recorder.setFormat("flv");
                recorder.setVideoCodecName("libopenh264");
                recorder.setVideoOption("preset", "veryfast");
                recorder.setVideoOption("tune", "zerolatency");
                recorder.setVideoOption("crf", "23");
                recorder.setFrameRate(fps);
                recorder.setGopSize(fps * 2);
                recorder.setVideoBitrate(bitrateFor(width, height, fps));
                recorder.setPixelFormat(avutil.AV_PIX_FMT_YUV420P);
                if (channels > 0) {
                    recorder.setAudioCodec(avcodec.AV_CODEC_ID_AAC);
                    recorder.setSampleRate(audioSampleRate);
                    recorder.setAudioChannels(channels);
                    recorder.setAudioBitrate(128_000);
                }
                recorder.start();
                started.set(true);
                publishState(State.STREAMING);
                while (running.get() || !events.isEmpty()) {
                    Event event = events.poll(250, TimeUnit.MILLISECONDS);
                    if (event instanceof VideoEvent video) {
                        try {
                            Frame frame = converter.convert(video.image());
                            if (frame != null) recorder.record(frame);
                        } finally { video.image().flush(); }
                    } else if (event instanceof AudioEvent audio) {
                        try {
                            if (audio.channels() == channels && audio.sampleRate() == audioSampleRate && channels > 0) {
                                ShortBuffer buffer = ShortBuffer.wrap(audio.samples());
                                recorder.recordSamples(audio.sampleRate(), channels, buffer);
                            }
                        } finally { Arrays.fill(audio.samples(), (short) 0); }
                    }
                }
                publishState(State.STOPPED);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (Exception ignored) {
                running.set(false);
                publishState(State.FAILED);
            } finally {
                running.set(false);
                Event event;
                while ((event = events.poll()) != null) {
                    if (event instanceof VideoEvent video) video.image().flush();
                    if (event instanceof AudioEvent audio) Arrays.fill(audio.samples(), (short) 0);
                }
                if (recorder != null) try { recorder.stop(); } catch (Exception ignored) { }
                if (recorder != null) try { recorder.release(); } catch (Exception ignored) { }
                if (audioInput != null) audioInput.close();
                if (companionAudioProjectionId != null) {
                    PhoneRemoteServer remoteServer = PhoneRemoteServer.getInstance();
                    if (remoteServer != null)
                        remoteServer.setCompanionAudioCaptureEnabled(companionAudioProjectionId, false);
                }
                if (SESSIONS.remove(id, this) && !requestedStop.get()) publishState(State.FAILED);
                if (requestedStop.get()) publishState(State.STOPPED);
            }
        }

        private void publishState(State state) {
            currentState = state;
            status.accept(state);
        }

        private static int bitrateFor(int width, int height, int fps) {
            long pixelsPerSecond = (long) width * height * fps;
            if (pixelsPerSecond >= 1920L * 1080 * 24) return 6_000_000;
            if (pixelsPerSecond >= 1280L * 720 * 24) return 4_000_000;
            if (pixelsPerSecond >= 1280L * 720 * 15) return 2_500_000;
            return 1_200_000;
        }

        private void stop() {
            requestedStop.set(true);
            running.set(false);
            if (audioInput != null) {
                audioInput.line().stop();
                audioInput.line().close();
            }
            if (audioThread != null) audioThread.interrupt();
            encoderThread.interrupt();
        }

        private void fail() {
            if (!running.getAndSet(false)) return;
            publishState(State.FAILED);
            if (audioInput != null) audioInput.line().close();
            if (audioThread != null) audioThread.interrupt();
            encoderThread.interrupt();
        }
    }
}

package com.praiseview.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.praiseview.controller.MainController;
import com.praiseview.service.BrowserProjectionServer;
import com.praiseview.model.ServiceListDTO;
import com.praiseview.model.VerseListDTO;
import com.praiseview.model.ProjectionOutputConfig;
import com.praiseview.util.AppLogger;
import javafx.application.Platform;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;

import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class PhoneRemoteServer extends WebSocketServer {

    public static final int DEFAULT_PORT = 8080;
    public static final String PATH = "/praiseview";
    private static final long COMMAND_DEBOUNCE_MS = 100; // Debounce rapid commands
    private static final byte[] PHONE_AUDIO_MAGIC = {'P', 'V', 'A', 'U'};
    private static final int MAX_PHONE_AUDIO_PACKET_BYTES = 64 * 1024;

    private static PhoneRemoteServer instance;

    private final MainController mainController;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicInteger connectionCount = new AtomicInteger(0);
    private final Set<Consumer<Integer>> connectionListeners = ConcurrentHashMap.newKeySet();
    private final Set<Consumer<String>> videoSourceConnectionListeners = ConcurrentHashMap.newKeySet();
    private final Set<WebSocket> connectedClients = ConcurrentHashMap.newKeySet();
    private final Map<WebSocket, ScheduledFuture<?>> pingTasks = new ConcurrentHashMap<>();
    private final Map<WebSocket, Long> lastCommandTime = new ConcurrentHashMap<>(); // For debouncing
    private final Map<WebSocket, String> authorizedVideoSources = new ConcurrentHashMap<>();
    private final Map<WebSocket, Long> lastVideoFrameAt = new ConcurrentHashMap<>();
    private final Map<String, VideoAuthAttempts> videoAuthAttempts = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1, r -> {
        Thread t = new Thread(r, "PraiseView-Ping");
        t.setDaemon(true);
        return t;
    });

    private final ScheduledExecutorService commandExecutor = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "PraiseView-Commands");
        t.setDaemon(true);
        return t;
    });

    private PhoneRemoteServer(MainController mainController, int port) {
        super(new InetSocketAddress("0.0.0.0", port));
        this.mainController = mainController;
        setReuseAddr(true);
        setConnectionLostTimeout(45); // Reduced from 90s to 45s for better mobile network resilience
    }

    public static synchronized PhoneRemoteServer start(MainController mainController) {
        if (instance != null && instance.isRunning()) {
            return instance;
        }

        PhoneRemoteServer server = new PhoneRemoteServer(mainController, DEFAULT_PORT);
        try {
            server.start();
            instance = server;
            AppLogger.log("Phone remote WebSocket server started on port " + server.getPort());
            return instance;
        } catch (Exception e) {
            AppLogger.log("Failed on port " + DEFAULT_PORT + ": " + e.getMessage());
        }

        server = new PhoneRemoteServer(mainController, 0);
        try {
            server.start();
            instance = server;
            AppLogger.log("Phone remote WebSocket server started on port " + server.getPort());
            return instance;
        } catch (Exception e) {
            AppLogger.log("Could not start server: " + e.getMessage());
            return server;
        }
    }

    public static synchronized void stopServer() {
        if (instance != null) {
            instance.stop();
            instance = null;
        }
    }

    public boolean isRunning() {
        return !scheduler.isShutdown();
    }

    @Override
    public void stop() {
        scheduler.shutdownNow();
        commandExecutor.shutdownNow();
        pingTasks.values().forEach(task -> task.cancel(true));
        pingTasks.clear();
        lastCommandTime.clear();
        authorizedVideoSources.forEach((connection, configId) -> BrowserProjectionServer.companionDisconnected(configId));
        authorizedVideoSources.clear();
        lastVideoFrameAt.clear();
        videoAuthAttempts.clear();
        try {
            super.stop();
        } catch (Exception ignored) {}
        connectedClients.clear();
        connectionCount.set(0);
        notifyConnectionListeners(0);
        AppLogger.log("Phone remote WebSocket server stopped.");
    }

    public int getPort() {
        return getAddress() != null ? getAddress().getPort() : DEFAULT_PORT;
    }

    public void sendServiceListToClients(ServiceListDTO serviceList) {
        // Move serialization to background thread to avoid blocking FX thread
        commandExecutor.execute(() -> broadcastTyped("service_list", serviceList));
    }

    public void sendVerseListToClients(VerseListDTO verseList) {
        // Move serialization to background thread to avoid blocking FX thread
        commandExecutor.execute(() -> broadcastTyped("verse_list", verseList));
    }

    private void broadcastTyped(String type, Object data) {
        try {
            String json = objectMapper.writeValueAsString(Map.of("type", type, "data", data));
            broadcast(json);
        } catch (JsonProcessingException e) {
            AppLogger.log("Broadcast error: " + e.getMessage());
        }
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        connectedClients.add(conn);
        int count = connectionCount.incrementAndGet();
        notifyConnectionListeners(count);

        AppLogger.log("Phone remote connected: " + conn.getRemoteSocketAddress());
        conn.send("{\"status\":\"connected\",\"app\":\"PraiseView\"}");

        // Send current projection state immediately after connection (for reconnection scenarios)
        AppLogger.log("Phone remote connected - sending current projection state");
        commandExecutor.execute(() -> {
            try {
                // Send service list
                if (mainController != null) {
                    ServiceListDTO serviceList = mainController.getCurrentServiceList();
                    if (serviceList != null) {
                        String json = objectMapper.writeValueAsString(Map.of("type", "service_list", "data", serviceList));
                        try {
                            if (conn.isOpen()) conn.send(json);
                        } catch (Exception e) {
                            AppLogger.log("Failed to send service list after reconnect");
                        }
                    }
                    
                    // Send verse list for current item
                    VerseListDTO verseList = mainController.getCurrentVerseList();
                    if (verseList != null) {
                        String json = objectMapper.writeValueAsString(Map.of("type", "verse_list", "data", verseList));
                        try {
                            if (conn.isOpen()) conn.send(json);
                        } catch (Exception e) {
                            AppLogger.log("Failed to send verse list after reconnect");
                        }
                    }
                }
            } catch (JsonProcessingException e) {
                AppLogger.log("Error sending state after reconnect: " + e.getMessage());
            }
        });

        ScheduledFuture<?> pingTask = scheduler.scheduleAtFixedRate(() -> {
            if (conn.isOpen()) conn.sendPing();
        }, 5, 15, TimeUnit.SECONDS); // Start pinging after 5 seconds instead of 15
        pingTasks.put(conn, pingTask);
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        connectedClients.remove(conn);
        ScheduledFuture<?> pingTask = pingTasks.remove(conn);
        if (pingTask != null) {
            pingTask.cancel(true);
        }
        lastCommandTime.remove(conn); // Clean up debounce tracking
        String videoConfigId = authorizedVideoSources.remove(conn);
        lastVideoFrameAt.remove(conn);
        if (videoConfigId != null) {
            BrowserProjectionServer.companionDisconnected(videoConfigId);
            YouTubeStreamingService.companionAudioUnavailable(videoConfigId);
            mainController.refreshCompanionAudioSourceChoices();
        }
        int count = Math.max(0, connectionCount.decrementAndGet());
        notifyConnectionListeners(count);

        AppLogger.log(String.format("Phone remote disconnected: %s | Code: %d | Reason: %s | Remote: %b",
                conn.getRemoteSocketAddress(), code, reason != null ? reason : "null", remote));
    }

    @Override
    public void onMessage(WebSocket conn, String message) {
        if (handleVideoAuthorization(conn, message)) return;
        if (handlePhoneAudioStatus(conn, message)) return;
        if (message.trim().toLowerCase().contains("ping")) {
            conn.send("{\"type\":\"pong\"}");
            return;
        }

        // Debounce rapid commands from same client
        long now = System.currentTimeMillis();
        Long lastTime = lastCommandTime.getOrDefault(conn, 0L);
        if (now - lastTime < COMMAND_DEBOUNCE_MS) {
            // Command came in too quickly, skip it
            try {
                conn.send("{\"status\":\"debounced\"}");
            } catch (Exception ignored) {}
            return;
        }
        lastCommandTime.put(conn, now);

        Platform.runLater(() -> {
            boolean handled = mainController.handleRemoteCommand(message);
            try {
                conn.send(handled ? "{\"status\":\"ok\"}" : "{\"status\":\"error\",\"message\":\"Unknown command\"}");
            } catch (Exception e) {
                AppLogger.log("Failed to send response");
            }
        });
    }

    private boolean handlePhoneAudioStatus(WebSocket conn, String message) {
        try {
            var node = objectMapper.readTree(message);
            if (node == null || !"phone_audio_status".equals(node.path("type").asText())) return false;
            String configId = authorizedVideoSources.get(conn);
            String status = node.path("status").asText("");
            if (configId != null && ("permission_denied".equals(status) || "failed".equals(status))) {
                YouTubeStreamingService.companionAudioUnavailable(configId);
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean handleVideoAuthorization(WebSocket conn, String message) {
        try {
            var node = objectMapper.readTree(message);
            if (node == null || !"video_source_auth".equals(node.path("type").asText())) return false;
            String configId = node.path("projectionId").asText("");
            String remoteIp = conn.getRemoteSocketAddress() == null || conn.getRemoteSocketAddress().getAddress() == null
                    ? "unknown" : conn.getRemoteSocketAddress().getAddress().getHostAddress();
            VideoAuthAttempts attempts = videoAuthAttempts.computeIfAbsent(remoteIp, ignored -> new VideoAuthAttempts());
            long now = System.currentTimeMillis();
            synchronized (attempts) {
                if (attempts.blockedUntil > now) {
                    conn.send("{\"type\":\"video_source_status\",\"status\":\"rate_limited\"}");
                    return true;
                }
                if (now - attempts.windowStartedAt >= 60_000) {
                    attempts.failures = 0;
                    attempts.windowStartedAt = now;
                }
            }
            char[] pin = node.path("pin").asText("").toCharArray();
            boolean authorized = BrowserProjectionServer.verifyCompanionPin(configId, pin);
            Arrays.fill(pin, '\0');
            if (authorized) {
                synchronized (attempts) {
                    attempts.failures = 0;
                    attempts.blockedUntil = 0;
                    attempts.windowStartedAt = now;
                }
                boolean busy = authorizedVideoSources.entrySet().stream()
                        .anyMatch(entry -> !entry.getKey().equals(conn) && configId.equals(entry.getValue()));
                if (busy) {
                    conn.send("{\"type\":\"video_source_status\",\"status\":\"source_already_connected\"}");
                    return true;
                }
                String previous = authorizedVideoSources.put(conn, configId);
                if (previous != null && !previous.equals(configId)) BrowserProjectionServer.companionDisconnected(previous);
                ProjectionOutputConfig config = mainController.getProjectionOutputConfig(configId);
                if (config != null) sendCompanionVideoSettings(conn, config);
                conn.send("{\"type\":\"video_source_status\",\"status\":\"authorized\"}");
                notifyVideoSourceConnected(configId);
                mainController.refreshCompanionAudioSourceChoices();
            } else {
                boolean rateLimited;
                synchronized (attempts) {
                    attempts.failures++;
                    if (attempts.failures >= 5) attempts.blockedUntil = now + 60_000;
                    rateLimited = attempts.blockedUntil > now;
                }
                conn.send(rateLimited
                        ? "{\"type\":\"video_source_status\",\"status\":\"rate_limited\"}"
                        : "{\"type\":\"video_source_status\",\"status\":\"unauthorized\"}");
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    public void onMessage(WebSocket conn, ByteBuffer message) {
        String configId = authorizedVideoSources.get(conn);
        if (configId == null) {
            conn.send("{\"type\":\"video_source_status\",\"status\":\"authorization_required\"}");
            return;
        }
        if (message != null && message.remaining() >= PHONE_AUDIO_MAGIC.length
                && message.get(message.position()) == PHONE_AUDIO_MAGIC[0]
                && message.get(message.position() + 1) == PHONE_AUDIO_MAGIC[1]
                && message.get(message.position() + 2) == PHONE_AUDIO_MAGIC[2]
                && message.get(message.position() + 3) == PHONE_AUDIO_MAGIC[3]) {
            handlePhoneAudioFrame(configId, message);
            return;
        }
        long now = System.currentTimeMillis();
        long previousFrameAt = lastVideoFrameAt.getOrDefault(conn, 0L);
        // Companion camera sources may run at up to 24 fps (about 41 ms/frame).
        if (now - previousFrameAt < 40) return;
        lastVideoFrameAt.put(conn, now);
        if (message == null || message.remaining() < 4 || message.remaining() > 8 * 1024 * 1024) {
            conn.send("{\"type\":\"video_source_status\",\"status\":\"invalid_frame\"}");
            return;
        }
        byte[] frame = new byte[message.remaining()];
        message.get(frame);
        boolean jpeg = (frame[0] & 0xff) == 0xff && (frame[1] & 0xff) == 0xd8
                && (frame[frame.length - 2] & 0xff) == 0xff && (frame[frame.length - 1] & 0xff) == 0xd9;
        if (jpeg) BrowserProjectionServer.publishCompanionFrame(configId, frame);
        Arrays.fill(frame, (byte) 0);
        if (!jpeg) conn.send("{\"type\":\"video_source_status\",\"status\":\"invalid_frame\"}");
    }

    private void handlePhoneAudioFrame(String configId, ByteBuffer message) {
        ByteBuffer packet = message.slice().order(ByteOrder.LITTLE_ENDIAN);
        if (packet.remaining() < 9 || packet.remaining() > MAX_PHONE_AUDIO_PACKET_BYTES) return;
        packet.position(PHONE_AUDIO_MAGIC.length);
        int sampleRate = packet.getInt();
        int channels = Byte.toUnsignedInt(packet.get());
        int payloadLength = packet.remaining();
        if (sampleRate != 16_000 || channels != 1 || payloadLength < 2 || (payloadLength & 1) != 0) return;
        byte[] pcm = new byte[payloadLength];
        packet.get(pcm);
        try {
            YouTubeStreamingService.submitCompanionAudio(configId, sampleRate, channels, pcm);
        } finally {
            Arrays.fill(pcm, (byte) 0);
        }
    }

    public void setCompanionAudioCaptureEnabled(String configId, boolean enabled) {
        String json;
        try {
            json = objectMapper.writeValueAsString(Map.of(
                    "type", "audio_capture_control",
                    "enabled", enabled));
        } catch (JsonProcessingException e) {
            return;
        }
        authorizedVideoSources.forEach((connection, connectedConfigId) -> {
            if (configId.equals(connectedConfigId) && connection.isOpen()) {
                try { connection.send(json); } catch (Exception ignored) { }
            }
        });
    }

    private void sendCompanionVideoSettings(WebSocket connection, ProjectionOutputConfig config) {
        try {
            String resolution = config.getVideoWidth() >= 1920 ? "1080p"
                    : config.getVideoWidth() >= 1280 ? "720p" : "480p";
            connection.send(objectMapper.writeValueAsString(Map.of(
                    "type", "video_capture_settings",
                    "resolution", resolution,
                    "fps", config.getVideoFrameRate())));
        } catch (Exception ignored) { }
    }

    public boolean isVideoSourceConnected(String configId) {
        return configId != null && authorizedVideoSources.containsValue(configId);
    }

    public Set<String> getConnectedVideoSourceIds() {
        return Set.copyOf(authorizedVideoSources.values());
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {
        if (conn != null) {
            ScheduledFuture<?> pingTask = pingTasks.remove(conn);
            if (pingTask != null) {
                pingTask.cancel(true);
            }
        }
        AppLogger.log("WebSocket error: " + ex.getMessage());
    }

    @Override
    public void onStart() {
        AppLogger.log("Phone remote WebSocket server started successfully");
    }

    private static final class VideoAuthAttempts {
        private int failures;
        private long blockedUntil;
        private long windowStartedAt;
    }

    private void notifyConnectionListeners(int count) {
        for (Consumer<Integer> listener : connectionListeners) {
            try {
                listener.accept(count);
            } catch (Exception ignored) {}
        }
    }

    private void notifyVideoSourceConnected(String configId) {
        for (Consumer<String> listener : videoSourceConnectionListeners) {
            try {
                listener.accept(configId);
            } catch (Exception ignored) {}
        }
    }

    public static String findLocalIpAddress() {
        // Prefer the local address selected by Windows' active default route. Enumerating
        // adapters first can accidentally advertise a VPN, virtual machine, or Docker IP.
        try (DatagramSocket routeProbe = new DatagramSocket()) {
            InetAddress probeAddress = InetAddress.getByAddress(new byte[]{8, 8, 8, 8});
            routeProbe.connect(probeAddress, 53);
            InetAddress routedAddress = routeProbe.getLocalAddress();
            NetworkInterface routedInterface = NetworkInterface.getByInetAddress(routedAddress);
            if (routedAddress != null && routedAddress.isSiteLocalAddress()
                    && isUsableLanInterface(routedInterface)) {
                return routedAddress.getHostAddress();
            }
        } catch (Exception e) {
            AppLogger.log("Could not determine the default-route LAN address: " + e.getMessage());
        }

        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            java.util.List<NetworkInterface> candidates = java.util.Collections.list(interfaces);
            candidates.sort(java.util.Comparator.comparingInt(PhoneRemoteServer::networkInterfacePriority));
            for (NetworkInterface networkInterface : candidates) {
                if (!isUsableLanInterface(networkInterface)) {
                    continue;
                }

                Enumeration<InetAddress> addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress() && address.isSiteLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            AppLogger.log("Could not inspect network interfaces: " + e.getMessage());
        }

        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            AppLogger.log("Could not determine local IP address: " + e.getMessage());
            return "localhost";
        }
    }

    private static boolean isUsableLanInterface(NetworkInterface networkInterface) {
        if (networkInterface == null) return false;
        try {
            return networkInterface.isUp() && !networkInterface.isLoopback()
                    && !networkInterface.isVirtual() && !isVpnOrVirtualAdapter(networkInterface);
        } catch (SocketException e) {
            return false;
        }
    }

    private static int networkInterfacePriority(NetworkInterface networkInterface) {
        String name = (networkInterface.getName() + " " + networkInterface.getDisplayName()).toLowerCase(java.util.Locale.ROOT);
        if (isVpnOrVirtualAdapter(networkInterface)) return 2;
        if (name.contains("wi-fi") || name.contains("wifi") || name.contains("wireless")
                || name.contains("wlan") || name.contains("ethernet")) return 0;
        return 1;
    }

    private static boolean isVpnOrVirtualAdapter(NetworkInterface networkInterface) {
        String name = (networkInterface.getName() + " " + networkInterface.getDisplayName()).toLowerCase(java.util.Locale.ROOT);
        return name.contains("vpn") || name.contains("wireguard") || name.contains("tap-")
                || name.contains("tun") || name.contains("virtual") || name.contains("vmware")
                || name.contains("virtualbox") || name.contains("docker") || name.contains("wsl")
                || name.contains("hyper-v") || name.contains("tailscale") || name.contains("zerotier");
    }
    public static synchronized PhoneRemoteServer getInstance() {
        return instance;
    }

    public void addConnectionListener(Consumer<Integer> listener) {
        connectionListeners.add(listener);
        listener.accept(getConnectionCount());
    }

    public void removeConnectionListener(Consumer<Integer> listener) {
        connectionListeners.remove(listener);
    }

    public void addVideoSourceConnectionListener(Consumer<String> listener) {
        videoSourceConnectionListeners.add(listener);
    }

    public void removeVideoSourceConnectionListener(Consumer<String> listener) {
        videoSourceConnectionListeners.remove(listener);
    }

    public int getConnectionCount() {
        return connectionCount.get();
    }
}

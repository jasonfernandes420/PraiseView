package com.praiseview.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.praiseview.model.ProjectionOutputConfig;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Local PIN-protected, read-only browser projection endpoint for one output. */
public final class BrowserProjectionServer {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, BrowserProjectionServer> RUNNING = new ConcurrentHashMap<>();
    private static final long SESSION_LIFETIME_SECONDS = 60 * 60;
    private static final int MAX_PIN_ATTEMPTS = 5;
    private static final long RATE_LIMIT_MILLIS = 60_000;
    private static final String COOKIE_NAME = "PRAISEVIEW_SESSION";
    private static final String VIEWER_HTML = """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>PraiseView Projection</title><style>
            *{box-sizing:border-box}[hidden]{display:none!important}html,body{margin:0;width:100%;height:100%;background:#000;color:#fff;font-family:Arial,sans-serif}
            #auth{height:100%;display:flex;align-items:center;justify-content:center}.card{width:min(90vw,360px);padding:28px;border:1px solid #555;background:#171717}
            h1{font-size:22px;margin:0 0 18px}input,button{font:inherit;padding:12px;width:100%;margin-top:10px}button{cursor:pointer}
            #error{min-height:1.3em;color:#ff9c9c;margin-top:10px}#viewer{width:100%;height:100%;position:relative;overflow:hidden;background:#000}
            #background{position:absolute;inset:0;background-color:#000;background-position:center;background-repeat:no-repeat;background-size:cover}#video,#videoStream{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;opacity:.5}#viewer:fullscreen{width:100vw;height:100vh}#slide{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;padding:6vw;white-space:pre-wrap;overflow-wrap:anywhere}
            #unavailable{position:absolute;inset:0;z-index:5;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;padding:24px;background:#000;color:#fff}
            #unavailable h1{font-size:clamp(24px,4vw,44px);margin:0 0 12px}#unavailable p{font-size:clamp(17px,2.2vw,26px);margin:6px}
            #sourceUnavailable{position:absolute;inset:0;z-index:4;display:flex;align-items:center;justify-content:center;text-align:center;padding:24px;background:#000;color:#fff;font-size:clamp(20px,3vw,36px)}
            #title{margin-bottom:2vh}#text{max-width:100%;white-space:pre-wrap}.controls{position:absolute;right:20px;top:20px;display:flex;gap:8px}.controls button{width:auto;margin:0;padding:12px 18px;background:rgba(255,255,255,.96);color:#111;border:2px solid #fff;border-radius:5px;font-weight:700;font-size:16px;box-shadow:0 2px 10px #0009}
            </style></head><body><section id="auth"><form class="card" id="pinForm"><h1>PraiseView Projection</h1><label for="pin">Enter the viewer PIN</label>
            <input id="pin" name="pin" inputmode="numeric" autocomplete="one-time-code" type="password" maxlength="12" required>
            <button type="submit">View projection</button><div id="error" role="status"></div></form></section>
            <section id="unavailable" role="status" hidden><h1>Source unavailable</h1><p>Check with the operator.</p><p>Waiting to reconnect…</p></section>
            <main id="viewer" hidden><div id="background"></div><img id="video" alt="" hidden><img id="videoStream" alt="" hidden><div id="sourceUnavailable" hidden>Video source unavailable. Check with the operator.</div><section id="slide"><div id="title"></div><div id="text"></div></section>
            <nav class="controls"><button id="fullscreen" type="button" aria-label="Enter full screen">Full screen</button></nav></main>
            <script>
            const auth=document.getElementById('auth'),viewer=document.getElementById('viewer'),unavailable=document.getElementById('unavailable'),error=document.getElementById('error');let timer,wasViewerActive=false,videoSourceEnabled=false,videoStreamStarted=false,videoStreamRetryTimer=null;
            function stopVideoStream(){const stream=document.getElementById('videoStream');if(videoStreamRetryTimer){clearTimeout(videoStreamRetryTimer);videoStreamRetryTimer=null}if(videoStreamStarted){stream.removeAttribute('src');videoStreamStarted=false}}
            function startVideoStream(){if(!videoSourceEnabled)return;const stream=document.getElementById('videoStream');if(videoStreamStarted)return;videoStreamStarted=true;stream.onerror=()=>{videoStreamStarted=false;stream.removeAttribute('src');videoStreamRetryTimer=setTimeout(startVideoStream,1000)};stream.src='/api/video-stream?t='+Date.now()}
            function showUnavailable(){if(unavailable.hidden)wasViewerActive=!viewer.hidden;auth.hidden=true;viewer.hidden=true;unavailable.hidden=false;clearInterval(timer)}
            async function refresh(){try{const r=await fetch('/api/state',{cache:'no-store'});if(r.status===401){showLogin();return}if(!r.ok){showUnavailable();return}const s=await r.json();
            unavailable.hidden=true;auth.hidden=true;viewer.hidden=false;
            const slide=document.getElementById('slide'),video=document.getElementById('video'),videoStream=document.getElementById('videoStream'),background=document.getElementById('background');viewer.style.backgroundColor=s.blackout||s.blank?'#000':(s.backgroundColor||'#000');
            background.style.backgroundColor=s.blackout||s.blank?'#000':(s.backgroundColor||'#000');
            const mediaFallback=s.type==='IMAGE'||s.type==='VIDEO';videoSourceEnabled=!!s.videoSourceConfigured&&!s.blank;video.hidden=true;videoStream.hidden=!videoSourceEnabled;videoStream.style.opacity=String((mediaFallback||s.blackout||s.clear)?1:(s.videoOpacity??0.5));
            const sourceUnavailable=document.getElementById('sourceUnavailable');if(!videoSourceEnabled||s.blackout||s.clear||s.blank)sourceUnavailable.hidden=!mediaFallback;
            if(videoSourceEnabled){fetch('/api/video-health',{cache:'no-store'}).then(r=>{const sourceStatus=document.getElementById('sourceUnavailable');videoStream.hidden=!r.ok;sourceStatus.hidden=r.ok;if(r.ok)startVideoStream();else stopVideoStream()}).catch(()=>{videoStream.hidden=true;document.getElementById('sourceUnavailable').hidden=false;stopVideoStream()})}else stopVideoStream()
            if(!mediaFallback&&!s.blackout&&!s.blank&&s.hasBackgroundImage){const imageUrl='/api/background?v='+encodeURIComponent(s.backgroundImageVersion||'');if(background.dataset.backgroundUrl!==imageUrl){background.style.backgroundImage='url("'+imageUrl+'")';background.dataset.backgroundUrl=imageUrl}}
            else{background.style.backgroundImage='none';background.dataset.backgroundUrl=''}
            slide.style.display=s.blackout||s.blank||s.clear||mediaFallback?'none':'flex';slide.style.opacity=String(s.textOpacity??1);slide.style.color=s.textColor||'#fff';slide.style.fontFamily=s.fontFamily||'Arial,sans-serif';
            const title=document.getElementById('title'),text=document.getElementById('text');title.textContent=s.blackout||s.blank?'':(s.title||'');title.style.fontSize=(s.titleFontSize||32)+'px';title.style.fontFamily=s.titleFontFamily||s.fontFamily||'Arial,sans-serif';title.style.color=s.titleTextColor||s.textColor||'#fff';title.hidden=!(s.showTitle||(s.showTitleAsFirstSlide&&s.type==='SONG'&&!s.text));
            text.textContent=s.blackout||s.blank||s.clear?'':(s.text||'');text.style.fontSize=(s.fontSize||48)+'px';text.style.lineHeight=((s.fontSize||48)+(s.lineSpacing||0))+'px';
            document.getElementById('text').style.textAlign=s.alignment||'center';document.getElementById('slide').style.opacity=String(s.textOpacity??1);
            }catch(e){showUnavailable()}}
            function showViewer(){unavailable.hidden=true;auth.hidden=true;viewer.hidden=false;wasViewerActive=true;refresh();clearInterval(timer);timer=setInterval(refresh,500)}
            function showLogin(){unavailable.hidden=true;viewer.hidden=true;auth.hidden=false;wasViewerActive=false;clearInterval(timer)}
            async function checkConnection(){try{const r=await fetch('/api/health',{cache:'no-store'});if(!r.ok)throw new Error('unavailable');if(!unavailable.hidden){if(wasViewerActive){viewer.hidden=false;unavailable.hidden=true;refresh()}else{unavailable.hidden=true;auth.hidden=false}}}catch(e){showUnavailable()}}
            setInterval(checkConnection,1000);
            document.getElementById('pinForm').addEventListener('submit',async e=>{e.preventDefault();error.textContent='';const pin=document.getElementById('pin').value;
            try{const r=await fetch('/api/session',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pin})});if(r.ok){document.getElementById('pin').value='';showViewer()}else{error.textContent=r.status===429?'Too many attempts. Wait one minute and try again.':'Incorrect PIN. Try again.'}}
            catch(err){error.textContent='Could not connect to PraiseView.'}});
            document.getElementById('fullscreen').addEventListener('click',async()=>{try{if(!document.fullscreenElement)await viewer.requestFullscreen();else await document.exitFullscreen()}catch(e){}});
            document.addEventListener('fullscreenchange',()=>{document.getElementById('fullscreen').hidden=!!document.fullscreenElement});
            document.addEventListener('keydown',e=>{if(e.key==='Escape'&&document.fullscreenElement)document.exitFullscreen()});
            </script></body></html>
            """;

    private final ProjectionOutputConfig config;
    private final HttpServer server;
    private final ExecutorService executor;
    private final Map<String, Long> sessions = new ConcurrentHashMap<>();
    private final Map<String, FailedAttempts> failedAttempts = new ConcurrentHashMap<>();
    private final AtomicInteger authorizedViewerCount = new AtomicInteger();
    private volatile PresentationState state = PresentationState.empty();
    private volatile Path backgroundImagePath;
    private volatile byte[] currentVideoFrame;
    private volatile long currentVideoFrameAt;
    private volatile String videoSourceError = "";
    private volatile boolean running = true;

    private BrowserProjectionServer(ProjectionOutputConfig config, int port) throws IOException {
        this.config = config;
        this.server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread thread = new Thread(r, "PraiseView-BrowserViewer-" + config.getId());
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
    }

    public static synchronized BrowserProjectionServer start(ProjectionOutputConfig config) throws IOException {
        if (config == null || config.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO)
            throw new IllegalArgumentException("Select a Browser Video Projection configuration.");
        if (!config.hasViewerPin()) throw new IllegalArgumentException("Set a viewer PIN before connecting this browser projection.");
        BrowserProjectionServer existing = RUNNING.get(config.getId());
        if (existing != null && existing.running) return existing;

        int preferredPort = Math.max(1024, Math.min(65535, config.getBrowserPort()));
        IOException lastError = null;
        for (int offset = 0; offset <= 20 && preferredPort + offset <= 65535; offset++) {
            int port = preferredPort + offset;
            try {
                BrowserProjectionServer created = new BrowserProjectionServer(config, port);
                RUNNING.put(config.getId(), created);
                config.setBrowserPort(port);
                return created;
            } catch (BindException e) {
                lastError = e;
            }
        }
        throw new IOException("Ports " + preferredPort + "–" + Math.min(65535, preferredPort + 20)
                + " are unavailable. Choose another browser port.", lastError);
    }

    public static BrowserProjectionServer get(String configId) { return RUNNING.get(configId); }
    public static boolean verifyCompanionPin(String configId, char[] pin) {
        BrowserProjectionServer server = RUNNING.get(configId);
        if (server == null || server.config.getSourceType() != ProjectionOutputConfig.SourceType.COMPANION_PHONE) return false;
        try { return server.config.verifyViewerPin(pin); }
        catch (Exception ignored) { return false; }
    }
    public static boolean publishCompanionFrame(String configId, byte[] frame) {
        BrowserProjectionServer server = RUNNING.get(configId);
        if (server == null || server.config.getSourceType() != ProjectionOutputConfig.SourceType.COMPANION_PHONE) return false;
        server.setVideoFrame(frame);
        return true;
    }
    public static void companionDisconnected(String configId) {
        BrowserProjectionServer server = RUNNING.get(configId);
        if (server != null && server.config.getSourceType() == ProjectionOutputConfig.SourceType.COMPANION_PHONE)
            server.setVideoSourceError("Companion phone disconnected.");
    }
    public static boolean isRunning(String configId) {
        BrowserProjectionServer server = RUNNING.get(configId);
        return server != null && server.running;
    }
    public static boolean isAnyRunning() { return RUNNING.values().stream().anyMatch(server -> server.running); }
    public int getPort() { return server.getAddress().getPort(); }
    public int getViewerCount() { pruneSessions(); return authorizedViewerCount.get(); }
    public boolean isVideoSourceAvailable() {
        return currentVideoFrame != null && System.currentTimeMillis() - currentVideoFrameAt <= 1500;
    }
    public String getVideoSourceError() { return videoSourceError; }
    public String getLocalUrl() { return "http://localhost:" + getPort() + "/webview"; }

    public List<String> getLanUrls() {
        List<String> urls = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) continue;
                Enumeration<InetAddress> addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address.isLoopbackAddress() || address.isLinkLocalAddress()) continue;
                    String host = address.getHostAddress();
                    if (address.getAddress().length == 16) host = "[" + host.split("%", 2)[0] + "]";
                    urls.add("http://" + host + ":" + getPort() + "/webview");
                }
            }
        } catch (Exception ignored) { }
        Collections.sort(urls);
        return urls;
    }

    public void publish(PresentationState state, String backgroundImagePath) {
        this.state = state == null ? PresentationState.empty() : state;
        try {
            this.backgroundImagePath = backgroundImagePath == null || backgroundImagePath.isBlank()
                    ? null : Path.of(backgroundImagePath).toAbsolutePath().normalize();
        } catch (RuntimeException ignored) {
            this.backgroundImagePath = null;
        }
    }

    public static void stop(String configId) {
        YouTubeStreamingService.stop(configId);
        VideoInputCaptureService.detach(configId);
        BrowserProjectionServer existing = RUNNING.remove(configId);
        if (existing != null) existing.stop();
    }

    public static void stopAll() {
        VideoInputCaptureService.stopAll();
        for (String configId : List.copyOf(RUNNING.keySet())) stop(configId);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if ("/webview".equals(path) && "GET".equals(method)) {
                send(exchange, 200, "text/html; charset=utf-8", VIEWER_HTML);
            } else if ("/api/health".equals(path) && "GET".equals(method)) {
                send(exchange, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/video-health".equals(path) && "GET".equals(method)) {
                if (!authorized(exchange)) { send(exchange, 401, "application/json; charset=utf-8", "{}"); return; }
                byte[] frame = getCurrentVideoFrame();
                boolean available = frame != null;
                if (frame != null) java.util.Arrays.fill(frame, (byte) 0);
                send(exchange, available ? 200 : 503, "application/json; charset=utf-8",
                        available ? "{\"available\":true}" : "{\"available\":false}");
            } else if ("/api/session".equals(path) && "POST".equals(method)) {
                authenticate(exchange);
            } else if ("/api/state".equals(path) && "GET".equals(method)) {
                if (!authorized(exchange)) { send(exchange, 401, "application/json; charset=utf-8", "{}"); return; }
                send(exchange, 200, "application/json; charset=utf-8", JSON.writeValueAsString(state));
            } else if ("/api/background".equals(path) && "GET".equals(method)) {
                if (!authorized(exchange)) { send(exchange, 401, "application/json; charset=utf-8", "{}"); return; }
                sendBackgroundImage(exchange);
            } else if ("/api/frame".equals(path) && "GET".equals(method)) {
                if (!authorized(exchange)) { send(exchange, 401, "application/json; charset=utf-8", "{}"); return; }
                sendVideoFrame(exchange);
            } else if ("/api/video-stream".equals(path) && "GET".equals(method)) {
                if (!authorized(exchange)) { send(exchange, 401, "application/json; charset=utf-8", "{}"); return; }
                streamVideoFrames(exchange);
            } else if ("/api/logout".equals(path) && "POST".equals(method)) {
                logout(exchange);
            } else {
                send(exchange, 404, "text/plain; charset=utf-8", "Not found");
            }
        } catch (Exception e) {
            send(exchange, 500, "text/plain; charset=utf-8", "Request failed");
        } finally {
            exchange.close();
        }
    }

    private void authenticate(HttpExchange exchange) throws IOException {
        String address = exchange.getRemoteAddress().getAddress().getHostAddress();
        FailedAttempts attempts = failedAttempts.computeIfAbsent(address, ignored -> new FailedAttempts());
        long now = System.currentTimeMillis();
        synchronized (attempts) {
            if (attempts.blockedUntil > now) {
                send(exchange, 429, "application/json; charset=utf-8", "{\"error\":\"rate_limited\"}");
                return;
            }
            if (now - attempts.windowStart > RATE_LIMIT_MILLIS) {
                attempts.windowStart = now;
                attempts.failures = 0;
            }
        }

        byte[] body = exchange.getRequestBody().readNBytes(2049);
        if (body.length > 2048) { send(exchange, 400, "application/json; charset=utf-8", "{}"); return; }
        char[] pin = null;
        boolean verified = false;
        try {
            JsonNode node = JSON.readTree(body);
            String value = node == null || node.get("pin") == null ? "" : node.get("pin").asText("");
            pin = value.toCharArray();
            verified = config.verifyViewerPin(pin);
        } catch (Exception ignored) {
            verified = false;
        } finally {
            if (pin != null) java.util.Arrays.fill(pin, '\0');
            java.util.Arrays.fill(body, (byte) 0);
        }

        if (!verified) {
            synchronized (attempts) {
                attempts.failures++;
                if (attempts.failures >= MAX_PIN_ATTEMPTS) attempts.blockedUntil = now + RATE_LIMIT_MILLIS;
            }
            send(exchange, attempts.blockedUntil > now ? 429 : 401,
                    "application/json; charset=utf-8", "{\"error\":\"unauthorized\"}");
            return;
        }

        synchronized (attempts) { attempts.failures = 0; attempts.blockedUntil = 0; }
        String token = UUID.randomUUID().toString();
        sessions.put(token, Instant.now().getEpochSecond() + SESSION_LIFETIME_SECONDS);
        authorizedViewerCount.set(sessions.size());
        exchange.getResponseHeaders().add("Set-Cookie", COOKIE_NAME + "=" + token
                + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + SESSION_LIFETIME_SECONDS);
        send(exchange, 200, "application/json; charset=utf-8", "{\"ok\":true}");
    }

    private boolean authorized(HttpExchange exchange) {
        pruneSessions();
        String token = cookie(exchange.getRequestHeaders(), COOKIE_NAME);
        return token != null && sessions.containsKey(token);
    }

    private void logout(HttpExchange exchange) throws IOException {
        String token = cookie(exchange.getRequestHeaders(), COOKIE_NAME);
        if (token != null) sessions.remove(token);
        authorizedViewerCount.set(sessions.size());
        exchange.getResponseHeaders().add("Set-Cookie", COOKIE_NAME + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        send(exchange, 200, "application/json; charset=utf-8", "{\"ok\":true}");
    }

    private void sendBackgroundImage(HttpExchange exchange) throws IOException {
        Path imagePath = backgroundImagePath;
        if (imagePath == null || !Files.isRegularFile(imagePath)) {
            send(exchange, 404, "text/plain; charset=utf-8", "Background image unavailable");
            return;
        }
        String extension = imagePath.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        String contentType = extension.endsWith(".png") ? "image/png"
                : extension.endsWith(".jpg") || extension.endsWith(".jpeg") ? "image/jpeg"
                : extension.endsWith(".gif") ? "image/gif"
                : extension.endsWith(".webp") ? "image/webp"
                : extension.endsWith(".bmp") ? "image/bmp" : null;
        if (contentType == null) {
            send(exchange, 415, "text/plain; charset=utf-8", "Unsupported background image type");
            return;
        }
        if (Files.size(imagePath) > 25L * 1024 * 1024) {
            send(exchange, 413, "text/plain; charset=utf-8", "Background image is too large");
            return;
        }
        byte[] bytes = Files.readAllBytes(imagePath);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", contentType);
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        java.util.Arrays.fill(bytes, (byte) 0);
    }

    public void setVideoFrame(byte[] frame) {
        if (frame == null || frame.length == 0) return;
        currentVideoFrame = frame.clone();
        currentVideoFrameAt = System.currentTimeMillis();
        videoSourceError = "";
    }

    public byte[] getCurrentVideoFrame() {
        byte[] frame = currentVideoFrame;
        if (frame == null || System.currentTimeMillis() - currentVideoFrameAt > 1500) return null;
        return frame.clone();
    }

    public long getCurrentVideoFrameTimestamp() {
        return currentVideoFrame != null && System.currentTimeMillis() - currentVideoFrameAt <= 1500
                ? currentVideoFrameAt : 0;
    }

    public void setVideoSourceError(String message) {
        videoSourceError = message == null ? "Video source unavailable." : message;
        currentVideoFrame = null;
        currentVideoFrameAt = 0;
    }

    private void sendVideoFrame(HttpExchange exchange) throws IOException {
        byte[] publishedFrame = currentVideoFrame;
        if (publishedFrame == null || System.currentTimeMillis() - currentVideoFrameAt > 1500) {
            send(exchange, 503, "application/json; charset=utf-8", "{\"error\":\"source_unavailable\"}");
            return;
        }
        byte[] frame = publishedFrame.clone();
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "image/jpeg");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, frame.length);
        try { exchange.getResponseBody().write(frame); }
        finally { java.util.Arrays.fill(frame, (byte) 0); }
    }

    private void streamVideoFrames(HttpExchange exchange) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "multipart/x-mixed-replace; boundary=praiseviewframe");
        headers.set("Cache-Control", "no-store, no-cache, must-revalidate");
        headers.set("Pragma", "no-cache");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, 0);
        long previousFrameAt = 0;
        long lastAuthorizationCheck = 0;
        try (var output = exchange.getResponseBody()) {
            while (running) {
                long now = System.currentTimeMillis();
                if (now - lastAuthorizationCheck >= 1000) {
                    if (!authorized(exchange)) return;
                    lastAuthorizationCheck = now;
                }
                long frameAt = currentVideoFrameAt;
                byte[] frame = currentVideoFrame;
                if (frame != null && frameAt > previousFrameAt
                        && System.currentTimeMillis() - frameAt <= 1500) {
                    output.write("--praiseviewframe\r\nContent-Type: image/jpeg\r\nContent-Length: ".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    output.write(Integer.toString(frame.length).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    output.write("\r\n\r\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    output.write(frame);
                    output.write("\r\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    output.flush();
                    previousFrameAt = frameAt;
                }
                try { Thread.sleep(20); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
        } catch (IOException disconnected) {
            // Viewer closed its stream.
        }
    }

    private void pruneSessions() {
        long now = Instant.now().getEpochSecond();
        sessions.entrySet().removeIf(entry -> entry.getValue() <= now);
        authorizedViewerCount.set(sessions.size());
    }

    private static String cookie(Headers headers, String name) {
        List<String> cookies = headers.get("Cookie");
        if (cookies == null) return null;
        for (String header : cookies) for (String item : header.split(";")) {
            String[] pair = item.trim().split("=", 2);
            if (pair.length == 2 && name.equals(pair[0])) return pair[1];
        }
        return null;
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", contentType);
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("X-Frame-Options", "DENY");
        headers.set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; img-src 'self' blob:; form-action 'self'; base-uri 'none'; frame-ancestors 'none'");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private synchronized void stop() {
        if (!running) return;
        running = false;
        sessions.clear();
        setVideoSourceError("Projection disconnected.");
        failedAttempts.clear();
        authorizedViewerCount.set(0);
        server.stop(1);
        executor.shutdownNow();
    }

    private static final class FailedAttempts {
        private long windowStart = System.currentTimeMillis();
        private long blockedUntil;
        private int failures;
    }

    public record PresentationState(String title, String type, String text, boolean blackout,
                                    boolean clear, boolean blank, String backgroundColor,
                                    String textColor, String fontFamily, double fontSize,
                                    String titleFontFamily, double titleFontSize, boolean showTitle,
                                    boolean showTitleAsFirstSlide, String titleTextColor,
                                    double lineSpacing, String alignment,
                                    boolean hasBackgroundImage, String backgroundImageVersion,
                                    double videoOpacity, double textOpacity,
                                    boolean videoSourceConfigured) {
        public static PresentationState empty() {
            return new PresentationState("", "", "", false, true, false,
                    "#000000", "#FFFFFF", "Arial", 48, "Arial", 32, false, false,
                    "#FFD700", 8, "center", false, "", 0.5, 1.0, false);
        }
    }
}

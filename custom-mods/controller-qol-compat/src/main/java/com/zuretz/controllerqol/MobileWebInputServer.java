package com.zuretz.controllerqol;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight local-only HTTP server (Java 25 built-in jdk.httpserver) serving the Minecraft-styled
 * Mobile Web Input UI. Strictly restricted to private LAN / Tailscale subnets + per-machine 4-digit PIN.
 */
final class MobileWebInputServer {
    private static final String HTML_RESOURCE = "/assets/controller_qol_compat/web/mobile_input.html";
    private static final int MAX_BODY_BYTES = 16 * 1024;

    private static MobileInputConfig config;
    private static HttpServer server;
    private static ExecutorService executor;
    private static byte[] cachedHtmlBytes;

    private MobileWebInputServer() {
    }

    static synchronized void initialize() {
        config = MobileInputConfig.load();
        if (config.isEnabled()) {
            startInternal();
        }
    }

    static synchronized boolean isRunning() {
        return server != null;
    }

    static synchronized boolean isEnabled() {
        return config != null && config.isEnabled() && server != null;
    }

    static synchronized int port() {
        if (server != null) {
            return server.getAddress().getPort();
        }
        return config != null ? config.port() : MobileInputConfig.DEFAULT_PORT;
    }

    static synchronized int startEphemeralForTest(String testPin) throws IOException {
        shutdown();
        config = MobileInputConfig.forTest(0, testPin);
        startOnAddress(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        return server != null ? server.getAddress().getPort() : -1;
    }

    static synchronized String pin() {
        return config != null ? config.pin() : "";
    }

    static synchronized boolean enableAndStart() {
        if (config == null) {
            config = MobileInputConfig.load();
        }
        config.setEnabled(true);
        config.ensurePinGenerated();
        config.save();
        if (server == null) {
            startInternal();
        }
        return server != null;
    }

    static synchronized void shutdown() {
        if (server != null) {
            try {
                server.stop(0);
            } catch (Exception ignored) {
            }
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    static String buildPrimaryPairingUrl() {
        MobileInputLogic.DisplayAddresses addrs = MobileInputLogic.discoverDisplayAddresses();
        return "http://" + addrs.primaryHost() + ":" + port() + "/?k=" + pin();
    }

    static String buildBannerText() {
        if (!isEnabled()) {
            return "📱 点此开启手机网页打字";
        }
        MobileInputLogic.DisplayAddresses addrs = MobileInputLogic.discoverDisplayAddresses();
        String hostInfo;
        if (addrs.lanIpv4() != null && addrs.overlayIpv4() != null) {
            hostInfo = addrs.lanIpv4() + " / " + addrs.overlayIpv4();
        } else {
            hostInfo = addrs.primaryHost();
        }
        return "📱 手机打字 http://" + hostInfo + ":" + port() + " (PIN:" + pin() + " 点此复制)";
    }

    private static void startInternal() {
        if (server != null) {
            return;
        }
        config.ensurePinGenerated();
        int bindPort = config.port();
        try {
            startOnAddress(new InetSocketAddress(bindPort));
            ControllerQolEntrypoint.LOGGER.info(
                    "Mobile Web Input started on private LAN/Tailscale port {} (PIN protected).", bindPort);
        } catch (IOException e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to bind Mobile Web Input on port {}", bindPort, e);
        }
    }

    private static void startOnAddress(InetSocketAddress bindAddress) throws IOException {
        HttpServer srv = HttpServer.create(bindAddress, 16);
        ExecutorService pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "ControllerQoL-MobileInput");
            t.setDaemon(true);
            return t;
        });
        srv.setExecutor(pool);
        srv.createContext("/", MobileWebInputServer::handleRoot);
        srv.createContext("/api/ping", MobileWebInputServer::handlePing);
        srv.createContext("/api/state", MobileWebInputServer::handleState);
        srv.createContext("/api/sync", MobileWebInputServer::handleSync);
        srv.createContext("/api/complete", MobileWebInputServer::handleComplete);
        srv.createContext("/api/submit", MobileWebInputServer::handleSubmit);
        srv.start();
        server = srv;
        executor = pool;
    }

    private static boolean checkPrivateSubnet(HttpExchange exchange) throws IOException {
        InetSocketAddress remote = exchange.getRemoteAddress();
        InetAddress addr = remote != null ? remote.getAddress() : null;
        if (!MobileInputLogic.isAllowedPrivateAddress(addr)) {
            sendPlain(exchange, 403, "Forbidden: private network access only.");
            return false;
        }
        return true;
    }

    private static boolean checkAuth(HttpExchange exchange) throws IOException {
        if (!checkPrivateSubnet(exchange)) {
            return false;
        }
        String provided = exchange.getRequestHeaders().getFirst("X-MC-Pin");
        String expected = pin();
        if (!MobileInputLogic.constantTimePinEquals(expected, provided)) {
            JsonObject err = new JsonObject();
            err.addProperty("ok", false);
            err.addProperty("authRequired", true);
            sendJson(exchange, 401, err);
            return false;
        }
        return true;
    }

    private static void handleRoot(HttpExchange exchange) throws IOException {
        if (!checkPrivateSubnet(exchange)) {
            return;
        }
        String path = exchange.getRequestURI().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            sendPlain(exchange, 404, "Not Found");
            return;
        }
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendPlain(exchange, 405, "Method Not Allowed");
            return;
        }
        byte[] html = loadHtmlBytes();
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
        exchange.sendResponseHeaders(200, html.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(html);
        }
    }

    private static void handlePing(HttpExchange exchange) throws IOException {
        if (!checkAuth(exchange)) {
            return;
        }
        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        sendJson(exchange, 200, ok);
    }

    private static void handleState(HttpExchange exchange) throws IOException {
        if (!checkAuth(exchange)) {
            return;
        }
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendPlain(exchange, 405, "Method Not Allowed");
            return;
        }
        sendJson(exchange, 200, MobileInputGameBridge.pollState());
    }

    private static void handleSync(HttpExchange exchange) throws IOException {
        if (!checkAuth(exchange)) {
            return;
        }
        JsonObject body = readJsonBody(exchange);
        if (body == null) {
            return;
        }
        String target = getString(body, "target", "chat");
        String text = getString(body, "text", "");
        sendJson(exchange, 200, MobileInputGameBridge.syncText(target, text));
    }

    private static void handleComplete(HttpExchange exchange) throws IOException {
        if (!checkAuth(exchange)) {
            return;
        }
        JsonObject body = readJsonBody(exchange);
        if (body == null) {
            return;
        }
        String text = getString(body, "text", "");
        int cursor = body.has("cursor") && body.get("cursor").isJsonPrimitive()
                ? body.get("cursor").getAsInt()
                : text.length();
        boolean forceAll = body.has("forceAllPlayers")
                && body.get("forceAllPlayers").isJsonPrimitive()
                && body.get("forceAllPlayers").getAsBoolean();
        sendJson(exchange, 200, MobileInputGameBridge.complete(text, cursor, forceAll));
    }

    private static void handleSubmit(HttpExchange exchange) throws IOException {
        if (!checkAuth(exchange)) {
            return;
        }
        JsonObject body = readJsonBody(exchange);
        if (body == null) {
            return;
        }
        String target = getString(body, "target", "chat");
        String text = getString(body, "text", "");
        String action = getString(body, "action", "submit");
        sendJson(exchange, 200, MobileInputGameBridge.submit(target, text, action));
    }

    private static JsonObject readJsonBody(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendPlain(exchange, 405, "Method Not Allowed");
            return null;
        }
        byte[] bytes;
        try (InputStream is = exchange.getRequestBody()) {
            bytes = is.readNBytes(MAX_BODY_BYTES + 1);
        }
        if (bytes.length > MAX_BODY_BYTES) {
            sendPlain(exchange, 413, "Payload Too Large");
            return null;
        }
        try {
            return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            sendPlain(exchange, 400, "Invalid JSON");
            return null;
        }
    }

    private static String getString(JsonObject obj, String key, String def) {
        if (obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()) {
            return obj.get(key).getAsString();
        }
        return def;
    }

    private static synchronized byte[] loadHtmlBytes() {
        if (cachedHtmlBytes != null) {
            return cachedHtmlBytes;
        }
        try (InputStream is = MobileWebInputServer.class.getResourceAsStream(HTML_RESOURCE)) {
            if (is != null) {
                cachedHtmlBytes = is.readAllBytes();
                return cachedHtmlBytes;
            }
        } catch (IOException e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to read {}", HTML_RESOURCE, e);
        }
        return "<html><body>Missing mobile_input.html</body></html>".getBytes(StandardCharsets.UTF_8);
    }

    private static void sendJson(HttpExchange exchange, int status, JsonObject payload) throws IOException {
        byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendPlain(HttpExchange exchange, int status, String msg) throws IOException {
        byte[] bytes = msg.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}

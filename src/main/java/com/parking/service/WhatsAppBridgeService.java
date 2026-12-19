package com.parking.service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Base64;

/**
 * Manages the local Node.js WhatsApp Web bridge on 127.0.0.1:3847 so the user's
 * personal WhatsApp account can send automated QR pass images & greetings after one QR scan.
 */
public class WhatsAppBridgeService {

    public static class BridgeStatus {
        private final boolean reachable;
        private final boolean ready;
        private final boolean authenticated;
        private final String phoneNumber;
        private final String statusText;
        private final BufferedImage qrImage;

        public BridgeStatus(boolean reachable, boolean ready, boolean authenticated,
                            String phoneNumber, String statusText, BufferedImage qrImage) {
            this.reachable = reachable;
            this.ready = ready;
            this.authenticated = authenticated;
            this.phoneNumber = phoneNumber;
            this.statusText = statusText;
            this.qrImage = qrImage;
        }

        public boolean isReachable() { return reachable; }
        public boolean isReady() { return ready; }
        public boolean isAuthenticated() { return authenticated; }
        public String getPhoneNumber() { return phoneNumber; }
        public String getStatusText() { return statusText; }
        public BufferedImage getQrImage() { return qrImage; }
    }

    private static final String BASE_URL = "http://127.0.0.1:3847";
    private static volatile Process bridgeProcess;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public static String getBridgeBaseUrl() {
        return BASE_URL;
    }

    public synchronized void ensureBridgeStarted() throws IOException {
        if (getStatus().isReachable()) {
            return;
        }
        if (bridgeProcess != null && bridgeProcess.isAlive()) {
            return;
        }

        Path bridgeDir = resolveBridgeDir();
        if (bridgeDir == null || !Files.exists(bridgeDir.resolve("server.js"))) {
            throw new IOException("whatsapp-bridge/server.js not found in workspace.");
        }
        if (!Files.exists(bridgeDir.resolve("node_modules"))) {
            throw new IOException("whatsapp-bridge/node_modules missing. Run 'npm install' in whatsapp-bridge.");
        }

        ProcessBuilder pb = new ProcessBuilder("node", "server.js");
        pb.directory(bridgeDir.toFile());
        pb.redirectErrorStream(true);
        File logFile = bridgeDir.resolve("bridge.log").toFile();
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile));
        bridgeProcess = pb.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (bridgeProcess != null && bridgeProcess.isAlive()) {
                bridgeProcess.destroy();
            }
        }));
    }

    public BridgeStatus getStatus() {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(BASE_URL + "/status"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return new BridgeStatus(false, false, false, null, "Bridge returned HTTP " + resp.statusCode(), null);
            }
            String json = resp.body();
            boolean ready = extractBoolean(json, "ready");
            boolean authenticated = extractBoolean(json, "authenticated");
            String phone = extractString(json, "phoneNumber");
            String statusText = extractString(json, "statusText");
            String qrDataUrl = extractString(json, "qrDataUrl");
            BufferedImage qrImg = decodeDataUrl(qrDataUrl);
            return new BridgeStatus(true, ready, authenticated, phone,
                    statusText != null ? statusText : "Running", qrImg);
        } catch (Exception ex) {
            return new BridgeStatus(false, false, false, null, "Bridge not running", null);
        }
    }

    public void logout() throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(BASE_URL + "/logout"))
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private Path resolveBridgeDir() {
        Path direct = Paths.get("whatsapp-bridge");
        if (Files.isDirectory(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Paths.get("..", "whatsapp-bridge");
        if (Files.isDirectory(parent)) {
            return parent.toAbsolutePath();
        }
        return null;
    }

    private static boolean extractBoolean(String json, String key) {
        if (json == null) {
            return false;
        }
        String token = "\"" + key + "\":";
        int idx = json.indexOf(token);
        if (idx < 0) {
            return false;
        }
        int start = idx + token.length();
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) {
            start++;
        }
        return json.startsWith("true", start);
    }

    private static String extractString(String json, String key) {
        if (json == null) {
            return null;
        }
        String token = "\"" + key + "\":";
        int idx = json.indexOf(token);
        if (idx < 0) {
            return null;
        }
        int start = idx + token.length();
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) {
            start++;
        }
        if (start >= json.length() || json.startsWith("null", start)) {
            return null;
        }
        if (json.charAt(start) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(++i);
                switch (next) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    default -> sb.append(next);
                }
            } else if (c == '"') {
                return sb.toString();
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    private static BufferedImage decodeDataUrl(String dataUrl) {
        if (dataUrl == null || !dataUrl.contains(",")) {
            return null;
        }
        try {
            String base64 = dataUrl.substring(dataUrl.indexOf(',') + 1);
            byte[] bytes = Base64.getDecoder().decode(base64);
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (Exception ex) {
            return null;
        }
    }
}

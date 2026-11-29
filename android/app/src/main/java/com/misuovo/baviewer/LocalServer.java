package com.misuovo.baviewer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 极简 loopback HTTP 服务（纯 Java，不依赖 Android，方便在 PC 上跑测试）。
 *
 * 之所以不用 file:// 或 WebViewAssetLoader：页面里已经有 /model/*、/__settings
 * 这类绝对路径，而且模型要从 App 私有目录流式读取，自己起一个本地端口最省事，
 * 也能让 Windows 版和手机版共用同一份 web/** 代码。
 */
final class LocalServer {

    /** 内容来源。Android 端用 assets + MediaStore 实现，测试时用普通目录。 */
    interface Root {
        /** 返回静态文件内容；不存在返回 null。 */
        byte[] asset(String path) throws IOException;

        /** 返回模型文件；不存在返回 null。 */
        File model(String name);

        /** 把请求体存成用户可见的文件，返回展示用的路径。 */
        String save(String name, InputStream body, long length) throws IOException;
    }

    private static final int[] PORTS = {47821, 47822, 47823, 0};

    private final Root root;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private ServerSocket server;
    private volatile boolean running = true;

    LocalServer(Root root) {
        this.root = root;
    }

    int start() throws IOException {
        IOException last = null;
        for (int p : PORTS) {
            try {
                ServerSocket s = new ServerSocket();
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), p), 64);
                server = s;
                break;
            } catch (IOException e) {
                last = e;
            }
        }
        if (server == null) throw last != null ? last : new IOException("no free port");

        final ServerSocket ss = server;
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    final Socket c = ss.accept();
                    pool.execute(() -> handle(c));
                } catch (IOException e) {
                    // accept 在 stop() 时必然抛异常，忽略
                }
            }
        }, "ba-http");
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (IOException ignored) {
        }
        pool.shutdownNow();
    }

    // ---------------------------------------------------------------- request

    private void handle(Socket socket) {
        try {
            socket.setSoTimeout(60000);
            socket.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(socket.getInputStream(), 65536);
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 65536);

            while (running) {
                String requestLine = readLine(in);
                if (requestLine == null || requestLine.isEmpty()) break;

                Map<String, String> headers = readHeaders(in);
                int sp1 = requestLine.indexOf(' ');
                int sp2 = requestLine.lastIndexOf(' ');
                if (sp1 < 0 || sp2 <= sp1) break;
                String method = requestLine.substring(0, sp1);
                String target = requestLine.substring(sp1 + 1, sp2);

                boolean close = "close".equalsIgnoreCase(headers.get("connection"));

                try {
                    route(method, target, headers, in, out, close);
                } catch (Exception e) {
                    try {
                        writeText(out, 500, "Internal error", close);
                    } catch (IOException ignored) {
                    }
                }
                out.flush();
                if (close) break;
            }
        } catch (IOException ignored) {
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void route(String method, String target, Map<String, String> headers,
                       InputStream in, OutputStream out, boolean close) throws IOException {
        String path = target;
        String query = "";
        int q = path.indexOf('?');
        if (q >= 0) {
            query = path.substring(q + 1);
            path = path.substring(0, q);
        }
        path = decode(path);
        if (path.isEmpty() || path.equals("/")) path = "/index.html";

        // 导出落盘：页面 POST blob 到这里，避免 blob: URL 在 WebView 里存不下来
        if (path.equals("/__save")) {
            if (!"POST".equalsIgnoreCase(method)) {
                writeText(out, 405, "Method not allowed", close);
                return;
            }
            String name = sanitizeFileName(param(query, "name"));
            long len = parseLong(headers.get("content-length"), -1);
            String saved = root.save(name, in, len);
            writeJson(out, 200, "{\"ok\":true,\"path\":\"" + escape(saved) + "\"}", close);
            return;
        }

        // 桌面版专有的「保存到…」，手机端返回 404 让那一行保持隐藏
        if (path.startsWith("/__")) {
            writeText(out, 404, "Not found", close);
            return;
        }

        if (path.startsWith("/model/")) {
            serveModel(path.substring("/model/".length()), method, out, close);
            return;
        }

        serveAsset(path, method, out, close);
    }

    private void serveModel(String rawName, String method, OutputStream out, boolean close)
            throws IOException {
        String name = rawName;
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        if (name.isEmpty() || name.contains("..")) {
            writeText(out, 404, "Not found", close);
            return;
        }

        File f = root.model(name);
        if (f == null || !f.isFile()) {
            writeText(out, 404, "Not found", close);
            return;
        }

        long len = f.length();
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + mime(name) + "\r\n"
                + "Content-Length: " + len + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: " + (close ? "close" : "keep-alive") + "\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        if ("HEAD".equalsIgnoreCase(method)) return;

        try (FileInputStream fis = new FileInputStream(f)) {
            copy(fis, out, len);
        }
    }

    private void serveAsset(String path, String method, OutputStream out, boolean close)
            throws IOException {
        String clean = path.startsWith("/") ? path.substring(1) : path;
        if (clean.contains("..")) {
            writeText(out, 404, "Not found", close);
            return;
        }

        byte[] body = root.asset(clean);
        if (body == null) {
            writeText(out, 404, "Not found", close);
            return;
        }

        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + mime(clean) + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-cache\r\n"
                + "Connection: " + (close ? "close" : "keep-alive") + "\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        if ("HEAD".equalsIgnoreCase(method)) return;
        out.write(body);
    }

    // ---------------------------------------------------------------- helpers

    private static void writeText(OutputStream out, int code, String text, boolean close)
            throws IOException {
        byte[] b = text.getBytes("UTF-8");
        String head = "HTTP/1.1 " + code + " " + statusText(code) + "\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Connection: " + (close ? "close" : "keep-alive") + "\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(b);
    }

    private static void writeJson(OutputStream out, int code, String json, boolean close)
            throws IOException {
        byte[] b = json.getBytes("UTF-8");
        String head = "HTTP/1.1 " + code + " " + statusText(code) + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: " + (close ? "close" : "keep-alive") + "\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(b);
    }

    private static String statusText(int code) {
        switch (code) {
            case 200: return "OK";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            default: return "Error";
        }
    }

    static void copy(InputStream in, OutputStream out, long length) throws IOException {
        byte[] buf = new byte[65536];
        if (length < 0) {                       // 没有 Content-Length：读到流结束
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return;
        }
        long left = length;
        while (left > 0) {
            int want = (int) Math.min(buf.length, left);
            int n = in.read(buf, 0, want);
            if (n < 0) break;
            out.write(buf, 0, n);
            left -= n;
        }
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder(64);
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
        }
        if (!any && c == -1) return null;
        return sb.toString();
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> h = new HashMap<>();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            h.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                    line.substring(colon + 1).trim());
        }
        return h;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String param(String query, String key) {
        if (query == null || query.isEmpty()) return null;
        for (String kv : query.split("&")) {
            int eq = kv.indexOf('=');
            if (eq < 0) continue;
            if (kv.substring(0, eq).equals(key)) return decode(kv.substring(eq + 1));
        }
        return null;
    }

    private static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String sanitizeFileName(String name) {
        if (name == null || name.isEmpty()) name = "export.bin";
        name = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
        if (name.isEmpty() || name.startsWith(".")) name = "export" + name;
        return name;
    }

    static String mime(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html; charset=utf-8";
        if (n.endsWith(".js") || n.endsWith(".mjs")) return "text/javascript; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".json")) return "application/json; charset=utf-8";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".ico")) return "image/x-icon";
        if (n.endsWith(".glb")) return "model/gltf-binary";
        if (n.endsWith(".gltf")) return "model/gltf+json";
        if (n.endsWith(".wasm")) return "application/wasm";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".txt") || n.endsWith(".md")) return "text/plain; charset=utf-8";
        return "application/octet-stream";
    }
}

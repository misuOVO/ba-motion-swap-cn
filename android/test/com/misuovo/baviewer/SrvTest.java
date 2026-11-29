package com.misuovo.baviewer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 把真正的 LocalServer 跑在 JVM 上，用目录当 assets / models，
 * 然后由外部脚本发 HTTP 请求验证。只用于开发期自测。
 */
public class SrvTest {
    public static void main(String[] args) throws Exception {
        Path webRoot = Paths.get(args[0]).toAbsolutePath().normalize();
        Path modelsRoot = Paths.get(args[1]).toAbsolutePath().normalize();
        Path saveRoot = Paths.get(args[2]).toAbsolutePath().normalize();
        Files.createDirectories(saveRoot);

        LocalServer.Root root = new LocalServer.Root() {
            @Override
            public byte[] asset(String path) throws IOException {
                Path p = webRoot.resolve(path).normalize();
                if (!p.startsWith(webRoot) || !Files.isRegularFile(p)) return null;
                return Files.readAllBytes(p);
            }

            @Override
            public File model(String name) {
                File f = modelsRoot.resolve(name).toFile();
                return f.isFile() ? f : null;
            }

            @Override
            public String save(String name, InputStream body, long length) throws IOException {
                File f = new File(saveRoot.toFile(), name);
                try (OutputStream os = Files.newOutputStream(f.toPath())) {
                    LocalServer.copy(body, os, length);
                }
                return "Download/BA-Motion-Swap/" + name;
            }
        };

        LocalServer server = new LocalServer(root);
        int port = server.start();
        System.out.println("PORT=" + port);
        System.out.flush();
        Thread.sleep(10 * 60 * 1000);
    }
}
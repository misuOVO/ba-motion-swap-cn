package com.misuovo.baviewer;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 从 BlueArchiveModels 镜像拉全部 .glb。逻辑和 Windows 版 ModelPack.cs 一模一样：
 * 4 线程、镜像回退、.part 半成品、glTF 魔术头 + 尺寸校验。
 */
final class ModelPack {
    static final String UPSTREAM =
            "https://raw.githubusercontent.com/lihaohong6/BlueArchiveModels/"
                    + "06bb8e91b0b93ce9f8bf26c80ee94046fd1cb734/";

    static final String[] MIRRORS = {
            "https://ghfast.top/",
            "https://gh-proxy.com/",
            "https://ghproxy.net/",
    };

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36";

    private static final int WORKERS = 4;

    static final class Item {
        final String file;
        final long size;
        final String base;

        Item(String file, long size) {
            this(file, size, "");
        }

        Item(String file, long size, String base) {
            this.file = file;
            this.size = size;
            this.base = base;
        }
    }

    interface Listener {
        /** 任意线程调用。 */
        void progress(int done, int total, long bytes, String current);
    }

    private static List<Item> cache;

    private ModelPack() {}

    static File dir(Context ctx) {
        File d = ctx.getExternalFilesDir("models");
        if (d == null) d = new File(ctx.getFilesDir(), "models");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static synchronized List<Item> manifest(Context ctx) throws Exception {
        if (cache != null) return cache;

        InputStream is = ctx.getAssets().open("web/models.json");
        ByteArrayOutputStream bos = new ByteArrayOutputStream(131072);
        byte[] buf = new byte[65536];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();

        JSONArray arr = new JSONObject(bos.toString("UTF-8")).getJSONArray("models");
        List<Item> list = new ArrayList<>(arr.length());
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (!o.has("file")) continue;
            String name = o.optString("file", null);
            if (name == null || name.isEmpty() || !seen.add(name)) continue;
            list.add(new Item(name, o.optLong("size", 0), o.optString("base", "")));
        }
        cache = list;
        return list;
    }

    static boolean looksValid(File f, long expected) {
        try {
            if (!f.isFile() || f.length() < 1024) return false;
            if (expected > 0 && Math.abs(f.length() - expected) > 1024) return false;
            try (InputStream in = new FileInputStream(f)) {
                byte[] h = new byte[4];
                int n = in.read(h);
                return n == 4 && h[0] == 'g' && h[1] == 'l' && h[2] == 'T' && h[3] == 'F';
            }
        } catch (IOException e) {
            return false;
        }
    }

    static List<Item> missing(Context ctx, File dir) throws Exception {
        List<Item> todo = new ArrayList<>();
        for (Item it : manifest(ctx)) {
            if (!looksValid(new File(dir, it.file), it.size)) todo.add(it);
        }
        return todo;
    }

    static long missingBytes(Context ctx, File dir) throws Exception {
        long sum = 0;
        for (Item it : missing(ctx, dir)) sum += Math.max(it.size, 0);
        return sum;
    }

    /** 把文件名列表解析成清单项，保持 models.json 的顺序。 */
    static List<Item> pick(Context ctx, java.util.Collection<String> files) throws Exception {
        if (files == null || files.isEmpty()) return Collections.emptyList();
        java.util.Set<String> want = new java.util.HashSet<>(files);
        List<Item> out = new ArrayList<>();
        for (Item it : manifest(ctx)) if (want.contains(it.file)) out.add(it);
        return out;
    }

    /** 下载全部模型。返回下载失败的模型名。 */
    static List<String> download(Context ctx, File dir, Listener listener, AtomicBoolean cancel) {
        return download(ctx, dir, null, listener, cancel);
    }

    /**
     * 下载指定的一批模型（按角色下载用）。scope 为 null 表示全部。
     * 返回下载失败的模型名。cancel 置位后尽快退出。
     */
    static List<String> download(Context ctx, File dir, List<Item> scope,
                                 Listener listener, AtomicBoolean cancel) {
        List<Item> all;
        try {
            all = manifest(ctx);
        } catch (Exception e) {
            return Collections.singletonList("<manifest>");
        }
        if (scope == null) scope = all;

        List<Item> todo = new ArrayList<>();
        for (Item it : scope) {
            if (!looksValid(new File(dir, it.file), it.size)) todo.add(it);
        }

        final int total = scope.size();
        final AtomicInteger done = new AtomicInteger(total - todo.size());
        final AtomicLong bytes = new AtomicLong(0);
        final List<String> failed = Collections.synchronizedList(new ArrayList<>());

        if (todo.isEmpty()) {
            listener.progress(total, total, 0, "");
            return failed;
        }

        final Object lock = new Object();
        final int[] cursor = {0};
        long lastReport = 0;
        long startMs = System.currentTimeMillis();

        listener.progress(done.get(), total, 0, "");

        Runnable worker = () -> {
            while (!cancel.get()) {
                Item item;
                synchronized (lock) {
                    if (cursor[0] >= todo.size()) return;
                    item = todo.get(cursor[0]++);
                }
                long got = fetchOne(dir, item, bytes, cancel);
                if (got > 0) {
                    done.incrementAndGet();
                } else if (!cancel.get()) {
                    failed.add(item.file);
                }
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        for (int i = 0; i < WORKERS; i++) pool.execute(worker);
        // 必须先 shutdown：线程池的核心线程不会自己结束，不调用的话
        // isTerminated() 永远是 false，这个循环会一直转下去。
        pool.shutdown();

        while (!pool.isTerminated()) {
            try {
                pool.awaitTermination(150, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                cancel.set(true);
                Thread.currentThread().interrupt();
            }
            long now = System.currentTimeMillis();
            if (now - lastReport > 200) {
                lastReport = now;
                listener.progress(done.get(), total, bytes.get(), "");
            }
        }
        listener.progress(done.get(), total, bytes.get(), "");

        return failed;
    }

    private static long fetchOne(File dir, Item item, AtomicLong bytes, AtomicBoolean cancel) {
        String escaped;
        try {
            escaped = URLEncoder.encode(item.file, "UTF-8")
                    .replace("+", "%20").replace("%28", "(").replace("%29", ")");
        } catch (java.io.UnsupportedEncodingException e) {
            escaped = item.file.replace(" ", "%20");
        }
        File tmp = new File(dir, item.file + ".part");

        for (String base : urls(escaped)) {
            if (cancel.get()) return 0;
            HttpURLConnection c = null;
            long got = 0;                 // 放在 catch 够得着的地方，失败时要回滚计数
            try {
                c = (HttpURLConnection) new URL(base).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", "*/*");

                if (c.getResponseCode() != 200) continue;

                try (InputStream in = c.getInputStream();
                     OutputStream os = new BufferedOutputStream(new FileOutputStream(tmp), 131072)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancel.get()) throw new IOException("cancelled");
                        os.write(buf, 0, n);
                        got += n;
                        bytes.addAndGet(n);   // 边下边报，进度条才有速度感
                    }
                }

                if (!looksValid(tmp, item.size)) {
                    bytes.addAndGet(-got);    // 这个镜像给的东西不对，回滚计数再换下一个
                    tmp.delete();
                    continue;
                }
                File dst = new File(dir, item.file);
                if (!tmp.renameTo(dst)) {
                    // 某些机型 rename 到已存在文件会失败
                    dst.delete();
                    if (!tmp.renameTo(dst)) {
                        bytes.addAndGet(-got);
                        tmp.delete();
                        continue;
                    }
                }
                return Math.max(got, 1);
            } catch (Exception e) {
                bytes.addAndGet(-got);    // 断线/取消：已计的部分也退掉
                tmp.delete();
                if (cancel.get()) return 0;
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return 0;
    }

    private static List<String> urls(String escapedName) {
        List<String> list = new ArrayList<>(MIRRORS.length + 1);
        for (String m : MIRRORS) list.add(m + UPSTREAM + escapedName);
        list.add(UPSTREAM + escapedName);
        return list;
    }
}
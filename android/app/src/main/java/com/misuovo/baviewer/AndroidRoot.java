package com.misuovo.baviewer;

import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** LocalServer.Root 的 Android 实现：assets 读页面，MediaStore 存导出。 */
final class AndroidRoot implements LocalServer.Root {
    static final String EXPORT_SUBDIR = "BA-Motion-Swap";

    private final Context app;
    private final AssetManager assets;
    private final File modelsDir;

    /** 最近一次导出的位置，用户点「打开文件夹 / 打开文件」时用。 */
    private volatile Uri lastUri;
    private volatile String lastRelPath;
    private volatile String lastFileName;

    AndroidRoot(Context ctx, File modelsDir) {
        this.app = ctx.getApplicationContext();
        this.assets = this.app.getAssets();
        this.modelsDir = modelsDir;
    }

    Uri lastUri() { return lastUri; }

    String lastRelPath() { return lastRelPath; }

    String lastFileName() { return lastFileName; }

    @Override
    public byte[] asset(String path) throws IOException {
        InputStream is;
        try {
            is = assets.open("web/" + path);
        } catch (IOException e) {
            return null;
        }
        try (InputStream in = is) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(1024, in.available()));
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    @Override
    public File model(String name) {
        File f = new File(modelsDir, name);
        return f.isFile() ? f : null;
    }

    @Override
    public String save(String name, InputStream body, long length) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveViaMediaStore(name, body, length, false);
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), EXPORT_SUBDIR);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("mkdirs failed: " + dir);
        File f = uniqueFile(dir, name);
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(f))) {
            LocalServer.copy(body, os, length);
        }
        lastUri = null;
        lastFileName = f.getName();
        lastRelPath = f.getAbsolutePath();
        return f.getAbsolutePath();
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private String saveViaMediaStore(String name, InputStream body, long length, boolean retried)
            throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, LocalServer.mime(name));
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + EXPORT_SUBDIR);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) {
            if (retried) throw new IOException("MediaStore insert failed");
            return saveViaMediaStore(withTimestamp(name), body, length, true);
        }
        try (OutputStream os = app.getContentResolver().openOutputStream(uri)) {
            if (os == null) throw new IOException("no output stream");
            LocalServer.copy(body, os, length);
        } catch (IOException e) {
            try {
                app.getContentResolver().delete(uri, null, null);
            } catch (Exception ignored) {
            }
            if (retried) throw e;
            return saveViaMediaStore(withTimestamp(name), body, length, true);
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        app.getContentResolver().update(uri, done, null, null);
        lastUri = uri;
        lastFileName = name;
        lastRelPath = "Download/" + EXPORT_SUBDIR + "/" + name;
        return lastRelPath;
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        return f.exists() ? new File(dir, withTimestamp(name)) : f;
    }

    private static String withTimestamp(String name) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) + "_" + stamp + name.substring(dot)
                : name + "_" + stamp;
    }
}
package com.misuovo.baviewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String TAG = "BAViewer";
    private static final int REQ_DOWNLOAD = 1001;
    private static final int REQ_WRITE = 1002;

    private WebView web;
    private LocalServer server;
    private AndroidRoot exportRoot;
    private int port;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    /** 页面脚本是否已经跑起来（pageReady 回调过）。 */
    private volatile boolean pageReady;
    /** 启动时用户点了「选角色下载」，等页面准备好再打开面板。 */
    private volatile boolean pendingPicker;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#f4f6f9"));
        web = buildWebView();
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        File dir = ModelPack.dir(this);
        try {
            exportRoot = new AndroidRoot(this, dir);
            server = new LocalServer(exportRoot);
            port = server.start();
        } catch (Exception e) {
            Log.e(TAG, "server start failed", e);
            new AlertDialog.Builder(this)
                    .setTitle("启动失败")
                    .setMessage("本地服务起不来：" + e.getMessage())
                    .setPositiveButton("退出", (d, w) -> finish())
                    .setCancelable(false)
                    .show();
            return;
        }

        web.loadUrl("http://127.0.0.1:" + port + "/");

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
        }

        web.postDelayed(this::askForModels, 800);
    }

    // ------------------------------------------------------------- WebView

    private WebView buildWebView() {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        w.setBackgroundColor(Color.parseColor("#f4f6f9"));
        w.setOverScrollMode(View.OVER_SCROLL_NEVER);
        w.setVerticalScrollBarEnabled(false);
        w.setHorizontalScrollBarEnabled(false);
        w.setLongClickable(false);
        w.addJavascriptInterface(new Bridge(), "BAHost");
        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return !url.startsWith("http://127.0.0.1:");
            }
        });
        w.setWebChromeClient(new WebChromeClient());
        return w;
    }

    private final class Bridge {
        @JavascriptInterface
        public String platform() {
            return "android";
        }

        @JavascriptInterface
        public void toast(final String msg) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void downloadModels() {
            runOnUiThread(MainActivity.this::askForModels);
        }

        /** 还没下完的模型数量，页面用它决定要不要显示「下载模型」按钮。 */
        @JavascriptInterface
        public int missingModels() {
            try {
                return ModelPack.missing(MainActivity.this, ModelPack.dir(MainActivity.this)).size();
            } catch (Exception e) {
                return 0;
            }
        }

        /** 还没下完的模型文件名，JSON 数组。页面用它把列表里缺的条目置灰。 */
        @JavascriptInterface
        public String missingFiles() {
            try {
                List<ModelPack.Item> miss =
                        ModelPack.missing(MainActivity.this, ModelPack.dir(MainActivity.this));
                org.json.JSONArray arr = new org.json.JSONArray();
                for (ModelPack.Item it : miss) arr.put(it.file);
                return arr.toString();
            } catch (Exception e) {
                return "[]";
            }
        }

        /** 只下载指定的一批文件（按角色下载）。参数是 JSON 数组字符串。 */
        @JavascriptInterface
        public void downloadFiles(final String json) {
            runOnUiThread(() -> MainActivity.this.startDownload(json));
        }

        /** 页面准备好之后回调，用来接住「启动时点了选角色下载」那次请求。 */
        @JavascriptInterface
        public void pageReady() {
            runOnUiThread(() -> {
                pageReady = true;
                if (pendingPicker) {
                    pendingPicker = false;
                    openPicker();
                }
            });
        }

        /** 打开「选角色下载」面板。 */
        @JavascriptInterface
        public void openPicker() {
            runOnUiThread(MainActivity.this::requestPicker);
        }

        /** 导出成功后由网页调用。 */
        @JavascriptInterface
        public void showSaved(final String path) {
            runOnUiThread(() -> MainActivity.this.onExportSaved(path));
        }

        /** 当前「导出后」的设置：ask / folder / file / none。 */
        @JavascriptInterface
        public String exportAction() {
            return MainActivity.this.exportAction();
        }

        /** 打开「导出后做什么」的设置面板。 */
        @JavascriptInterface
        public void openExportSettings() {
            runOnUiThread(MainActivity.this::showExportSettings);
        }
    }

    // ------------------------------------------------------------- export

    private static final String PREFS = "ba-prefs";
    private static final String PREF_EXPORT_ACTION = "export_action";

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private String exportAction() {
        return prefs().getString(PREF_EXPORT_ACTION, "ask");
    }

    private void onExportSaved(String path) {
        String shown = (path != null && !path.isEmpty()) ? path : exportRoot.lastRelPath();
        if (shown == null || shown.isEmpty()) shown = "Download/" + AndroidRoot.EXPORT_SUBDIR;

        String act = exportAction();
        if ("none".equals(act)) {
            Toast.makeText(this, "已保存到 " + shown, Toast.LENGTH_LONG).show();
            return;
        }
        if ("folder".equals(act)) {
            Toast.makeText(this, "已保存到 " + shown, Toast.LENGTH_SHORT).show();
            openExportFolder();
            return;
        }
        if ("file".equals(act)) {
            Toast.makeText(this, "已保存到 " + shown, Toast.LENGTH_SHORT).show();
            openLastExport();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("导出完成")
                .setMessage("已保存到：\n" + shown)
                .setPositiveButton("打开文件夹", (d, w) -> openExportFolder())
                .setNeutralButton("打开文件", (d, w) -> openLastExport())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showExportSettings() {
        final String[] labels = {"每次询问", "自动打开文件夹", "自动打开文件", "不跳转（只提示）"};
        final String[] values = {"ask", "folder", "file", "none"};
        int checked = 0;
        String cur = exportAction();
        for (int i = 0; i < values.length; i++) if (values[i].equals(cur)) checked = i;

        new AlertDialog.Builder(this)
                .setTitle("导出后")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    prefs().edit().putString(PREF_EXPORT_ACTION, values[which]).apply();
                    d.dismiss();
                    Toast.makeText(this, "已设为：" + labels[which], Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 打开「下载/BA-Motion-Swap」目录，交给用户自己选 App（系统文件管理、MT 管理器……）。
     *
     * 目录用的是 ExternalStorageProvider 的 content URI。不同文件管理器认的 MIME 不一样，
     * 所以这里把几种常见 MIME 都试一遍，再把每个能响应的 activity 拆成明确 Intent
     * 一起放进选择器 —— 这样列表里显示的是真实应用名，而不是「打开方式」。
     */
    private void openExportFolder() {
        String doc = "primary:" + android.os.Environment.DIRECTORY_DOWNLOADS
                + "/" + AndroidRoot.EXPORT_SUBDIR;
        android.net.Uri dir = android.net.Uri.parse(
                "content://com.android.externalstorage.documents/document/" + android.net.Uri.encode(doc));

        int grant = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        String[] mimes = { "vnd.android.document/directory", "resource/folder", "inode/directory" };

        java.util.List<Intent> list = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();

        for (String m : mimes) {
            Intent probe = new Intent(Intent.ACTION_VIEW).setDataAndType(dir, m).addFlags(grant);
            try {
                for (android.content.pm.ResolveInfo ri :
                        getPackageManager().queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)) {
                    if (ri.activityInfo == null) continue;
                    String key = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
                    if (!seen.add(key)) continue;
                    Intent c = new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(dir, m)
                            .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                            .addFlags(grant);
                    list.add(c);
                }
            } catch (Exception e) {
                Log.w(TAG, "queryIntentActivities " + m, e);
            }
        }

        // 系统「下载」总列表兜底（不定位到子目录，但一定能开）
        Intent downloads = new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS);
        if (resolvable(downloads)) list.add(downloads);

        if (list.isEmpty()) {
            Toast.makeText(this, "没有能打开文件目录的应用\n文件在：Download/" + AndroidRoot.EXPORT_SUBDIR,
                    Toast.LENGTH_LONG).show();
            return;
        }

        // 只有一个就直接开；多个交给系统选择器
        if (list.size() == 1) {
            if (!tryStart(list.get(0))) {
                Toast.makeText(this, "打开失败，文件在：Download/" + AndroidRoot.EXPORT_SUBDIR,
                        Toast.LENGTH_LONG).show();
            }
            return;
        }

        Intent chooser = Intent.createChooser(list.remove(0), "用哪个应用打开文件夹")
                .putExtra(Intent.EXTRA_INITIAL_INTENTS, list.toArray(new Intent[0]));
        if (!tryStart(chooser)) {
            Toast.makeText(this, "打开失败，文件在：Download/" + AndroidRoot.EXPORT_SUBDIR,
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 用别的应用打开刚导出的文件，同样让用户自己挑。 */
    private void openLastExport() {
        android.net.Uri u = exportRoot.lastUri();
        if (u != null) {
            String mime = LocalServer.mime(exportRoot.lastFileName());
            Intent probe = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(u, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            java.util.List<Intent> list = new java.util.ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            try {
                for (android.content.pm.ResolveInfo ri :
                        getPackageManager().queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)) {
                    if (ri.activityInfo == null) continue;
                    String key = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
                    if (!seen.add(key)) continue;
                    list.add(new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(u, mime)
                            .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                }
            } catch (Exception e) {
                Log.w(TAG, "queryIntentActivities file", e);
            }

            if (list.size() == 1) {
                if (tryStart(list.get(0))) return;
            } else if (list.size() > 1) {
                Intent chooser = Intent.createChooser(list.remove(0), "用哪个应用打开")
                        .putExtra(Intent.EXTRA_INITIAL_INTENTS, list.toArray(new Intent[0]));
                if (tryStart(chooser)) return;
            }
        }
        // Android 10 以下没有 content URI，或者没有能打开的应用，退回打开目录
        openExportFolder();
    }

    private boolean resolvable(Intent i) {
        try {
            return !getPackageManager().queryIntentActivities(i, 0).isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean tryStart(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "cannot start " + i, e);
            return false;
        }
    }

    // ------------------------------------------------------------- models

    private void askForModels() {
        bg.execute(() -> {
            File dir = ModelPack.dir(this);
            List<ModelPack.Item> missing;
            try {
                missing = ModelPack.missing(this, dir);
            } catch (Exception e) {
                Log.w(TAG, "manifest failed", e);
                return;
            }
            if (missing.isEmpty()) return;

            long bytes = 0;
            for (ModelPack.Item it : missing) bytes += Math.max(it.size, 0);
            final long mb = Math.max(1, bytes / 1048576);
            final int count = missing.size();

            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle("下载模型")
                    .setMessage("还差 " + count + " 个模型，约 " + mb + " MB。\n\n"
                            + "可以全部下载，也可以只挑你要看的角色。\n"
                            + "下载完就能完全离线使用，之后不再需要网络。")
                    .setPositiveButton("全部下载", (d, w2) -> startFullDownload())
                    .setNeutralButton("选角色下载", (d, w2) -> requestPicker())
                    .setNegativeButton("稍后", null)
                    .show());
        });
    }

    private void startFullDownload() {
        startActivityForResult(new Intent(this, DownloadActivity.class), REQ_DOWNLOAD);
    }

    /** 页面把选中的文件名用 JSON 数组传过来，只下这些。 */
    private void startDownload(String json) {
        String[] files;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            if (arr.length() == 0) return;
            files = new String[arr.length()];
            for (int i = 0; i < arr.length(); i++) files[i] = arr.getString(i);
        } catch (Exception e) {
            Log.w(TAG, "downloadFiles: bad json", e);
            return;
        }
        Intent i = new Intent(this, DownloadActivity.class);
        i.putExtra(DownloadActivity.EXTRA_FILES, files);
        startActivityForResult(i, REQ_DOWNLOAD);
    }

    /** 打开网页里的「选角色下载」面板；页面还没准备好就先记下来。 */
    private void requestPicker() {
        if (!pageReady) {
            pendingPicker = true;
            return;
        }
        openPicker();
    }

    private void openPicker() {
        web.evaluateJavascript(
                "(function(){try{return !!(window.__baOpenPicker && window.__baOpenPicker());}"
                        + "catch(e){return false}})()", null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DOWNLOAD) {
            // 不管下完还是取消，都让页面重新取一次「还差哪些」，把置灰的条目刷新掉
            web.evaluateJavascript(
                    "window.dispatchEvent(new Event('ba-models-ready'))", null);
        }
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    public void onBackPressed() {
        // 手机上没有返回手势可言时，把它当"退出"；桌面式 WebView 里没有历史可退
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (server != null) server.stop();
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
        }
        bg.shutdownNow();
        super.onDestroy();
    }
}

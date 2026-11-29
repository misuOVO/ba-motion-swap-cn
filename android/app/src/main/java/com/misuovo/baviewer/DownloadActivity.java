package com.misuovo.baviewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** 原生下载进度页：进度条 + 速度 + 取消。 */
public class DownloadActivity extends Activity implements ModelPack.Listener {
    /** 只下载这些文件（按角色下载）。不传就是下载全部。 */
    static final String EXTRA_FILES = "ba.download.files";

    private ProgressBar bar;
    private TextView title, sub, speed;
    private Button cancelBtn;

    private final AtomicBoolean cancel = new AtomicBoolean(false);
    private volatile boolean finished = false;
    private boolean partial = false;

    private long startedAt = 0;
    private long lastBytes = 0;
    private long lastTime = 0;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String[] only = getIntent().getStringArrayExtra(EXTRA_FILES);
        partial = only != null && only.length > 0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#f4f6f9"));
        int pad = dp(24);
        root.setPadding(pad, dp(48), pad, pad);

        title = new TextView(this);
        title.setText(partial ? "正在下载所选角色" : "正在下载模型");
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#1c2430"));
        root.addView(title);

        sub = new TextView(this);
        sub.setText("准备中…");
        sub.setTextSize(13f);
        sub.setTextColor(Color.parseColor("#667085"));
        sub.setPadding(0, dp(10), 0, dp(18));
        root.addView(sub);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));

        speed = new TextView(this);
        speed.setText("");
        speed.setTextSize(12f);
        speed.setTextColor(Color.parseColor("#667085"));
        speed.setPadding(0, dp(10), 0, 0);
        root.addView(speed);

        root.addView(new android.view.View(this), new LinearLayout.LayoutParams(
                0, 0, 1f));

        cancelBtn = new Button(this);
        cancelBtn.setText("取消");
        cancelBtn.setOnClickListener(v -> confirmCancel());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.END;
        root.addView(cancelBtn, lp);

        setContentView(root);
        startedAt = System.currentTimeMillis();
        start();
    }

    private void start() {
        new Thread(() -> {
            File dir = ModelPack.dir(this);
            List<ModelPack.Item> scope = null;
            if (partial) {
                String[] only = getIntent().getStringArrayExtra(EXTRA_FILES);
                try {
                    scope = ModelPack.pick(this, java.util.Arrays.asList(only));
                } catch (Exception e) {
                    scope = null;   // 清单读不出来就退回全量，不至于什么都不下
                }
            }
            List<String> failed = ModelPack.download(this, dir, scope, this, cancel);
            finished = true;

            final boolean cancelled = cancel.get();
            final int bad = failed.size();
            final boolean wasPartial = partial;
            runOnUiThread(() -> {
                if (cancelled) {
                    setResult(RESULT_CANCELED);
                    Toast.makeText(this, "已取消，下次启动会接着下（已完成的不会重下）",
                            Toast.LENGTH_LONG).show();
                } else if (bad > 0) {
                    setResult(RESULT_CANCELED);
                    Toast.makeText(this, bad + " 个模型下载失败，可以重开 App 再试",
                            Toast.LENGTH_LONG).show();
                } else {
                    setResult(RESULT_OK);
                    Toast.makeText(this,
                            wasPartial ? "所选角色下载完成，现在可以断网查看" : "全部模型下载完成，现在可以断网使用",
                            Toast.LENGTH_LONG).show();
                }
                finish();
            });
        }, "ba-download").start();
    }

    private void confirmCancel() {
        if (finished) return;
        new AlertDialog.Builder(this)
                .setTitle("停止下载？")
                .setMessage("已下载的模型会保留，下次继续。")
                .setPositiveButton("停止", (d, w) -> {
                    cancel.set(true);
                    cancelBtn.setEnabled(false);
                    title.setText("正在停止…");
                })
                .setNegativeButton("继续下载", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        confirmCancel();
    }

    // ------------------------------------------------------- ModelPack.Listener

    @Override
    public void progress(int done, int total, long bytes, String current) {
        long now = System.currentTimeMillis();
        if (lastTime == 0) {
            lastTime = now;
            lastBytes = bytes;
        }
        double speedVal = 0;
        if (now - lastTime >= 500) {
            speedVal = (bytes - lastBytes) * 1000.0 / (now - lastTime);
            lastBytes = bytes;
            lastTime = now;
        }

        final int pct = total > 0 ? (int) Math.round(done * 1000.0 / total) : 0;
        final String subText = done + " / " + total + " · " + mb(bytes);
        final String speedText = speedVal > 0
                ? String.format(Locale.US, "%.1f MB/s · 已用 %s",
                        speedVal / 1048576.0, elapsed())
                : (done > 0 && done < total ? "连接中…" : "");

        runOnUiThread(() -> {
            bar.setProgress(pct);
            sub.setText(subText);
            speed.setText(speedText);
        });
    }

    private String elapsed() {
        long sec = (System.currentTimeMillis() - startedAt) / 1000;
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }

    private static String mb(long bytes) {
        if (bytes >= 1073741824L) return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

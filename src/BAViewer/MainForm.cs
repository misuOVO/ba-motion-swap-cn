using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.Json;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace BAViewer;

sealed class MainForm : Form
{
    readonly WebServer _server;
    readonly string _modelsDir;
    readonly WebView2 _web = new();

    readonly string _settingsPath =
        Path.Combine(AppContext.BaseDirectory, "settings.ini");
    string _exportDir = "";

    /// <summary>页面脚本跑起来了（收到了 ba:page-ready）。</summary>
    bool _pageReady;
    /// <summary>启动时点了「选角色下载」，等页面准备好再打开面板。</summary>
    bool _pendingPicker;

    public MainForm(WebServer server, string modelsDir)
    {
        _server = server;
        _modelsDir = modelsDir;

        Text = "蔚蓝档案 动作互换";
        Width = 1340;
        Height = 900;
        StartPosition = FormStartPosition.CenterScreen;
        MinimumSize = new Size(900, 640);
        BackColor = Color.FromArgb(233, 240, 249);

        try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }

        LoadSettings();

        _web.Dock = DockStyle.Fill;
        Controls.Add(_web);

        Load += async (_, __) => await InitAsync();
        FormClosed += (_, __) => _server.Dispose();
    }

    // ---------------------------------------------------------------- settings

    void LoadSettings()
    {
        try
        {
            if (!File.Exists(_settingsPath)) return;
            foreach (var line in File.ReadAllLines(_settingsPath, Encoding.UTF8))
            {
                var i = line.IndexOf('=');
                if (i <= 0) continue;
                var k = line.Substring(0, i).Trim();
                var v = line.Substring(i + 1).Trim();
                if (k.Equals("export_dir", StringComparison.OrdinalIgnoreCase))
                    _exportDir = v;
            }
        }
        catch { }
    }

    void SaveSettings()
    {
        try
        {
            File.WriteAllText(
                _settingsPath,
                "# 蔚蓝档案 动作互换 —— 设置 / settings\n" +
                "# export_dir：导出文件的保存目录（留空 = 系统默认的下载文件夹）\n" +
                "export_dir=" + _exportDir + "\n",
                new UTF8Encoding(false));
        }
        catch { }
    }

    // ---------------------------------------------------------------- webview

    async Task InitAsync()
    {
        var url = $"http://127.0.0.1:{_server.Port}/";

        var argv = Environment.GetCommandLineArgs();

        // Optional start-up language: 蔚蓝档案动作互换.exe --lang=cn2  (cn1 | cn2 | en)
        foreach (var a in argv)
        {
            if (!a.StartsWith("--lang=", StringComparison.OrdinalIgnoreCase)) continue;
            var code = a.Substring(7).Trim().ToLowerInvariant();
            if (code is "cn1" or "cn2" or "en") url += "?lang=" + code;
            break;
        }

        // Optional export folder: --export-dir="D:\某个目录"
        foreach (var a in argv)
        {
            if (!a.StartsWith("--export-dir=", StringComparison.OrdinalIgnoreCase)) continue;
            _exportDir = a.Substring(13).Trim().Trim('"');
            SaveSettings();
            break;
        }

        try
        {
            var dataDir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "BAViewer", "WebView2");
            Directory.CreateDirectory(dataDir);

            var env = await CoreWebView2Environment.CreateAsync(null, dataDir);
            await _web.EnsureCoreWebView2Async(env);

            var s = _web.CoreWebView2.Settings;
            s.IsStatusBarEnabled = false;
            s.AreDefaultContextMenusEnabled = true;
            s.IsZoomControlEnabled = true;
            s.AreDevToolsEnabled = false;

            _web.CoreWebView2.DownloadStarting += OnDownloadStarting;
            _web.CoreWebView2.WebMessageReceived += OnWebMessage;
            _web.CoreWebView2.NewWindowRequested += OnNewWindow;

            // 桥接层必须在页面脚本之前注入：网页用它判断「宿主模式」，
            // 也用它的 missingFiles / downloadFiles 来做按角色下载。
            await _web.CoreWebView2.AddScriptToExecuteOnDocumentCreatedAsync(
                BridgeScript());

            _web.CoreWebView2.Navigate(url);

            var missing = ModelPack.Missing(_modelsDir);
            var forceDownload = Environment.GetCommandLineArgs()
                .Any(a => a.Equals("--download-models", StringComparison.OrdinalIgnoreCase));

            if (forceDownload || missing.Count > 0)
            {
                if (forceDownload) await DownloadModelsAsync(null);
                else AskDownloadChoice(missing);
            }
        }
        catch (Exception ex)
        {
            var r = MessageBox.Show(
                "内置浏览器（WebView2）启动失败。\n\n" + ex.Message +
                "\n\n是否改用系统浏览器打开？",
                "蔚蓝档案 动作互换", MessageBoxButtons.YesNo, MessageBoxIcon.Warning);

            if (r == DialogResult.Yes)
            {
                try { Process.Start(new ProcessStartInfo(url) { UseShellExecute = true }); }
                catch { }
            }
        }
    }

    Task DownloadModelsAsync(ModelPack.Item[] scope)
    {
        try
        {
            using var f = new DownloadForm(_modelsDir, scope);
            f.ShowDialog(this);

            // 下完、取消、失败都重新算一次「还差哪些」，让列表的置灰状态跟上
            PushMissing();

            if (!f.Succeeded && !string.IsNullOrEmpty(f.Message))
                MessageBox.Show(f.Message, "蔚蓝档案 动作互换",
                    MessageBoxButtons.OK, MessageBoxIcon.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show("下载失败：" + ex.Message, "蔚蓝档案 动作互换",
                MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
        return Task.CompletedTask;
    }

    /// <summary>启动时的三选一：全部下载 / 选角色下载 / 稍后。</summary>
    void AskDownloadChoice(List<ModelPack.Item> missing)
    {
        var total = ModelPack.Manifest().Length;
        long bytes = 0;
        foreach (var it in missing) bytes += Math.Max(it.Size, 0);
        var mb = Math.Max(1, bytes / 1048576);

        var all = new TaskDialogButton("全部下载");
        var pick = new TaskDialogButton("选角色下载");
        var later = new TaskDialogButton("稍后");

        var page = new TaskDialogPage
        {
            Caption = "蔚蓝档案 动作互换",
            Heading = missing.Count >= total
                ? "还没有模型文件"
                : "还缺 " + missing.Count + " 个模型文件",
            Text = "共需 " + missing.Count + " 个模型，约 " + mb + " MB。\n\n" +
                   "可以全部下载，也可以只挑你要看的角色 —— 一个角色通常只有几 MB。\n" +
                   "下载完就能完全离线使用，之后不再需要网络。",
            Icon = TaskDialogIcon.Information,
            Buttons = { all, pick, later },
            DefaultButton = all,
            AllowCancel = true,
        };

        var r = TaskDialog.ShowDialog(this, page);
        if (r == all) _ = DownloadModelsAsync(null);
        else if (r == pick) OpenPicker();
    }

    // ---------------------------------------------------------- model bridge

    /// <summary>注入到页面里的 BAHost 桥接层。只负责模型下载，不接管导出。</summary>
    static string BridgeScript() => """
        (function () {
          window.__baMissing = window.__baMissing || [];
          var post = function (m) { try { window.chrome.webview.postMessage(m); } catch (e) {} };
          window.BAHost = {
            missingModels: function () { return (window.__baMissing || []).length; },
            missingFiles: function () { return JSON.stringify(window.__baMissing || []); },
            downloadModels: function () { post("ba:download-all"); },
            downloadFiles: function (json) { post("ba:download-files:" + json); },
            pageReady: function () { post("ba:page-ready"); },
            toast: function (msg) {
              try {
                var d = document.createElement("div");
                d.textContent = String(msg);
                d.style.cssText =
                  "position:fixed;left:50%;bottom:36px;transform:translateX(-50%);" +
                  "background:rgba(16,24,40,.92);color:#fff;padding:9px 16px;border-radius:10px;" +
                  "font:13px/1.4 system-ui,'Microsoft YaHei UI',sans-serif;z-index:9999;" +
                  "box-shadow:0 8px 24px rgba(0,0,0,.28);pointer-events:none;max-width:80vw";
                (document.body || document.documentElement).appendChild(d);
                setTimeout(function () { d.remove(); }, 2400);
              } catch (e) {}
            }
          };
        })();
        """;

    /// <summary>把最新的「还差哪些模型」推给页面，并让它刷新列表的置灰状态。</summary>
    void PushMissing()
    {
        if (!_pageReady) return;
        try
        {
            var json = JsonSerializer.Serialize(
                ModelPack.Missing(_modelsDir).Select(m => m.File).ToArray());
            _ = _web.CoreWebView2.ExecuteScriptAsync(
                "window.__baMissing=" + json + ";" +
                "window.dispatchEvent(new Event('ba-models-ready'));");
        }
        catch { }
    }

    /// <summary>打开网页里的「选角色下载」面板；页面还没准备好就先记下来。</summary>
    void OpenPicker()
    {
        if (!_pageReady) { _pendingPicker = true; return; }
        try
        {
            _ = _web.CoreWebView2.ExecuteScriptAsync(
                "(function(){try{window.__baOpenPicker&&window.__baOpenPicker();}catch(e){}})()");
        }
        catch { }
    }

    void HandleBridgeMessage(string msg)
    {
        if (msg == "ba:page-ready")
        {
            _pageReady = true;
            PushMissing();
            if (_pendingPicker) { _pendingPicker = false; OpenPicker(); }
            return;
        }

        if (msg == "ba:download-all") { _ = DownloadModelsAsync(null); return; }

        const string prefix = "ba:download-files:";
        if (!msg.StartsWith(prefix, StringComparison.Ordinal)) return;

        try
        {
            var files = JsonSerializer.Deserialize<string[]>(msg.Substring(prefix.Length));
            var scope = ModelPack.Pick(files);
            if (scope.Length == 0) return;
            _ = DownloadModelsAsync(scope);
        }
        catch { }
    }

    // ---------------------------------------------------- export folder plumbing

    void OnDownloadStarting(object sender, CoreWebView2DownloadStartingEventArgs e)
    {
        if (string.IsNullOrWhiteSpace(_exportDir)) return;

        try
        {
            Directory.CreateDirectory(_exportDir);

            var name = Path.GetFileName(e.ResultFilePath);
            if (string.IsNullOrWhiteSpace(name)) name = "export.bin";

            e.ResultFilePath = UniquePath(Path.Combine(_exportDir, name));
            e.Handled = true;   // 用我们自己的路径，不弹“另存为”
        }
        catch { }
    }

    static string UniquePath(string path)
    {
        if (!File.Exists(path)) return path;
        var dir = Path.GetDirectoryName(path) ?? "";
        var stem = Path.GetFileNameWithoutExtension(path);
        var ext = Path.GetExtension(path);
        for (var i = 2; i < 10000; i++)
        {
            var p = Path.Combine(dir, $"{stem} ({i}){ext}");
            if (!File.Exists(p)) return p;
        }
        return path;
    }

    void OnWebMessage(object sender, CoreWebView2WebMessageReceivedEventArgs e)
    {
        string msg;
        try { msg = e.TryGetWebMessageAsString(); }
        catch { return; }
        if (string.IsNullOrEmpty(msg)) return;

        if (msg.StartsWith("ba:", StringComparison.Ordinal))
        {
            HandleBridgeMessage(msg);
            return;
        }

        switch (msg)
        {
            case "get-export-dir":
                PostExportDir();
                break;

            case "pick-export-dir":
                PickExportDir();
                break;

            case "reset-export-dir":
                _exportDir = "";
                SaveSettings();
                PostExportDir();
                break;

            case "open-export-dir":
            {
                var dir = string.IsNullOrWhiteSpace(_exportDir)
                    ? Path.Combine(
                        Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                        "Downloads")
                    : _exportDir;
                try
                {
                    Directory.CreateDirectory(dir);
                    Process.Start(new ProcessStartInfo("explorer.exe", $"\"{dir}\"")
                    { UseShellExecute = true });
                }
                catch { }
                break;
            }
        }
    }

    void PickExportDir()
    {
        using var dlg = new FolderBrowserDialog
        {
            Description = "选择导出文件的保存位置",
            UseDescriptionForTitle = true,
            ShowNewFolderButton = true,
        };
        if (!string.IsNullOrWhiteSpace(_exportDir) && Directory.Exists(_exportDir))
            dlg.SelectedPath = _exportDir;

        if (dlg.ShowDialog(this) == DialogResult.OK)
        {
            _exportDir = dlg.SelectedPath;
            SaveSettings();
        }
        PostExportDir();
    }

    void OnNewWindow(object sender, CoreWebView2NewWindowRequestedEventArgs e)
    {
        if (e.Uri.IndexOf("__pick-dir", StringComparison.Ordinal) < 0) return;
        e.Handled = true;
        BeginInvoke(new Action(PickExportDir));
    }

    void PostExportDir()
    {
        var json = "{\"type\":\"export-dir\",\"dir\":" +
                   JsonSerializer.Serialize(_exportDir ?? "") + "}";
        try { _web.CoreWebView2.PostWebMessageAsJson(json); } catch { }
    }
}

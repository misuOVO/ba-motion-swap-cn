using System;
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

            _web.CoreWebView2.Navigate(url);

            var missing = ModelPack.Missing(_modelsDir);
            var forceDownload = Environment.GetCommandLineArgs()
                .Any(a => a.Equals("--download-models", StringComparison.OrdinalIgnoreCase));

            if (forceDownload || missing.Count > 0)
            {
                var total = ModelPack.Manifest().Length;
                var text = missing.Count >= total
                    ? "还没有模型文件。\n\n现在自动下载全部 " + total +
                      " 个模型吗？\n大约 1.6 GB，需要联网。可以随时取消，下次打开会接着下。"
                    : "还缺 " + missing.Count + " 个模型文件。\n\n现在补齐吗？";

                var go = forceDownload || MessageBox.Show(
                    text, "蔚蓝档案 动作互换",
                    MessageBoxButtons.YesNo, MessageBoxIcon.Question,
                    MessageBoxDefaultButton.Button1) == DialogResult.Yes;

                if (go) await DownloadModelsAsync();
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

    async Task DownloadModelsAsync()
    {
        using var f = new DownloadForm(_modelsDir);
        f.ShowDialog(this);

        if (f.Succeeded)
        {
            try { _web.CoreWebView2.Reload(); } catch { }
        }
        else if (!string.IsNullOrEmpty(f.Message))
        {
            MessageBox.Show(f.Message, "蔚蓝档案 动作互换",
                MessageBoxButtons.OK, MessageBoxIcon.Information);
        }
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

using System;
using System.Diagnostics;
using System.Drawing;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace BAViewer;

/// <summary>Small native progress window for the model download.</summary>
sealed class DownloadForm : Form
{
    readonly string _dir;
    readonly ModelPack.Item[] _scope;   // null = 全部
    readonly CancellationTokenSource _cts = new();

    readonly Label _head = new();
    readonly Label _sub = new();
    readonly ProgressBar _bar = new();
    readonly Button _cancel = new();

    readonly Stopwatch _clock = Stopwatch.StartNew();
    long _lastBytes;
    TimeSpan _lastAt;
    double _mbps;

    public bool Succeeded { get; private set; }
    public string Message { get; private set; } = "";

    public DownloadForm(string modelsDir, ModelPack.Item[] scope = null)
    {
        _dir = modelsDir;
        _scope = scope != null && scope.Length > 0 ? scope : null;

        SuspendLayout();
        Text = _scope == null ? "下载模型" : "下载所选角色";
        StartPosition = FormStartPosition.CenterParent;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        ClientSize = new Size(520, 190);
        Font = new Font("Microsoft YaHei UI", 9F);
        BackColor = Color.FromArgb(247, 250, 254);

        _head.SetBounds(20, 18, 480, 22);
        _head.Text = "正在检查已下载的模型…";

        _bar.SetBounds(20, 48, 480, 20);
        _bar.Style = ProgressBarStyle.Continuous;
        _bar.Minimum = 0;
        _bar.Maximum = 100;

        _sub.SetBounds(20, 76, 480, 40);
        _sub.ForeColor = Color.FromArgb(90, 100, 120);
        _sub.Text = "";

        _cancel.SetBounds(414, 136, 86, 30);
        _cancel.Text = "取消";
        _cancel.Click += (_, __) => { _cancel.Enabled = false; _cts.Cancel(); };

        Controls.AddRange(new Control[] { _head, _bar, _sub, _cancel });
        ResumeLayout(false);

        Shown += async (_, __) => await RunAsync();
        FormClosing += (_, e) =>
        {
            if (!_cts.IsCancellationRequested && !Succeeded) _cts.Cancel();
        };
    }

    async Task RunAsync()
    {
        var progress = new Progress<ModelPack.Progress>(p =>
        {
            if (_bar.Maximum != p.Total) _bar.Maximum = Math.Max(1, p.Total);
            if (_bar.Value != p.Done) _bar.Value = Math.Min(p.Done, _bar.Maximum);

            _head.Text = _scope == null
                ? $"正在下载模型  {p.Done} / {p.Total}"
                : $"正在下载所选角色  {p.Done} / {p.Total}";

            var now = _clock.Elapsed;
            if (p.Bytes > _lastBytes && now > _lastAt)
            {
                var dt = (now - _lastAt).TotalSeconds;
                if (dt > 0.4)
                {
                    _mbps = (p.Bytes - _lastBytes) / 1048576.0 / dt;
                    _lastBytes = p.Bytes;
                    _lastAt = now;
                }
            }

            _sub.Text = $"{p.Current}\n{p.Bytes / 1048576.0:F0} MB · {_mbps:F1} MB/s";
        });

        try
        {
            var failed = await ModelPack.DownloadAsync(_dir, _scope, progress, _cts.Token);

            if (_cts.IsCancellationRequested)
            {
                Message = "已取消。下次打开会继续，已下好的不会重下。";
                DialogResult = DialogResult.Cancel;
            }
            else if (failed.Count > 0)
            {
                Message = $"有 {failed.Count} 个文件没下成功（网络问题居多）：\n" +
                          string.Join("\n", failed.Take(6)) +
                          (failed.Count > 6 ? "\n…" : "") +
                          "\n\n再打开一次程序会自动补齐。";
                DialogResult = DialogResult.Abort;
            }
            else
            {
                Succeeded = true;
                Message = _scope == null ? "模型已就绪。" : "所选角色已就绪。";
                DialogResult = DialogResult.OK;
            }
        }
        catch (OperationCanceledException)
        {
            Message = "已取消。下次打开会继续。";
            DialogResult = DialogResult.Cancel;
        }
        catch (Exception ex)
        {
            Message = "下载失败：" + ex.Message;
            DialogResult = DialogResult.Abort;
        }

        if (DialogResult != DialogResult.None) Close();
    }
}

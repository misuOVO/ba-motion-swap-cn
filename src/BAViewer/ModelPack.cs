using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Reflection;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace BAViewer;

/// <summary>
/// Downloads every .glb listed in the embedded web/models.json into models\.
/// Same source and mirrors as download-models.py, so the exe can bootstrap
/// itself without Python.
/// </summary>
static class ModelPack
{
    const string Upstream =
        "https://raw.githubusercontent.com/lihaohong6/BlueArchiveModels/" +
        "06bb8e91b0b93ce9f8bf26c80ee94046fd1cb734/";

    static readonly string[] Mirrors =
    {
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
    };

    public sealed class Progress
    {
        public int Total;
        public int Done;
        public long Bytes;
        public string Current = "";
    }

    public static (string file, long size)[] Manifest()
    {
        using var s = Assembly.GetExecutingAssembly()
            .GetManifestResourceStream("web/models.json");
        if (s == null) return Array.Empty<(string, long)>();

        using var doc = JsonDocument.Parse(s);
        var list = new List<(string, long)>();
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        foreach (var m in doc.RootElement.GetProperty("models").EnumerateArray())
        {
            if (!m.TryGetProperty("file", out var f)) continue;
            var name = f.GetString();
            if (string.IsNullOrWhiteSpace(name) || !seen.Add(name)) continue;
            long size = 0;
            if (m.TryGetProperty("size", out var sz) && sz.TryGetInt64(out var v)) size = v;
            list.Add((name, size));
        }
        return list.ToArray();
    }

    public static bool LooksValid(string path, long expectedSize)
    {
        try
        {
            var fi = new FileInfo(path);
            if (!fi.Exists || fi.Length < 1024) return false;
            if (expectedSize > 0 && Math.Abs(fi.Length - expectedSize) > 1024) return false;

            using var fs = fi.OpenRead();
            Span<byte> head = stackalloc byte[4];
            return fs.Read(head) == 4 &&
                   head[0] == (byte)'g' && head[1] == (byte)'l' &&
                   head[2] == (byte)'T' && head[3] == (byte)'F';
        }
        catch { return false; }
    }

    /// <summary>Models that are still missing or broken.</summary>
    public static List<(string file, long size)> Missing(string dir)
    {
        var todo = new List<(string, long)>();
        foreach (var item in Manifest())
        {
            if (!LooksValid(Path.Combine(dir, item.file), item.size)) todo.Add(item);
        }
        return todo;
    }

    public static async Task<List<string>> DownloadMissingAsync(
        string dir, IProgress<Progress> report, CancellationToken ct)
    {
        Directory.CreateDirectory(dir);

        var all = Manifest();
        var todo = Missing(dir);
        var failed = new List<string>();

        var prog = new Progress { Total = all.Length, Done = all.Length - todo.Count };
        report.Report(prog);

        if (todo.Count == 0) return failed;

        using var http = new HttpClient { Timeout = Timeout.InfiniteTimeSpan };
        http.DefaultRequestHeaders.UserAgent.ParseAdd(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36");

        var queue = new ConcurrentQueue<(string file, long size)>(todo);
        var lastErr = new ConcurrentDictionary<string, string>();
        const int workers = 4;

        async Task Worker()
        {
            while (!ct.IsCancellationRequested && queue.TryDequeue(out var item))
            {
                prog.Current = item.file;
                report.Report(prog);

                var got = await FetchOne(http, dir, item.file, item.size, ct);
                if (got > 0)
                {
                    Interlocked.Add(ref prog.Bytes, got);
                }
                else if (!ct.IsCancellationRequested)
                {
                    lock (failed) failed.Add(item.file);
                }
                Interlocked.Increment(ref prog.Done);
                report.Report(prog);
            }
        }

        await Task.WhenAll(Enumerable.Range(0, workers).Select(_ => Worker()));

        return failed;
    }

    static async Task<long> FetchOne(
        HttpClient http, string dir, string name, long expected, CancellationToken ct)
    {
        var dest = Path.Combine(dir, name);
        var escaped = Uri.EscapeDataString(name).Replace("%28", "(").Replace("%29", ")");

        foreach (var baseUrl in Urls(escaped))
        {
            var tmp = dest + ".part";
            try
            {
                using var resp = await http.GetAsync(baseUrl,
                    HttpCompletionOption.ResponseHeadersRead, ct);
                if (!resp.IsSuccessStatusCode) continue;

                await using (var fs = new FileStream(tmp, FileMode.Create, FileAccess.Write,
                                                     FileShare.None, 131072, useAsync: true))
                {
                    await resp.Content.CopyToAsync(fs, ct);
                }

                if (!LooksValid(tmp, expected)) { TryDelete(tmp); continue; }
                File.Move(tmp, dest, true);
                return new FileInfo(dest).Length;
            }
            catch (OperationCanceledException) { TryDelete(tmp); throw; }
            catch { TryDelete(tmp); }
        }
        return 0;
    }

    static IEnumerable<string> Urls(string escapedName)
    {
        foreach (var m in Mirrors) yield return m + Upstream + escapedName;
        yield return Upstream + escapedName;   // 直连兜底
    }

    static void TryDelete(string path)
    {
        try { if (File.Exists(path)) File.Delete(path); } catch { }
    }
}

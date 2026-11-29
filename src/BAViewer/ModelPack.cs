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

    /// <summary>清单里的一条模型。Base 是它所属的角色（同一角色的多个变体共用）。</summary>
    public readonly record struct Item(string File, long Size, string Base);

    public static Item[] Manifest()
    {
        using var s = Assembly.GetExecutingAssembly()
            .GetManifestResourceStream("web/models.json");
        if (s == null) return Array.Empty<Item>();

        using var doc = JsonDocument.Parse(s);
        var list = new List<Item>();
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        foreach (var m in doc.RootElement.GetProperty("models").EnumerateArray())
        {
            if (!m.TryGetProperty("file", out var f)) continue;
            var name = f.GetString();
            if (string.IsNullOrWhiteSpace(name) || !seen.Add(name)) continue;
            long size = 0;
            if (m.TryGetProperty("size", out var sz) && sz.TryGetInt64(out var v)) size = v;
            var baseName = "";
            if (m.TryGetProperty("base", out var b)) baseName = b.GetString() ?? "";
            list.Add(new Item(name, size, baseName));
        }
        return list.ToArray();
    }

    /// <summary>把网页传过来的文件名解析成清单项，保持 models.json 的顺序。</summary>
    public static Item[] Pick(IEnumerable<string> files)
    {
        if (files == null) return Array.Empty<Item>();
        var want = new HashSet<string>(files, StringComparer.OrdinalIgnoreCase);
        if (want.Count == 0) return Array.Empty<Item>();
        return Manifest().Where(i => want.Contains(i.File)).ToArray();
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

    /// <summary>Models that are still missing or broken. scope 为 null 表示全部。</summary>
    public static List<Item> Missing(string dir, IReadOnlyList<Item> scope = null)
    {
        var todo = new List<Item>();
        foreach (var item in scope ?? Manifest())
        {
            if (!LooksValid(Path.Combine(dir, item.File), item.Size)) todo.Add(item);
        }
        return todo;
    }

    /// <summary>下载全部缺失的模型。</summary>
    public static Task<List<string>> DownloadMissingAsync(
        string dir, IProgress<Progress> report, CancellationToken ct)
        => DownloadAsync(dir, null, report, ct);

    /// <summary>
    /// 下载缺失的模型。scope 为 null 表示全部清单，否则只处理这批（按角色下载用）。
    /// 返回下载失败的文件名。
    /// </summary>
    public static async Task<List<string>> DownloadAsync(
        string dir, IReadOnlyList<Item> scope,
        IProgress<Progress> report, CancellationToken ct)
    {
        Directory.CreateDirectory(dir);

        var all = scope ?? Manifest();
        var todo = Missing(dir, all);
        var failed = new List<string>();

        var prog = new Progress { Total = all.Count, Done = all.Count - todo.Count };
        report?.Report(prog);

        if (todo.Count == 0) return failed;

        using var http = new HttpClient { Timeout = Timeout.InfiniteTimeSpan };
        http.DefaultRequestHeaders.UserAgent.ParseAdd(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36");

        var queue = new ConcurrentQueue<Item>(todo);
        const int workers = 4;

        async Task Worker()
        {
            while (!ct.IsCancellationRequested && queue.TryDequeue(out var item))
            {
                prog.Current = item.File;
                report?.Report(prog);

                var got = await FetchOne(http, dir, item.File, item.Size, ct);
                if (got > 0)
                {
                    Interlocked.Add(ref prog.Bytes, got);
                }
                else if (!ct.IsCancellationRequested)
                {
                    lock (failed) failed.Add(item.File);
                }
                Interlocked.Increment(ref prog.Done);
                report?.Report(prog);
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

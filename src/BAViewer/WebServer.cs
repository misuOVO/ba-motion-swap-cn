using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Text;
using System.Threading;

namespace BAViewer;

/// <summary>
/// Minimal loopback HTTP server. TcpListener is used instead of HttpListener
/// because HttpListener needs an admin URL reservation on Windows, and this app
/// should run as a normal user.
/// </summary>
sealed class WebServer : IDisposable
{
    readonly TcpListener _listener;
    readonly Dictionary<string, byte[]> _resources = new(StringComparer.OrdinalIgnoreCase);
    readonly string _modelsDir;

    public int Port { get; }

    public WebServer(string modelsDir)
    {
        _modelsDir = modelsDir;

        var asm = Assembly.GetExecutingAssembly();
        foreach (var name in asm.GetManifestResourceNames())
        {
            if (!name.StartsWith("web/", StringComparison.Ordinal)) continue;
            var key = name.Substring(4).Replace('\\', '/');
            using var s = asm.GetManifestResourceStream(name);
            if (s == null) continue;
            using var ms = new MemoryStream();
            s.CopyTo(ms);
            _resources[key] = ms.ToArray();
        }

        // Prefer a fixed port so the origin (and therefore localStorage, which
        // remembers the chosen language) survives restarts. Fall back to any
        // free port when it is already taken (e.g. a second instance).
        TcpListener listener = null;
        foreach (var candidate in new[] { 47821, 47822, 47823, 0 })
        {
            try
            {
                var l = new TcpListener(IPAddress.Loopback, candidate);
                l.Start();
                listener = l;
                break;
            }
            catch (SocketException) { /* taken, try next */ }
        }
        if (listener == null) throw new InvalidOperationException("no free loopback port");
        _listener = listener;
        Port = ((IPEndPoint)_listener.LocalEndpoint).Port;
    }

    public void Start()
    {
        var t = new Thread(AcceptLoop) { IsBackground = true, Name = "http-accept" };
        t.Start();
    }

    void AcceptLoop()
    {
        while (true)
        {
            TcpClient client;
            try { client = _listener.AcceptTcpClient(); }
            catch { return; }
            ThreadPool.QueueUserWorkItem(_ => Handle(client));
        }
    }

    void Handle(TcpClient client)
    {
        try
        {
            using (client)
            using (var stream = client.GetStream())
            {
                client.ReceiveTimeout = 15000;
                client.SendTimeout = 60000;

                var head = ReadHead(stream);
                if (head == null) return;

                var lines = head.Split(new[] { "\r\n" }, StringSplitOptions.None);
                if (lines.Length == 0) return;

                var parts = lines[0].Split(' ');
                if (parts.Length < 2) return;

                bool headOnly = parts[0].Equals("HEAD", StringComparison.OrdinalIgnoreCase);
                var rawPath = parts[1];
                int q = rawPath.IndexOf('?');
                if (q >= 0) rawPath = rawPath.Substring(0, q);

                string path;
                try { path = Uri.UnescapeDataString(rawPath); }
                catch { path = rawPath; }

                if (path.StartsWith("/model/", StringComparison.Ordinal))
                    ServeModel(stream, path.Substring(7), headOnly);
                else
                    ServeStatic(stream, path, headOnly);
            }
        }
        catch
        {
            // a dropped connection is not interesting
        }
    }

    static string ReadHead(Stream s)
    {
        var buf = new List<byte>(1024);
        var one = new byte[1];
        while (buf.Count < 32768)
        {
            int n;
            try { n = s.Read(one, 0, 1); }
            catch { return null; }
            if (n <= 0) break;
            buf.Add(one[0]);
            int c = buf.Count;
            if (c >= 4 && buf[c - 1] == 10 && buf[c - 2] == 13 && buf[c - 3] == 10 && buf[c - 4] == 13)
                break;
        }
        return buf.Count == 0 ? null : Encoding.ASCII.GetString(buf.ToArray());
    }

    static string ReadExportDir()
    {
        try
        {
            var p = Path.Combine(AppContext.BaseDirectory, "settings.ini");
            if (!File.Exists(p)) return "";
            foreach (var line in File.ReadAllLines(p, Encoding.UTF8))
            {
                var i = line.IndexOf('=');
                if (i <= 0) continue;
                if (!line.Substring(0, i).Trim().Equals("export_dir", StringComparison.OrdinalIgnoreCase))
                    continue;
                return line.Substring(i + 1).Trim();
            }
        }
        catch { }
        return "";
    }

    void ServeStatic(Stream s, string path, bool headOnly)
    {
        if (path == "/" || path.Length == 0) path = "/index.html";
        if (path == "/favicon.ico") { WriteText(s, 204, "No Content", "text/plain", "", headOnly); return; }

        // tiny settings endpoint: the page asks where exports should go
        if (path == "/__settings")
        {
            var json = "{\"exportDir\":" +
                       System.Text.Json.JsonSerializer.Serialize(ReadExportDir()) + "}";
            WriteText(s, 200, "OK", "application/json; charset=utf-8", json, headOnly);
            return;
        }

        var key = path.TrimStart('/');
        if (!_resources.TryGetValue(key, out var body))
        {
            WriteText(s, 404, "Not Found", "text/plain; charset=utf-8",
                "404 " + key, headOnly);
            return;
        }

        WriteBytes(s, 200, "OK", MimeFor(key), body, headOnly, "no-cache");
    }

    void ServeModel(Stream s, string name, bool headOnly)
    {
        if (name.Length == 0 || name.Contains("..") || name.Contains('/') || name.Contains('\\'))
        {
            WriteText(s, 400, "Bad Request", "text/plain; charset=utf-8", "bad name", headOnly);
            return;
        }

        var full = Path.Combine(_modelsDir, name);
        if (!File.Exists(full))
        {
            WriteText(s, 404, "Not Found", "text/plain; charset=utf-8",
                "model not found: " + name, headOnly);
            return;
        }

        var info = new FileInfo(full);
        var header = BuildHeader(200, "OK", "model/gltf-binary", info.Length,
            "public, max-age=31536000, immutable");
        var hb = Encoding.ASCII.GetBytes(header);
        s.Write(hb, 0, hb.Length);
        if (headOnly) return;

        using var fs = new FileStream(full, FileMode.Open, FileAccess.Read, FileShare.Read, 262144);
        fs.CopyTo(s, 262144);
    }

    static void WriteBytes(Stream s, int code, string status, string type, byte[] body,
                           bool headOnly, string cache)
    {
        var header = BuildHeader(code, status, type, body.Length, cache);
        var hb = Encoding.ASCII.GetBytes(header);
        s.Write(hb, 0, hb.Length);
        if (!headOnly) s.Write(body, 0, body.Length);
    }

    static void WriteText(Stream s, int code, string status, string type, string text, bool headOnly)
    {
        WriteBytes(s, code, status, type, Encoding.UTF8.GetBytes(text), headOnly, "no-cache");
    }

    static string BuildHeader(int code, string status, string type, long length, string cache) =>
        $"HTTP/1.1 {code} {status}\r\n" +
        $"Content-Type: {type}\r\n" +
        $"Content-Length: {length}\r\n" +
        $"Cache-Control: {cache}\r\n" +
        "Connection: close\r\n\r\n";

    static string MimeFor(string path)
    {
        var ext = Path.GetExtension(path).ToLowerInvariant();
        return ext switch
        {
            ".html" => "text/html; charset=utf-8",
            ".js" or ".mjs" => "text/javascript; charset=utf-8",
            ".css" => "text/css; charset=utf-8",
            ".json" => "application/json; charset=utf-8",
            ".webp" => "image/webp",
            ".png" => "image/png",
            ".svg" => "image/svg+xml",
            ".glb" => "model/gltf-binary",
            ".ico" => "image/x-icon",
            _ => "application/octet-stream",
        };
    }

    public void Dispose()
    {
        try { _listener.Stop(); } catch { }
    }
}

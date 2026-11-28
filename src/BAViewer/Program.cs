using System;
using System.IO;
using System.Windows.Forms;

namespace BAViewer;

static class Program
{
    [STAThread]
    static void Main()
    {
        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);

        var exeDir = AppContext.BaseDirectory;
        var modelsDir = FindModels(exeDir);

        var server = new WebServer(modelsDir);
        server.Start();

        Application.Run(new MainForm(server, modelsDir));
    }

    static string FindModels(string exeDir)
    {
        var candidates = new[]
        {
            Path.Combine(exeDir, "models"),
            Path.GetFullPath(Path.Combine(exeDir, "..", "models")),
            @"D:\ba-motion-swap\models",
        };

        foreach (var c in candidates)
            if (Directory.Exists(c) && Directory.GetFiles(c, "*.glb").Length > 0)
                return c;

        return candidates[0];
    }
}

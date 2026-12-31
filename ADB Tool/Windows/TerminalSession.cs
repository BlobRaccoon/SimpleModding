using System.Diagnostics;
using System.Text;

namespace SimpleModding.AdbTool;

/// <summary>A long-lived "adb shell" for one device, so cd and other state carry between commands.</summary>
public sealed class TerminalSession : IDisposable
{
    private readonly Process _process;
    private bool _disposed;

    public event Action<string, bool>? Output;   // line, isError
    public event Action? Exited;

    public TerminalSession(string adbPath, string transportId)
    {
        var psi = new ProcessStartInfo(adbPath, $"-t {transportId} shell")
        {
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
            StandardOutputEncoding = Encoding.UTF8,
            StandardErrorEncoding = Encoding.UTF8,
        };
        _process = new Process { StartInfo = psi, EnableRaisingEvents = true };
        _process.OutputDataReceived += (_, e) => { if (e.Data != null) Output?.Invoke(e.Data.TrimEnd('\r'), false); };
        _process.ErrorDataReceived += (_, e) => { if (e.Data != null) Output?.Invoke(e.Data.TrimEnd('\r'), true); };
        _process.Exited += (_, _) => { if (!_disposed) Exited?.Invoke(); };
    }

    public bool IsRunning
    {
        get
        {
            try { return !_disposed && !_process.HasExited; }
            catch (InvalidOperationException) { return false; }
        }
    }

    public void Start()
    {
        _process.Start();
        _process.BeginOutputReadLine();
        _process.BeginErrorReadLine();
    }

    public void Send(string line)
    {
        if (!IsRunning) return;
        _process.StandardInput.Write(line + "\n");
        _process.StandardInput.Flush();
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        try { if (!_process.HasExited) _process.Kill(true); } catch (Exception) { }
        _process.Dispose();
    }
}

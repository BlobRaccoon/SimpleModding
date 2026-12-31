using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net.Http;
using System.Text;
using System.Text.RegularExpressions;

namespace SimpleModding.AdbTool;

public readonly record struct LogLine(string Text, string Kind);

public sealed record MdnsService(string Name, string Type, string Address);

public sealed record AdbDevice(string Serial, string State, string Name, string Codename, string TransportId);

public readonly record struct PairResult(bool Paired, bool Connected, string? Serial = null);

/// <summary>Finds adb, runs it, and pairs a Quest using only the 6-digit code.</summary>
public sealed class AdbService
{
    private const string PairingType = "_adb-tls-pairing._tcp";
    private const string ConnectType = "_adb-tls-connect._tcp";
    private const string PlatformToolsUrl = "https://dl.google.com/android/repository/platform-tools-latest-windows.zip";

    private static readonly string ToolsRoot =
        Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SimpleModding");

    public string? AdbPath { get; private set; }
    public bool HasAdb => AdbPath != null;

    public bool FindAdb()
    {
        var candidates = new List<string>
        {
            Path.Combine(AppContext.BaseDirectory, "adb.exe"),
            Path.Combine(AppContext.BaseDirectory, "platform-tools", "adb.exe"),
            Path.Combine(ToolsRoot, "platform-tools", "adb.exe"),
        };
        var path = Environment.GetEnvironmentVariable("PATH") ?? "";
        foreach (var dir in path.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries))
        {
            candidates.Add(Path.Combine(dir.Trim().Trim('"'), "adb.exe"));
        }

        AdbPath = candidates.FirstOrDefault(File.Exists);
        return HasAdb;
    }

    public async Task DownloadPlatformToolsAsync(IProgress<LogLine> log, CancellationToken ct = default)
    {
        Directory.CreateDirectory(ToolsRoot);
        var zip = Path.Combine(ToolsRoot, "platform-tools.zip");
        log.Report(new LogLine("Downloading Android platform-tools from dl.google.com...", "dim"));
        using (var http = new HttpClient())
        {
            using var stream = await http.GetStreamAsync(PlatformToolsUrl, ct);
            using var file = File.Create(zip);
            await stream.CopyToAsync(file, ct);
        }

        log.Report(new LogLine("Unpacking...", "dim"));
        ZipFile.ExtractToDirectory(zip, ToolsRoot, true);
        File.Delete(zip);

        if (FindAdb())
        {
            log.Report(new LogLine("adb is ready: " + AdbPath, "ok"));
        }
        else
        {
            log.Report(new LogLine("Download finished but adb.exe was not found.", "err"));
        }
    }

    /// <summary>
    /// Starts the adb server. This is run without redirected pipes: the daemon would
    /// inherit them and a read of its output would never finish.
    /// </summary>
    public async Task StartServerAsync()
    {
        if (AdbPath == null) return;
        var psi = new ProcessStartInfo(AdbPath, "start-server")
        {
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        psi.Environment["ADB_MDNS_OPENSCREEN"] = "1";
        try
        {
            using var p = Process.Start(psi);
            if (p == null) return;
            using var cts = new CancellationTokenSource(10000);
            await p.WaitForExitAsync(cts.Token);
        }
        catch (Exception)
        {
            // A later command will report the real problem.
        }
    }

    private ProcessStartInfo NewStartInfo()
    {
        var psi = new ProcessStartInfo(AdbPath!)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
            StandardOutputEncoding = Encoding.UTF8,
            StandardErrorEncoding = Encoding.UTF8,
        };
        psi.Environment["ADB_MDNS_OPENSCREEN"] = "1";
        return psi;
    }

    public Task<(int Code, string Output)> RunAsync(string args, int timeoutMs = 15000, CancellationToken ct = default)
    {
        if (AdbPath == null) return Task.FromResult((-1, "adb was not found."));
        var psi = NewStartInfo();
        psi.Arguments = args;
        return RunCoreAsync(psi, timeoutMs, ct);
    }

    /// <summary>Runs adb with an argument list, so paths with spaces are passed safely.</summary>
    public Task<(int Code, string Output)> RunListAsync(IEnumerable<string> args, int timeoutMs = 15000, CancellationToken ct = default)
    {
        if (AdbPath == null) return Task.FromResult((-1, "adb was not found."));
        var psi = NewStartInfo();
        foreach (var arg in args) psi.ArgumentList.Add(arg);
        return RunCoreAsync(psi, timeoutMs, ct);
    }

    private static async Task<(int Code, string Output)> RunCoreAsync(ProcessStartInfo psi, int timeoutMs, CancellationToken ct)
    {
        using var p = Process.Start(psi);
        if (p == null) return (-1, "Could not start adb.");

        var outTask = p.StandardOutput.ReadToEndAsync();
        var errTask = p.StandardError.ReadToEndAsync();
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        cts.CancelAfter(timeoutMs);
        try
        {
            await p.WaitForExitAsync(cts.Token);
        }
        catch (OperationCanceledException)
        {
            try { p.Kill(true); } catch (Exception) { }
            return (-1, "Timed out waiting for adb.");
        }

        var text = (await outTask + await errTask).Trim();
        return (p.ExitCode, text);
    }

    /// <summary>Installs (or reinstalls over) an APK on one device.</summary>
    public async Task<bool> InstallAsync(string transportId, string apkPath, IProgress<LogLine> log, CancellationToken ct = default)
    {
        if (!File.Exists(apkPath))
        {
            log.Report(new LogLine("File not found: " + apkPath, "err"));
            return false;
        }

        var size = new FileInfo(apkPath).Length / 1048576.0;
        log.Report(new LogLine($"adb install -r {Path.GetFileName(apkPath)} ({size:F1} MB)", "cmd"));
        log.Report(new LogLine("Installing. Big apps can take a few minutes...", "dim"));

        var (_, output) = await RunListAsync(new[] { "-t", transportId, "install", "-r", apkPath }, 900000, ct);
        var ok = output.Contains("Success", StringComparison.Ordinal);
        log.Report(new LogLine(output, ok ? "ok" : "err"));

        if (!ok)
        {
            var hint = output switch
            {
                var o when o.Contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") =>
                    "A copy signed with a different key is already installed. Uninstall it first (uninstall <package>). This erases its data.",
                var o when o.Contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") =>
                    "The headset is out of storage space.",
                var o when o.Contains("INSTALL_FAILED_NO_MATCHING_ABIS") || o.Contains("INSTALL_FAILED_OLDER_SDK") =>
                    "This APK is not built for Quest.",
                var o when o.Contains("unauthorized") =>
                    "Accept the debugging prompt inside the headset, then try again.",
                var o when o.Contains("not found") || o.Contains("offline") =>
                    "The headset is not connected. Check the Devices page.",
                _ => "",
            };
            if (hint.Length > 0) log.Report(new LogLine(hint, "warn"));
        }
        return ok;
    }

    public async Task<List<MdnsService>> ListMdnsAsync(CancellationToken ct = default)
    {
        var (_, output) = await RunAsync("mdns services", 8000, ct);
        var list = new List<MdnsService>();
        foreach (var line in output.Split('\n'))
        {
            var m = Regex.Match(line.Trim(), @"^(\S+)\s+(_adb[\w-]*\._tcp)\.?\s+(\S+:\d+)$");
            if (m.Success)
            {
                list.Add(new MdnsService(m.Groups[1].Value, m.Groups[2].Value, m.Groups[3].Value));
            }
        }
        return list;
    }

    private async Task<MdnsService?> WaitForServiceAsync(string type, string? host, TimeSpan timeout, CancellationToken ct)
    {
        var stop = DateTime.UtcNow + timeout;
        while (DateTime.UtcNow < stop && !ct.IsCancellationRequested)
        {
            var services = await ListMdnsAsync(ct);
            var hit = services.FirstOrDefault(s => s.Type == type && (host == null || HostOf(s.Address) == host));
            if (hit != null) return hit;
            await Task.Delay(1000, ct);
        }
        return null;
    }

    private static string HostOf(string address)
    {
        if (address.StartsWith('['))
        {
            return address[..(address.IndexOf(']') + 1)];
        }
        return address[..address.LastIndexOf(':')];
    }

    /// <summary>
    /// Pairs with the headset. The pairing IP and port are found over mDNS, so the
    /// caller only needs the 6-digit code. manualAddress is a fallback when mDNS is blocked.
    /// </summary>
    public async Task<PairResult> PairAsync(string code, string? manualAddress, IProgress<LogLine> log, CancellationToken ct = default)
    {
        await StartServerAsync();

        string pairAddress;
        if (manualAddress != null)
        {
            pairAddress = manualAddress;
        }
        else
        {
            log.Report(new LogLine("Looking for your Quest. Keep the pairing code screen open on the headset...", "dim"));
            var found = await WaitForServiceAsync(PairingType, null, TimeSpan.FromSeconds(25), ct);
            if (found == null)
            {
                log.Report(new LogLine(
                    "No Quest is waiting to pair. Check that the headset and this PC are on the same Wi-Fi and that " +
                    "'Pair device with pairing code' is open on the headset. If it still fails, use Advanced and enter the IP and port shown there.",
                    "err"));
                return new PairResult(false, false);
            }
            pairAddress = found.Address;
            log.Report(new LogLine("Found " + pairAddress, "ok"));
        }

        log.Report(new LogLine($"adb pair {pairAddress} ******", "cmd"));
        var (_, pairOutput) = await RunAsync($"pair {pairAddress} {code}", 20000, ct);
        var paired = pairOutput.Contains("Successfully paired", StringComparison.OrdinalIgnoreCase);
        log.Report(new LogLine(pairOutput, paired ? "ok" : "err"));
        if (!paired) return new PairResult(false, false);

        var host = HostOf(pairAddress);
        log.Report(new LogLine("Paired. Looking for the connect port...", "dim"));
        var connectService = await WaitForServiceAsync(ConnectType, host, TimeSpan.FromSeconds(20), ct);
        if (connectService == null)
        {
            log.Report(new LogLine("Paired, but the Quest did not announce its connect port. Turn Wireless debugging off and on, then press Refresh.", "warn"));
            return new PairResult(true, false);
        }

        log.Report(new LogLine("adb connect " + connectService.Address, "cmd"));
        var (_, connectOutput) = await RunAsync("connect " + connectService.Address, 15000, ct);
        var connected = connectOutput.Contains("connected to", StringComparison.OrdinalIgnoreCase);
        log.Report(new LogLine(connectOutput, connected ? "ok" : "err"));
        return new PairResult(true, connected, connected ? connectService.Address : null);
    }

    public async Task<List<AdbDevice>> ListDevicesAsync(CancellationToken ct = default)
    {
        var (_, output) = await RunAsync("devices -l", 10000, ct);
        var list = new List<AdbDevice>();
        foreach (var raw in output.Split('\n'))
        {
            var line = raw.Trim();
            var m = Regex.Match(line, @"^(\S+)\s+(device|offline|unauthorized|authorizing|no permissions\S*)\s*(.*)$");
            if (!m.Success) continue;

            var rest = m.Groups[3].Value;
            var model = Regex.Match(rest, @"model:(\S+)").Groups[1].Value.Replace('_', ' ');
            var codename = Regex.Match(rest, @"device:(\S+)").Groups[1].Value;
            var name = model.Length > 0 ? model : "Android device";
            var transport = Regex.Match(rest, @"transport_id:(\d+)").Groups[1].Value;
            list.Add(new AdbDevice(m.Groups[1].Value, m.Groups[2].Value, name, codename, transport));
        }
        return list;
    }

    public async Task<string> DisconnectAllAsync(CancellationToken ct = default)
    {
        var (_, output) = await RunAsync("disconnect", 10000, ct);
        return output;
    }
}

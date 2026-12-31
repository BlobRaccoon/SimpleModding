using System.Collections.ObjectModel;
using System.ComponentModel;
using System.IO;
using System.IO.Compression;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Microsoft.Web.WebView2.Core;
using Microsoft.Win32;

namespace SimpleModding.AdbTool;

public sealed class DeviceRow : INotifyPropertyChanged
{
    private bool _isTarget;
    public event PropertyChangedEventHandler? PropertyChanged;
    public bool IsTarget
    {
        get => _isTarget;
        set
        {
            if (_isTarget == value) return;
            _isTarget = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsTarget)));
        }
    }

    public string Title { get; init; } = "";
    public string Meta { get; init; } = "";
    public string StateText { get; init; } = "";
    public Brush StateBrush { get; init; } = Brushes.Gray;
    public string Serial { get; init; } = "";
    public string TransportId { get; init; } = "";
    public ImageSource? Icon { get; init; }
    public Visibility TerminalVisibility { get; init; } = Visibility.Collapsed;
}

public partial class MainWindow : Window
{
    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);

    private readonly AdbService _adb = new();
    private readonly ObservableCollection<DeviceRow> _rows = new();
    private readonly ObservableCollection<DeviceRow> _targets = new();
    private readonly List<string> _history = new();
    private static readonly string DownloadDir = System.IO.Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SimpleModding", "Downloads");

    private const int HelpPageSize = 5;
    private static readonly (string Usage, string Text)[] HelpEntries =
    {
        ("help [page]", "Show this list. Example: help 2 shows the second page."),
        ("clear", "Clear the screen."),
        ("exit", "Close the terminal."),
        ("install \"C:\\path\\app.apk\"", "Install an APK from your PC onto this headset."),
        ("uninstall <package>", "Remove an app. Example: uninstall com.example.app"),
        ("apps", "List the apps you installed."),
        ("battery", "Show battery level and charging state."),
        ("info", "Show model, Android version and free storage."),
        ("push <pc path> <headset path>", "Copy a file to the headset. Example: push \"C:\\a.txt\" /sdcard/a.txt"),
        ("pull <headset path> <pc path>", "Copy a file from the headset. Example: pull /sdcard/a.txt \"C:\\a.txt\""),
        ("ls /sdcard", "Any other command runs on the headset itself. This one lists its storage."),
        ("getprop ro.product.model", "Another headset command: prints the model name."),
        ("reboot", "Restart the headset. Only use it when you mean to."),
    };

    private string? _terminalSerial;
    private string? _targetSerial;
    private bool _installing;
    private bool _browserReady;
    private bool _browserFailed;
    private int _historyIndex;
    private TerminalSession? _terminal;
    private bool _busy;

    public MainWindow()
    {
        InitializeComponent();
        Icon = BitmapFrame.Create(new Uri("pack://application:,,,/Assets/app-icon.png"));
        DeviceList.ItemsSource = _rows;
        TargetList.ItemsSource = _targets;
        SourceInitialized += (_, _) => UseDarkTitleBar();
        Loaded += async (_, _) => await StartupAsync();
    }

    private void UseDarkTitleBar()
    {
        var handle = new WindowInteropHelper(this).Handle;
        int on = 1;
        DwmSetWindowAttribute(handle, 20, ref on, sizeof(int));
        int caption = 0x00141211; // ink, as 0x00BBGGRR. Windows 11 only; ignored elsewhere.
        DwmSetWindowAttribute(handle, 35, ref caption, sizeof(int));
    }

    private Brush Res(string key) => (Brush)FindResource(key);

    private Brush KindBrush(string kind) => kind switch
    {
        "ok" => Res("AccentBrush"),
        "cmd" => Res("AccentBrush"),
        "warn" => Res("WarnBrush"),
        "err" => Res("DangerBrush"),
        "dim" => Res("TextMutedBrush"),
        _ => Res("TextPrimaryBrush"),
    };

    private void Log(string text, string kind = "")
    {
        if (string.IsNullOrWhiteSpace(text)) return;
        var prefix = kind == "cmd" ? "> " : "";
        var paragraph = new Paragraph(new Run(prefix + text) { Foreground = KindBrush(kind) })
        {
            Margin = new Thickness(0),
        };
        ConsoleBox.Document.Blocks.Add(paragraph);
        ConsoleBox.ScrollToEnd();
    }

    private void SetStatus(string text, string kind)
    {
        StatusText.Text = text;
        StatusText.Foreground = KindBrush(kind);
    }

    private void SetBusy(bool busy)
    {
        _busy = busy;
        PairButton.IsEnabled = !busy;
        CodeBox.IsEnabled = !busy;
        if (busy) SetStatus("Working...", "dim");
    }

    private async Task StartupAsync()
    {
        Log("Simple Modding ADB Tool", "dim");
        if (!_adb.FindAdb())
        {
            AdbBanner.Visibility = Visibility.Visible;
            Log("adb was not found. Use the download button on the Pair page.", "warn");
            return;
        }

        Log("Using " + _adb.AdbPath, "dim");
        await _adb.StartServerAsync();
        await RefreshDevicesAsync();
        CodeBox.Focus();
    }

    private async Task RefreshDevicesAsync()
    {
        if (!_adb.HasAdb) return;
        var devices = await _adb.ListDevicesAsync();
        _rows.Clear();
        foreach (var d in devices)
        {
            var (text, brush) = d.State switch
            {
                "device" => ("CONNECTED", Res("AccentBrush")),
                "unauthorized" => ("UNAUTHORIZED", Res("WarnBrush")),
                "authorizing" => ("PAIRING", Res("InfoBrush")),
                _ => ("OFFLINE", Res("DangerBrush")),
            };
            var (modelName, iconFile) = d.Codename switch
            {
                "hollywood" => ("Quest 2", "quest-2.png"),
                "eureka" => ("Quest 3", "quest-3.png"),
                "panther" => ("Quest 3S", "quest-3s.png"),
                "seacliff" => ("Quest Pro", "quest-pro.png"),
                "monterey" => ("Quest", "quest-2.png"),
                _ => (d.Name, "headset.png"),
            };
            var title = d.Codename.Length > 0 ? $"{modelName} ({d.Codename})" : modelName;
            _rows.Add(new DeviceRow
            {
                Title = title,
                Meta = d.Serial,
                StateText = text,
                StateBrush = brush,
                Serial = d.Serial,
                TransportId = d.TransportId,
                Icon = new BitmapImage(new Uri("pack://application:,,,/Assets/" + iconFile)),
                TerminalVisibility = d.State == "device" ? Visibility.Visible : Visibility.Collapsed,
            });
        }
        NoDevicesText.Visibility = _rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;

        var connected = _rows.Where(r => r.TerminalVisibility == Visibility.Visible).ToList();
        if (_targetSerial == null || !connected.Any(r => r.TransportId == _targetSerial))
        {
            _targetSerial = connected.FirstOrDefault()?.TransportId;
        }
        _targets.Clear();
        foreach (var row in connected)
        {
            row.IsTarget = row.TransportId == _targetSerial;
            _targets.Add(row);
        }
        NoTargetText.Visibility = connected.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void Nav_Checked(object sender, RoutedEventArgs e)
    {
        if (PairPage == null || DevicesPage == null || InstallPage == null) return;
        PairPage.Visibility = NavPair.IsChecked == true ? Visibility.Visible : Visibility.Collapsed;
        DevicesPage.Visibility = NavDevices.IsChecked == true ? Visibility.Visible : Visibility.Collapsed;
        var install = NavInstall.IsChecked == true;
        InstallPage.Visibility = install ? Visibility.Visible : Visibility.Collapsed;
        ConsoleRow.Height = new GridLength(install ? 150 : 240);
        if (install)
        {
            Dispatcher.BeginInvoke(new Action(() => { _ = RefreshDevicesAsync(); _ = EnsureBrowserAsync(); }), DispatcherPriority.Loaded);
        }
    }

    private void CodeBox_PreviewTextInput(object sender, TextCompositionEventArgs e)
    {
        e.Handled = !e.Text.All(char.IsAsciiDigit);
    }

    private void CodeBox_Pasting(object sender, DataObjectPastingEventArgs e)
    {
        if (e.DataObject.GetData(DataFormats.Text) is string pasted)
        {
            var digits = new string(pasted.Where(char.IsAsciiDigit).Take(6).ToArray());
            CodeBox.Text = digits;
            CodeBox.CaretIndex = digits.Length;
        }
        e.CancelCommand();
    }

    private async void CodeBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter)
        {
            e.Handled = true;
            await PairAsync();
        }
    }

    private async void PairButton_Click(object sender, RoutedEventArgs e) => await PairAsync();

    private void AdvancedToggle_Click(object sender, RoutedEventArgs e)
    {
        AdvancedPanel.Visibility = AdvancedPanel.Visibility == Visibility.Visible ? Visibility.Collapsed : Visibility.Visible;
    }

    private async Task PairAsync()
    {
        if (_busy) return;

        var code = CodeBox.Text.Trim();
        if (code.Length != 6)
        {
            SetStatus("Enter the 6-digit pairing code from your Quest.", "warn");
            CodeBox.Focus();
            return;
        }
        if (!_adb.HasAdb)
        {
            AdbBanner.Visibility = Visibility.Visible;
            SetStatus("adb is missing. Download platform-tools first.", "warn");
            return;
        }

        SetBusy(true);
        try
        {
            var manual = ManualBox.Text.Trim();
            var progress = new Progress<LogLine>(l => Log(l.Text, l.Kind));
            var result = await _adb.PairAsync(code, manual.Length > 0 ? manual : null, progress);

            if (result.Paired && result.Connected) SetStatus("Paired and connected.", "ok");
            else if (result.Paired) SetStatus("Paired. Not connected yet.", "warn");
            else SetStatus("Pairing failed. See the console.", "err");

            if (result.Paired)
            {
                CodeBox.Clear();
                await RefreshDevicesAsync();
            }

            if (result.Paired && result.Connected && result.Serial != null)
            {
                ConsoleBox.Document.Blocks.Clear();
                SetStatus("", "dim");
                NavDevices.IsChecked = true;
                var id = await ResolveTransportAsync(result.Serial);
                if (id != null)
                {
                    StartTerminal(id);
                }
                else
                {
                    Log("Connected, but the headset is not in the device list yet. Press Refresh on the Devices page.", "warn");
                }
            }
        }
        catch (Exception ex)
        {
            Log(ex.Message, "err");
            SetStatus("Something went wrong. See the console.", "err");
        }
        finally
        {
            SetBusy(false);
        }
    }

    /// <summary>
    /// Finds the adb transport for the headset we just connected to. adb may list it as ip:port
    /// or under an mDNS name, so match the address first and otherwise take the newest connection.
    /// </summary>
    private async Task<string?> ResolveTransportAsync(string address)
    {
        for (var attempt = 0; attempt < 6; attempt++)
        {
            await RefreshDevicesAsync();
            var connected = _rows.Where(r => r.TerminalVisibility == Visibility.Visible).ToList();
            var exact = connected.FirstOrDefault(r => r.Serial == address);
            if (exact != null) return exact.TransportId;

            var newest = connected
                .Select(r => (Row: r, Id: int.TryParse(r.TransportId, out var n) ? n : -1))
                .OrderByDescending(x => x.Id)
                .FirstOrDefault();
            if (newest.Row != null) return newest.Row.TransportId;

            await Task.Delay(1000);
        }
        return null;
    }

    private void DeviceTerminal_Click(object sender, RoutedEventArgs e)
    {
        if (sender is FrameworkElement { DataContext: DeviceRow row })
        {
            ConsoleBox.Document.Blocks.Clear();
            StartTerminal(row.TransportId);
        }
    }

    private void StartTerminal(string transportId)
    {
        if (AdbPathMissing()) return;
        CloseTerminal(quiet: true);

        var title = _rows.FirstOrDefault(r => r.TransportId == transportId)?.Title ?? "your headset";
        _history.Clear();
        _historyIndex = 0;

        var session = new TerminalSession(_adb.AdbPath!, transportId);
        session.Output += (line, isError) => Dispatcher.BeginInvoke(new Action(() =>
        {
            if (!ReferenceEquals(_terminal, session)) return;
            Log(line, isError ? "err" : "");
        }));
        session.Exited += () => Dispatcher.BeginInvoke(new Action(() =>
        {
            if (!ReferenceEquals(_terminal, session)) return;
            Log("Session ended.", "dim");
            CloseTerminal(quiet: true);
        }));

        try
        {
            session.Start();
        }
        catch (Exception ex)
        {
            Log("Could not open a shell: " + ex.Message, "err");
            session.Dispose();
            return;
        }

        _terminal = session;
        _terminalSerial = transportId;
        _targetSerial = transportId;
        foreach (var t in _targets) t.IsTarget = t.TransportId == transportId;
        ConsoleTitle.Text = "TERMINAL  -  " + title.ToUpperInvariant();
        CloseTerminalButton.Visibility = Visibility.Visible;
        TerminalInputRow.Visibility = Visibility.Visible;
        Log($"Connected to {title}. Type help to see commands, or exit to close.", "dim");
        TerminalInput.Focus();
    }

    private bool AdbPathMissing() => _adb.AdbPath == null;

    private void CloseTerminal(bool quiet = false)
    {
        var session = _terminal;
        _terminal = null;
        session?.Dispose();
        ConsoleTitle.Text = "CONSOLE";
        CloseTerminalButton.Visibility = Visibility.Collapsed;
        TerminalInputRow.Visibility = Visibility.Collapsed;
        if (!quiet) Log("Terminal closed.", "dim");
    }

    private void CloseTerminal_Click(object sender, RoutedEventArgs e) => CloseTerminal();

    private void TerminalInput_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        switch (e.Key)
        {
            case Key.Enter:
                e.Handled = true;
                RunTerminalCommand();
                break;
            case Key.Up when _history.Count > 0:
                e.Handled = true;
                _historyIndex = Math.Max(0, _historyIndex - 1);
                TerminalInput.Text = _history[_historyIndex];
                TerminalInput.CaretIndex = TerminalInput.Text.Length;
                break;
            case Key.Down when _history.Count > 0:
                e.Handled = true;
                _historyIndex = Math.Min(_history.Count, _historyIndex + 1);
                TerminalInput.Text = _historyIndex < _history.Count ? _history[_historyIndex] : "";
                TerminalInput.CaretIndex = TerminalInput.Text.Length;
                break;
        }
    }

    private void RunTerminalCommand()
    {
        var command = TerminalInput.Text.Trim();
        TerminalInput.Clear();
        if (command.Length == 0 || _terminal == null) return;

        _history.Add(command);
        _historyIndex = _history.Count;
        Log(command, "cmd");

        var parts = SplitArgs(command);
        var name = parts[0].ToLowerInvariant();
        var rest = parts.Skip(1).ToArray();

        switch (name)
        {
            case "help":
            case "?":
                ShowHelp(rest);
                return;
            case "clear":
            case "cls":
                ConsoleBox.Document.Blocks.Clear();
                return;
            case "exit":
            case "quit":
                CloseTerminal();
                return;
            case "apps":
                _terminal.Send("pm list packages -3");
                return;
            case "battery":
                _terminal.Send("dumpsys battery | grep -E 'level|status|powered|temperature'");
                return;
            case "info":
                _terminal.Send("getprop ro.product.model; getprop ro.build.version.release; getprop ro.product.device; df -h /sdcard | tail -n 1");
                return;
            case "uninstall":
                if (rest.Length != 1 || !Regex.IsMatch(rest[0], @"^[A-Za-z0-9._]+$"))
                {
                    Log("Usage: uninstall com.example.app", "warn");
                    return;
                }
                _terminal.Send("pm uninstall " + rest[0]);
                return;
            case "install":
                if (rest.Length != 1)
                {
                    Log("Usage: install \"C:\\path\\app.apk\"", "warn");
                    return;
                }
                _ = InstallApkAsync(rest[0], _terminalSerial!);
                return;
            case "push":
            case "pull":
                if (rest.Length != 2)
                {
                    Log($"Usage: {name} <from> <to>. Type help 2 for examples.", "warn");
                    return;
                }
                _ = TransferAsync(name, rest[0], rest[1], _terminalSerial!);
                return;
        }

        _terminal.Send(command);
    }

    private static string[] SplitArgs(string line) =>
        Regex.Matches(line, "\"([^\"]*)\"|(\\S+)")
             .Select(m => m.Groups[1].Success ? m.Groups[1].Value : m.Groups[2].Value)
             .ToArray();

    private void ShowHelp(string[] args)
    {
        var pages = (HelpEntries.Length + HelpPageSize - 1) / HelpPageSize;
        var page = 1;
        if (args.Length > 0 && !int.TryParse(args[0], out page))
        {
            Log("Usage: help 2 (a page number)", "warn");
            return;
        }
        if (page < 1 || page > pages)
        {
            Log($"There are {pages} pages. Try: help 1", "warn");
            return;
        }

        Log($"Commands, page {page} of {pages}", "dim");
        foreach (var (usage, text) in HelpEntries.Skip((page - 1) * HelpPageSize).Take(HelpPageSize))
        {
            Log(usage, "ok");
            Log("    " + text, "dim");
        }
        Log(page < pages
            ? $"Type help {page + 1} for the next page."
            : "That is every command. Anything else you type runs on the headset.", "dim");
    }

    private async Task TransferAsync(string verb, string from, string to, string transportId)
    {
        Log($"adb {verb} {from} {to}", "cmd");
        var (code, output) = await _adb.RunListAsync(new[] { "-t", transportId, verb, from, to }, 600000);
        Log(output, code == 0 ? "ok" : "err");
    }

    // ---------- Install page

    private void SetInstallStatus(string text, string kind)
    {
        InstallStatus.Text = text;
        InstallStatus.Foreground = KindBrush(kind);
    }

    private string TargetTitle() =>
        _rows.FirstOrDefault(r => r.TransportId == _targetSerial)?.Title ?? _targetSerial ?? "your headset";

    private void Chip_Checked(object sender, RoutedEventArgs e)
    {
        if (sender is FrameworkElement { DataContext: DeviceRow row })
        {
            _targetSerial = row.TransportId;
        }
    }

    private async Task<bool> InstallApkAsync(string path, string transportId)
    {
        if (_installing)
        {
            Log("An install is already running.", "warn");
            return false;
        }

        _installing = true;
        var name = Path.GetFileName(path);
        SetInstallStatus("Installing " + name + "...", "dim");
        try
        {
            var progress = new Progress<LogLine>(l => Log(l.Text, l.Kind));
            var ok = await _adb.InstallAsync(transportId, path, progress);
            SetInstallStatus(ok ? "Installed " + name : "Install failed. See the console.", ok ? "ok" : "err");
            return ok;
        }
        catch (Exception ex)
        {
            Log(ex.Message, "err");
            SetInstallStatus("Install failed. See the console.", "err");
            return false;
        }
        finally
        {
            _installing = false;
        }
    }

    private async Task InstallFilesAsync(IEnumerable<string> files)
    {
        await RefreshDevicesAsync();
        if (_targetSerial == null)
        {
            SetInstallStatus("Connect a headset first.", "warn");
            Log("No connected headset. Pair one on the Pair page first.", "warn");
            return;
        }

        foreach (var file in files)
        {
            if (!file.EndsWith(".apk", StringComparison.OrdinalIgnoreCase))
            {
                Log($"Skipped {Path.GetFileName(file)}: not an APK.", "warn");
                continue;
            }
            await InstallApkAsync(file, _targetSerial);
        }
    }

    private void DropZone_DragOver(object sender, DragEventArgs e)
    {
        var ok = e.Data.GetDataPresent(DataFormats.FileDrop);
        e.Effects = ok ? DragDropEffects.Copy : DragDropEffects.None;
        DropOutline.Stroke = ok ? Res("AccentBrush") : Res("Surface400Brush");
        e.Handled = true;
    }

    private void DropZone_DragLeave(object sender, DragEventArgs e)
    {
        DropOutline.Stroke = Res("Surface400Brush");
    }

    private async void DropZone_Drop(object sender, DragEventArgs e)
    {
        DropOutline.Stroke = Res("Surface400Brush");
        if (e.Data.GetData(DataFormats.FileDrop) is string[] files)
        {
            await InstallFilesAsync(files);
        }
    }

    private async void BrowseButton_Click(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFileDialog
        {
            Title = "Choose an APK",
            Filter = "Android apps (*.apk)|*.apk",
            Multiselect = true,
        };
        if (dialog.ShowDialog(this) == true)
        {
            await InstallFilesAsync(dialog.FileNames);
        }
    }

    private const string ItchHome = "https://itch.io/games/platform-android";

    private string SearchUrl()
    {
        var query = SearchBox.Text.Trim();
        return query.Length == 0 ? ItchHome : "https://itch.io/search?q=" + Uri.EscapeDataString(query);
    }

    private void SearchButton_Click(object sender, RoutedEventArgs e) => RunSearch();

    private void SearchBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter)
        {
            e.Handled = true;
            RunSearch();
        }
    }

    private void RunSearch()
    {
        if (_browserReady)
        {
            ItchBrowser.CoreWebView2.Navigate(SearchUrl());
        }
        else
        {
            OpenExternal(SearchUrl());
        }
    }

    private void OpenExternal_Click(object sender, RoutedEventArgs e)
    {
        var current = _browserReady ? ItchBrowser.Source?.ToString() : null;
        OpenExternal(current ?? SearchUrl());
    }

    private static void OpenExternal(string url)
    {
        System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true });
    }

    private async Task EnsureBrowserAsync()
    {
        if (_browserReady || _browserFailed) return;
        try
        {
            var folder = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SimpleModding", "WebView2");
            var env = await CoreWebView2Environment.CreateAsync(null, folder);
            await ItchBrowser.EnsureCoreWebView2Async(env);

            var web = ItchBrowser.CoreWebView2;
            web.Settings.AreDevToolsEnabled = false;
            web.DownloadStarting += OnDownloadStarting;
            web.NewWindowRequested += (_, args) =>
            {
                args.Handled = true;
                web.Navigate(args.Uri);
            };
            web.Navigate(ItchHome);
            _browserReady = true;
        }
        catch (Exception ex)
        {
            _browserFailed = true;
            ItchBrowser.Visibility = Visibility.Collapsed;
            BrowserNote.Visibility = Visibility.Visible;
            BrowserNote.Text = "The built-in browser could not start. It needs the Microsoft Edge WebView2 runtime. " +
                               "You can still press Search itch.io or Open in browser, then drop the downloaded APK above.";
            Log("Browser: " + ex.Message, "warn");
        }
    }

    private void OnDownloadStarting(object? sender, CoreWebView2DownloadStartingEventArgs e)
    {
        var name = Path.GetFileName(e.ResultFilePath);
        var ext = Path.GetExtension(name).ToLowerInvariant();
        if (ext != ".apk" && ext != ".zip")
        {
            e.Cancel = true;
            Log($"Skipped {name}: only APK and ZIP downloads are handled here.", "warn");
            return;
        }

        Directory.CreateDirectory(DownloadDir);
        var target = Path.Combine(DownloadDir, name);
        try
        {
            if (File.Exists(target)) File.Delete(target);
        }
        catch (IOException)
        {
            // The new download will report its own error.
        }

        e.ResultFilePath = target;
        e.Handled = true;
        Log($"Downloading {name}...", "dim");

        var operation = e.DownloadOperation;
        operation.StateChanged += async (_, _) =>
        {
            if (operation.State == CoreWebView2DownloadState.Completed)
            {
                await OnDownloadedAsync(target);
            }
            else if (operation.State == CoreWebView2DownloadState.Interrupted)
            {
                Log($"Download of {name} was interrupted.", "err");
            }
        };
    }

    private async Task OnDownloadedAsync(string path)
    {
        var apk = path;
        if (path.EndsWith(".zip", StringComparison.OrdinalIgnoreCase))
        {
            var folder = Path.Combine(DownloadDir, Path.GetFileNameWithoutExtension(path));
            try
            {
                if (Directory.Exists(folder)) Directory.Delete(folder, true);
                ZipFile.ExtractToDirectory(path, folder);
            }
            catch (Exception ex)
            {
                Log("Could not unpack the ZIP: " + ex.Message, "err");
                return;
            }

            var apks = Directory.GetFiles(folder, "*.apk", SearchOption.AllDirectories);
            if (apks.Length != 1)
            {
                Log($"The ZIP has {apks.Length} APK files. Unpacked to {folder}. Use Browse to pick one.", "warn");
                return;
            }
            apk = apks[0];
        }

        if (_targetSerial == null)
        {
            Log("Downloaded " + Path.GetFileName(apk) + ", but no headset is connected. Pair first, then drop the file.", "warn");
            return;
        }

        var size = new FileInfo(apk).Length / 1048576.0;
        var answer = MessageBox.Show(
            this,
            $"Install {Path.GetFileName(apk)} ({size:F1} MB) on {TargetTitle()}?\n\nOnly install apps from creators you trust.",
            "Install app",
            MessageBoxButton.YesNo,
            MessageBoxImage.Question);
        if (answer == MessageBoxResult.Yes)
        {
            await InstallApkAsync(apk, _targetSerial);
        }
        else
        {
            Log("Install cancelled. The file is in " + DownloadDir, "dim");
        }
    }

    protected override void OnClosed(EventArgs e)
    {
        CloseTerminal(quiet: true);
        base.OnClosed(e);
    }

    private async void DownloadButton_Click(object sender, RoutedEventArgs e)
    {
        DownloadButton.IsEnabled = false;
        try
        {
            var progress = new Progress<LogLine>(l => Log(l.Text, l.Kind));
            await _adb.DownloadPlatformToolsAsync(progress);
            if (_adb.HasAdb)
            {
                AdbBanner.Visibility = Visibility.Collapsed;
                await _adb.StartServerAsync();
                await RefreshDevicesAsync();
            }
        }
        catch (Exception ex)
        {
            Log("Download failed: " + ex.Message, "err");
        }
        finally
        {
            DownloadButton.IsEnabled = true;
        }
    }

    private async void RefreshButton_Click(object sender, RoutedEventArgs e) => await RefreshDevicesAsync();

    private async void DisconnectButton_Click(object sender, RoutedEventArgs e)
    {
        Log("adb disconnect", "cmd");
        Log(await _adb.DisconnectAllAsync());
        await RefreshDevicesAsync();
    }
}

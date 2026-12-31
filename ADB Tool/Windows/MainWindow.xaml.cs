using System.Collections.ObjectModel;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace SimpleModding.AdbTool;

public sealed class DeviceRow
{
    public string Title { get; init; } = "";
    public string Meta { get; init; } = "";
    public string StateText { get; init; } = "";
    public Brush StateBrush { get; init; } = Brushes.Gray;
    public string Serial { get; init; } = "";
    public ImageSource? Icon { get; init; }
    public Visibility TerminalVisibility { get; init; } = Visibility.Collapsed;
}

public partial class MainWindow : Window
{
    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);

    private readonly AdbService _adb = new();
    private readonly ObservableCollection<DeviceRow> _rows = new();
    private readonly List<string> _history = new();
    private int _historyIndex;
    private TerminalSession? _terminal;
    private bool _busy;

    public MainWindow()
    {
        InitializeComponent();
        Icon = BitmapFrame.Create(new Uri("pack://application:,,,/Assets/app-icon.png"));
        DeviceList.ItemsSource = _rows;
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
                Icon = new BitmapImage(new Uri("pack://application:,,,/Assets/" + iconFile)),
                TerminalVisibility = d.State == "device" ? Visibility.Visible : Visibility.Collapsed,
            });
        }
        NoDevicesText.Visibility = _rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void Nav_Checked(object sender, RoutedEventArgs e)
    {
        if (PairPage == null || DevicesPage == null) return;
        var devices = NavDevices.IsChecked == true;
        PairPage.Visibility = devices ? Visibility.Collapsed : Visibility.Visible;
        DevicesPage.Visibility = devices ? Visibility.Visible : Visibility.Collapsed;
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
                StartTerminal(result.Serial);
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

    private void DeviceTerminal_Click(object sender, RoutedEventArgs e)
    {
        if (sender is FrameworkElement { DataContext: DeviceRow row })
        {
            ConsoleBox.Document.Blocks.Clear();
            StartTerminal(row.Serial);
        }
    }

    private void StartTerminal(string serial)
    {
        if (AdbPathMissing()) return;
        CloseTerminal(quiet: true);

        var title = _rows.FirstOrDefault(r => r.Serial == serial)?.Title ?? serial;
        _history.Clear();
        _historyIndex = 0;

        var session = new TerminalSession(_adb.AdbPath!, serial);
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
        ConsoleTitle.Text = "TERMINAL  -  " + title.ToUpperInvariant();
        CloseTerminalButton.Visibility = Visibility.Visible;
        TerminalInputRow.Visibility = Visibility.Visible;
        Log($"Connected to {title}. Type a command. Type exit to close.", "dim");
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

        if (command == "clear" || command == "cls")
        {
            ConsoleBox.Document.Blocks.Clear();
            return;
        }
        if (command == "exit" || command == "quit")
        {
            CloseTerminal();
            return;
        }
        _terminal.Send(command);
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

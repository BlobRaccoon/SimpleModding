using System.Runtime.InteropServices;
using System.Windows;

namespace SimpleModding.AdbTool;

public partial class App : Application
{
    [DllImport("shell32.dll", SetLastError = true)]
    private static extern void SetCurrentProcessExplicitAppUserModelID([MarshalAs(UnmanagedType.LPWStr)] string appId);

    protected override void OnStartup(StartupEventArgs e)
    {
        SetCurrentProcessExplicitAppUserModelID("SimpleModding.AdbTool");
        base.OnStartup(e);
    }
}

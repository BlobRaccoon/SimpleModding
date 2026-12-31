# Simple Modding ADB Tool (Windows)

WPF app on .NET 8 for pairing and managing a Quest over wireless adb.

## What it does

- **Pair with only the 6-digit code.** Quest's wireless debugging announces its pairing IP and port over mDNS. The app finds them with `adb mdns services`, runs `adb pair`, then finds the connect port and runs `adb connect`. An "Advanced" box takes an IP and port by hand if mDNS is blocked on your network.
- **Devices page** with name, codename, serial and a status pill. Refresh and Disconnect all.
- **Console** that shows the adb commands it runs. The pairing code is never printed.
- Finds `adb.exe` next to the app, in `platform-tools`, in `%LocalAppData%\SimpleModding`, or on PATH. If none, it can download Google's platform-tools for you.

Style follows the Simple Modding ADB Tool design system (`Theme.xaml` holds the tokens).

## Build

GitHub Actions builds `SimpleModdingADB.exe` on every push that touches this folder (workflow: `.github/workflows/build-windows.yml`). Download it from the run's Artifacts.

To build locally with the .NET 8 SDK on Windows:

```
dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true
```

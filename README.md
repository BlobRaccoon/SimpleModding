<p align="center">
  <img src="ADB%20Tool/Logo.png" alt="Simple Modding" width="600">
</p>

<h3 align="center">A collection of Quest modding tools.</h3>

<p align="center">
  <a href="https://github.com/BlobRaccoon/SimpleModding/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/BlobRaccoon/SimpleModding?color=3DDC84&label=release"></a>
  <img alt="Platforms" src="https://img.shields.io/badge/platforms-Windows%20%7C%20Android-5AA9F0">
  <img alt="Tested on" src="https://img.shields.io/badge/tested%20on-Quest%203S-FFC83D">
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-GPL--2.0-lightgrey"></a>
</p>

<p align="center">
  <a href="#adb-tool">ADB Tool</a> &middot;
  <a href="#getting-started">Getting started</a> &middot;
  <a href="#compatibility">Compatibility</a> &middot;
  <a href="#troubleshooting">Troubleshooting</a> &middot;
  <a href="#building-from-source">Building</a>
</p>

---

## About

Simple Modding is a small, growing set of tools that make modding a Meta Quest less painful. Each tool aims to do one job with as few steps as possible. This is a pretty new repository, and more tools are coming soon.

---

## ADB Tool

Pair your Quest over Wi-Fi and manage it from your computer or your phone. Normally wireless pairing means copying an IP address and a port every time. Here you only type the **6-digit pairing code**. The app finds the headset on your network by itself, pairs, finds the connection port, and connects.

### Features

- **Code-only pairing.** No IP address, no port. (An "Advanced" option is there if your network blocks discovery and you need to type the address by hand.)
- **Reconnect without a code (Android).** A headset that has already paired with your phone can be reconnected in one tap. On Windows, the Devices page has Refresh and Disconnect all.
- **Devices page.** Every connected headset is shown with its picture (Quest 2, Quest 3, Quest 3S or Quest Pro), model, Android version, address and a connection status label.
- **Built-in terminal.** It opens right after pairing and gives you a shell on the headset. Type `help` to list the commands, and `help 2` for the next page. Anything that is not a built-in command runs directly on the headset.
- **Install tab.** Put an APK on the headset by dropping it in (Windows) or choosing it (Android). A zip that contains one APK works too. You can also search itch.io from inside the app, and a download is installed after you confirm it.
- **Several headsets at once.** Pick which one an install goes to.

### Downloads

Get the files from the [latest release](https://github.com/BlobRaccoon/SimpleModding/releases/latest).

| Platform | File | Notes |
| --- | --- | --- |
| Windows | `SimpleModdingADB-Setup-<version>.exe` | Installs the app with a Start menu entry. No admin rights needed. |
| Windows | `SimpleModdingADB.exe` | Runs without installing. Single file. |
| Android | `SimpleModdingADB-<version>.apk` | For your **phone**, Android 11 or newer. Probably does **not** work when run on a headset. |
| Quest | `SimpleModdingQuest-<version>.apk` | Runs **on the headset**. Opens Android Settings, which the Quest menu hides. See below. |

### Quest app (Android Settings)

The Quest menu hides the normal Android Settings. The Quest app opens it for you the same way Lightning Launcher does: it opens the info page of the Settings app, and the **Open** button on that page starts Android Settings. Sideload the APK onto the headset, then open **Simple Modding Settings** from **Unknown Sources** in your library.

### Platform differences

| | Windows | Android phone |
| --- | --- | --- |
| Code-only pairing | Yes | Yes |
| Reconnect to a paired headset in one tap | Use Refresh on the Devices page | Yes |
| Terminal | Yes | Yes |
| Install from a file | Drop or browse | Choose a file, or "Open with" from your Files app |
| Search itch.io | Yes | Yes |
| `push` and `pull` terminal commands | Yes | Not yet |
| Needs adb installed | No, it downloads Google's platform-tools by itself if it cannot find adb | No, adb is built into the app |

---

## Getting started

### 1. Turn on wireless debugging on the Quest

1. Put the headset on and open **Settings**.
2. Go to **System**, then **Developer**.
3. Switch on **Wireless debugging**.
4. Choose **Pair device with pairing code**. A 6-digit code appears. **Leave that screen open.**

Your Quest and your computer or phone must be on the **same Wi-Fi network**.

### 2. Pair

1. Open the ADB Tool.
2. Type the 6-digit code from the headset on the **Pair** tab.
3. Press **Pair and connect**.

When pairing finishes, the terminal opens by itself. The headset remembers your device, so next time you can reconnect without a code.

### 3. Install something (optional)

Open the **Install** tab, drop in or choose an APK, and confirm. Large games can take a while over Wi-Fi, so keep the screen on and stay connected until it says it is done.

### Terminal commands

| Command | What it does |
| --- | --- |
| `help [page]` | Lists the commands. `help 2` shows the second page. |
| `clear` | Clears the screen. |
| `exit` | Closes the terminal. |
| `install` | Windows: `install "<path>"` installs that file. Android: takes you to the Install tab. |
| `uninstall <package>` | Removes an app, for example `uninstall com.example.app`. |
| `apps` | Lists the apps you installed. |
| `battery` | Shows battery level and charging state. |
| `info` | Shows model, Android version and free storage. |
| `push` / `pull` | Copy files to or from the headset (Windows only for now). |
| anything else | Runs on the headset itself, for example `ls /sdcard`. |

---

## Compatibility

| Status | Headsets |
| --- | --- |
| **100% compatible** | Quest 3S (Panther), and probably Quest 3 (Eureka) |
| **Not guaranteed** | Quest 2 (Hollywood), Quest Pro (Seacliff) |
| **100% NOT compatible** | PC VR, PS VR, anything that is not a Quest |

### Tested on

Quest 3S (Panther). I would love to have more testers. If you try it on another headset, please open an issue and tell me how it went.

### Requirements

| | Windows | Android |
| --- | --- | --- |
| System | Windows 10 or 11 (64-bit) | Android 11 or newer |
| Network | Same Wi-Fi as the headset | Same Wi-Fi as the headset |
| Other | Nothing to install. The itch.io search uses Microsoft WebView2, which is already part of current Windows. | Allow installing apps from your browser or Files app the first time. |

---

## Troubleshooting

**It cannot find the pairing screen.**
Make sure the "Pair device with pairing code" screen is still open on the headset, and that both devices are on the same Wi-Fi. Some routers block devices from seeing each other (often called AP or client isolation, or a guest network). Try a normal network, or use the Advanced option and type the address shown on the pairing screen.

**Pairing fails.**
The code changes every time that screen opens. Type the one that is on screen right now.

**It paired but did not connect.**
Check that **Wireless debugging** is switched on, then reconnect. In the Advanced option you can also type the connection port shown on the Wireless debugging screen.

**"Device not found" or the headset shows as offline.**
Wireless debugging turns itself off in some situations, such as when the headset restarts or changes Wi-Fi. Switch it back on, then reconnect (Refresh on Windows, the reconnect button on Android).

**An install fails with an update or signature message.**
A copy of the app signed with a different key is already on the headset. Remove it first with `uninstall <package>`. This erases the app's data.

**An install fails because it is not built for Quest.**
The APK was made for a different kind of device or an older Android version. Look for a Quest build of the app.

**The Android app will not install over an older version.**
Builds are currently signed with a temporary key, so Android treats each one as a different app. Uninstall the old one first.

---

## Building from source

Releases are built by GitHub Actions, so you do not need to build anything yourself unless you want to change the code.

| Part | Where | Tools |
| --- | --- | --- |
| Windows app | `ADB Tool/Windows` | .NET 8 SDK. C# and WPF. Installer made with Inno Setup. |
| Android app | `ADB Tool/Android` | JDK 17 and Gradle. Kotlin and Jetpack Compose. |
| Quest app | `ADB Tool/Quest` | JDK 17 and Gradle. Kotlin and Jetpack Compose. |

```bash
# Windows (single self-contained exe)
dotnet publish "ADB Tool/Windows/SimpleModdingADB.csproj" -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -o out

# Android (debug-signed APK)
gradle -p "ADB Tool/Android" assembleRelease
```

To make a release, run the **Release ADB Tool** workflow from the Actions tab and type a version such as `0.1.1`. It builds the Windows and Android files and attaches them to one GitHub release. Running it again with the same version replaces that release.

---

## Credits and licenses

- This repository is under the [GNU General Public License v2](LICENSE).
- The Android app uses [libadb-android](https://github.com/MuntashirAkon/libadb-android) by Muntashir Al-Islam for the adb protocol, under the Apache License 2.0. Its notice is in `ADB Tool/Android/third_party`.
- The Windows app uses Google's platform-tools (adb) and Microsoft WebView2.
- Meta, Quest and Oculus are trademarks of their owners. This project is not affiliated with or endorsed by Meta.

---

## A note

Claude did not make all of this. I just made it push.

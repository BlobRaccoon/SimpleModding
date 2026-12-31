; Inno Setup script. The release workflow passes AppVersion, SourceDir and OutDir.
#ifndef AppVersion
  #define AppVersion "0.1.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\..\..\out"
#endif
#ifndef OutDir
  #define OutDir "..\..\..\installer"
#endif

[Setup]
AppId={{6F1B0C2E-8D4A-4B7B-9C55-3A2E7D9F1A01}
AppName=Simple Modding ADB Tool
AppVersion={#AppVersion}
AppPublisher=Simple Modding
DefaultDirName={autopf}\Simple Modding ADB Tool
DefaultGroupName=Simple Modding
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
UninstallDisplayIcon={app}\SimpleModdingADB.exe
UninstallDisplayName=Simple Modding ADB Tool
SetupIconFile=..\Assets\app.ico
OutputDir={#OutDir}
OutputBaseFilename=SimpleModdingADB-Setup-{#AppVersion}
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=yes

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Shortcuts:"

[Files]
Source: "{#SourceDir}\SimpleModdingADB.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\Simple Modding ADB Tool"; Filename: "{app}\SimpleModdingADB.exe"
Name: "{autodesktop}\Simple Modding ADB Tool"; Filename: "{app}\SimpleModdingADB.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\SimpleModdingADB.exe"; Description: "Open Simple Modding ADB Tool"; Flags: nowait postinstall skipifsilent

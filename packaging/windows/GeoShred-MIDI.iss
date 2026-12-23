#ifndef AppVersion
  #define AppVersion "1.1.0"
#endif
#ifndef RepoRoot
  #define RepoRoot "..\.."
#endif
#ifndef ExePath
  #define ExePath RepoRoot + "\dist\GeoShred-MIDI-v" + AppVersion + "-Windows-x64.exe"
#endif
#ifndef OutputDir
  #define OutputDir RepoRoot + "\dist_release"
#endif
#ifndef OutputBase
  #define OutputBase "GeoShred-MIDI-v" + AppVersion + "-Windows-x64-Setup"
#endif

[Setup]
AppId={{9B2E4D10-6A45-4A81-8C12-55B9D1E4F103}
AppName=GeoShred MIDI Windows Setup Assistant
AppVersion={#AppVersion}
AppPublisher=MayankSutradhar0305
AppPublisherURL=https://github.com/MayankSutradhar0305/GeoShred-MIDI
DefaultDirName={autopf}\GeoShred-MIDI
DefaultGroupName=GeoShred MIDI
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
OutputDir={#OutputDir}
OutputBaseFilename={#OutputBase}
SetupIconFile={#RepoRoot}\windows\geoshred.ico
UninstallDisplayIcon={app}\GeoShred-MIDI-Setup-Helper.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "Create a Desktop shortcut (recommended)"; GroupDescription: "Shortcuts:"

[Files]
Source: "{#ExePath}"; DestDir: "{app}"; DestName: "GeoShred-MIDI-Setup-Helper.exe"; Flags: ignoreversion

[Icons]
Name: "{group}\GeoShred MIDI Setup & MPE Tester"; Filename: "{app}\GeoShred-MIDI-Setup-Helper.exe"
Name: "{group}\Uninstall GeoShred MIDI Windows Assistant"; Filename: "{uninstallexe}"
Name: "{autodesktop}\GeoShred MIDI Setup Helper"; Filename: "{app}\GeoShred-MIDI-Setup-Helper.exe"; Tasks: desktopicon

[Run]
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""GeoShred MIDI Wi-Fi"""; Flags: runhidden; Check: IsAdminInstallMode
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""GeoShred MIDI Wi-Fi"" dir=in action=allow protocol=UDP localport=5004,5005,5353 profile=private,domain"; Flags: runhidden; Check: IsAdminInstallMode
Filename: "{app}\GeoShred-MIDI-Setup-Helper.exe"; Description: "Open GeoShred MIDI Setup & MPE Tester now"; Flags: nowait postinstall skipifsilent

[UninstallRun]
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""GeoShred MIDI Wi-Fi"""; Flags: runhidden; RunOnceId: "GeoShredFirewallCleanup"; Check: IsAdminInstallMode

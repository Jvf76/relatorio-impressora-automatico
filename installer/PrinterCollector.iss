#ifndef Version
#define Version "0.3.4"
#endif
#ifndef Payload
#error Payload must point to the published win-x64 directory
#endif
[Setup]
AppId={{DF837B5E-A6EE-4A43-B0AE-A70B03C57B6C}
AppName=Uai Relatórios de Impressoras
AppVersion={#Version}
AppPublisher=Uai Telecom
DefaultDirName={localappdata}\Programs\UaiRelatorios
DefaultGroupName=Uai Relatórios de Impressoras
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputBaseFilename=UaiRelatorios-Setup-{#Version}-Lab
OutputDir=..\artifacts
Compression=lzma2/fast
SolidCompression=no
WizardStyle=modern
SetupIconFile=..\collector\PrinterCollector\Assets\uai-telecom.ico
MinVersion=10.0.17763
LicenseFile=..\legal\webview2-license.txt
DisableProgramGroupPage=yes
CloseApplications=yes
RestartApplications=no
UninstallDisplayName=Uai Relatórios de Impressoras
UninstallDisplayIcon={app}\RelatorioImpressoras.exe
VersionInfoVersion={#Version}
[Languages]
Name: "brazilianportuguese"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
[Files]
Source: "{#Payload}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion
[Icons]
Name: "{group}\Uai Relatórios de Impressoras"; Filename: "{app}\RelatorioImpressoras.exe"; IconFilename: "{app}\RelatorioImpressoras.exe"; IconIndex: 0
[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "UaiRelatorios"; ValueData: """{app}\RelatorioImpressoras.exe"" --background"; Flags: uninsdeletevalue
[Run]
Filename: "{sys}\icacls.exe"; Parameters: """{app}\WebView2"" /grant *S-1-15-2-1:(OI)(CI)(RX) /T /Q"; Flags: runhidden waituntilterminated
Filename: "{app}\RelatorioImpressoras.exe"; Description: "Abrir Uai Relatórios"; Flags: postinstall nowait skipifsilent
[Code]
function InitializeUninstall(): Boolean;
var Code: Integer;
begin
  Result := False;
  if MsgBox('Saia do coletor pelo ícone próximo ao relógio. A desinstalação removerá a configuração do e-mail e os relatórios locais. Continuar?', mbConfirmation, MB_YESNO) <> IDYES then Exit;
  if not Exec(ExpandConstant('{app}\RelatorioImpressoras.exe'), '--remove-data', '', SW_HIDE, ewWaitUntilTerminated, Code) then Exit;
  Result := Code = 0;
end;

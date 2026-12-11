; Instalador de ZeroPlayer para Windows (Inno Setup 6.7.4 o posterior, por el estilo oscuro moderno).
; Tres pasos: bienvenida (con opciones), instalación (logo animado) y final (abrir la app).
; Instala para el usuario, sin pedir administrador. Las actualizaciones automáticas lo ejecutan con /SILENT:
; entonces no se ve ninguna página y la app se vuelve a abrir sola al terminar.
; GitHub Actions lo compila con:  ISCC /DMyAppVersion=1.5.0 /DSourceDir=<carpeta de la app> ZeroPlayer.iss

#ifndef MyAppVersion
  #define MyAppVersion "2.29.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\build\compose\binaries\main\app\ZeroPlayer"
#endif
#define MyAppName "ZeroPlayer"
#define MyAppExe "ZeroPlayer.exe"

[Setup]
AppId={{6F1C2B9E-6C0A-4F63-9F4E-2D6F2F0A7C11}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} {#MyAppVersion}
AppPublisher=firework Innovations
AppPublisherURL=https://github.com/Xito-Development/ZeroPlayer
AppSupportURL=https://github.com/Xito-Development/ZeroPlayer/issues
VersionInfoVersion={#MyAppVersion}
VersionInfoDescription={#MyAppName} Setup
VersionInfoCompany=firework Innovations
VersionInfoCopyright=© firework Innovations
VersionInfoProductName={#MyAppName}
VersionInfoProductVersion={#MyAppVersion}
; Firma digital "Xito Development" del instalador y del desinstalador (GitHub Actions pasa /DSignIt=1 y /Szp=…).
#ifdef SignIt
SignTool=zp
SignedUninstaller=yes
SignToolRetryCount=4
SignToolRetryDelay=3000
#endif
DefaultDirName={localappdata}\Programs\{#MyAppName}
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
DisableDirPage=yes
DisableReadyPage=yes
DisableWelcomePage=no
DisableFinishedPage=no
PrivilegesRequired=lowest
OutputDir=..\..
OutputBaseFilename=ZeroPlayer-Setup
SetupIconFile=icon.ico
UninstallDisplayIcon={app}\{#MyAppExe}
UninstallDisplayName={#MyAppName}
Compression=lzma2/ultra64
SolidCompression=yes
LZMAUseSeparateProcess=yes
; Comprime con los 4 núcleos del servidor (mismo tamaño casi, mucho más rápido)
LZMANumBlockThreads=4
; Estilo oscuro moderno (botones, casillas y barra de progreso oscuros), sin líneas y con la barra de título a juego.
WizardStyle=modern dark hidebevels includetitlebar
WizardBackColor=#101412
WizardSizePercent=120
WizardImageFile=
WizardSmallImageFile=small-100.bmp,small-200.bmp
CloseApplications=force
RestartApplications=no
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
ChangesAssociations=yes
SetupMutex=ZeroPlayerSetup
ShowLanguageDialog=no

[Languages]
Name: "es"; MessagesFile: "compiler:Languages\Spanish.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[Messages]
es.WizardInstalling=Instalando ZeroPlayer
es.InstallingLabel=Un momento, casi está…
es.ClickFinish=
en.WizardInstalling=Installing ZeroPlayer
en.InstallingLabel=Just a moment, almost there…
en.ClickFinish=

[CustomMessages]
es.Welcome=Bienvenido a ZeroPlayer
es.WelcomeUpdate=Actualizar ZeroPlayer
es.WelcomeText=Vídeos, música, TV en directo y YouTube, con el motor de VLC. Ligero, sin anuncios y se instala solo para tu usuario (no pide permisos de administrador).
es.WelcomeTextUpdate=Hay una versión nueva lista para instalar ({#MyAppVersion}). Tus ajustes, tu biblioteca y por dónde ibas en cada vídeo se mantienen.
es.OptDesktop=Crear un acceso directo en el escritorio
es.OptAssoc=Abrir vídeos y música con ZeroPlayer (aparece en «Abrir con»)
es.Folder=Carpeta:
es.Change=Cambiar…
es.ChooseFolder=Elige dónde instalar ZeroPlayer:
es.Install=Instalar
es.Update=Actualizar
es.Done=¡Listo! ZeroPlayer ya está instalado
es.DoneUpdate=¡Listo! ZeroPlayer está actualizado
es.DoneText=Lo encontrarás en el menú Inicio. La primera vez te ayuda a elegir el tema, el color y tus carpetas de vídeos y música.
es.OpenNow=Abrir ZeroPlayer ahora
en.Welcome=Welcome to ZeroPlayer
en.WelcomeUpdate=Update ZeroPlayer
en.WelcomeText=Videos, music, live TV and YouTube, powered by VLC. Lightweight, no ads, and installs just for you (no administrator rights needed).
en.WelcomeTextUpdate=A new version is ready to install ({#MyAppVersion}). Your settings, your library and where you left off in each video are kept.
en.OptDesktop=Create a desktop shortcut
en.OptAssoc=Open videos and music with ZeroPlayer (shows up in “Open with”)
en.Folder=Folder:
en.Change=Change…
en.ChooseFolder=Choose where to install ZeroPlayer:
en.Install=Install
en.Update=Update
en.Done=All set! ZeroPlayer is installed
en.DoneUpdate=All set! ZeroPlayer is up to date
en.DoneText=You'll find it in the Start menu. The first time, it helps you pick a theme, a color and your video and music folders.
en.OpenNow=Open ZeroPlayer now

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "frame*.bmp"; Flags: dontcopy
Source: "done.bmp"; Flags: dontcopy

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExe}"
Name: "{userdesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExe}"; Check: WantDesktop

[Registry]
; "Abrir con ZeroPlayer" para vídeos y música (lo mismo que hace la opción de la app).
Root: HKCU; Subkey: "Software\Classes\ZeroPlayer.media"; ValueType: string; ValueName: ""; ValueData: "ZeroPlayer"; Flags: uninsdeletekey; Check: WantAssoc
Root: HKCU; Subkey: "Software\Classes\ZeroPlayer.media\DefaultIcon"; ValueType: string; ValueName: ""; ValueData: """{app}\{#MyAppExe}"",0"; Check: WantAssoc
Root: HKCU; Subkey: "Software\Classes\ZeroPlayer.media\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\{#MyAppExe}"" ""%1"""; Check: WantAssoc
#define Assoc(Ext) 'Root: HKCU; Subkey: "Software\Classes\.' + Ext + '\OpenWithProgids"; ValueType: string; ValueName: "ZeroPlayer.media"; ValueData: ""; Flags: uninsdeletevalue; Check: WantAssoc'
{#Assoc("mp4")}
{#Assoc("mkv")}
{#Assoc("avi")}
{#Assoc("mov")}
{#Assoc("webm")}
{#Assoc("wmv")}
{#Assoc("m4v")}
{#Assoc("ts")}
{#Assoc("mp3")}
{#Assoc("flac")}
{#Assoc("m4a")}
{#Assoc("ogg")}
{#Assoc("opus")}
{#Assoc("wav")}
; La app guarda la misma opción en sus ajustes: así su bienvenida la muestra ya activada.
Root: HKCU; Subkey: "Software\JavaSoft\Prefs\dev\xito\zeroplayer"; ValueType: string; ValueName: "assoc"; ValueData: "true"; Check: WantAssoc

[UninstallDelete]
Type: files; Name: "{app}\app\zeroplayer.jsa"
Type: filesandordirs; Name: "{%USERPROFILE}\.zeroplayer"

[Run]
; Casilla en la página final. En las actualizaciones silenciosas también se ejecuta: la app se vuelve a abrir sola.
Filename: "{app}\{#MyAppExe}"; Description: "{cm:OpenNow}"; Flags: nowait postinstall

[Code]
const
  FRAMES = 16;
  ACCENT = $99D334;   { verde del logo (BGR) }

var
  Hero, WelcomeHero, DoneHero: TBitmapImage;
  LastFrame: Integer;
  DesktopCheck, AssocCheck: TNewCheckBox;
  FolderLabel: TNewStaticText;
  ChangeButton: TNewButton;

var
  UpdateKnown, UpdateValue: Boolean;

{ Ya instalado: es una actualización (se respetan las opciones que eligió la primera vez).
  Se mira una sola vez, antes de instalar (al terminar, la clave ya existe siempre). }
function IsUpdate: Boolean;
begin
  if not UpdateKnown then
  begin
    UpdateValue := RegKeyExists(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Uninstall\{6F1C2B9E-6C0A-4F63-9F4E-2D6F2F0A7C11}_is1');
    UpdateKnown := True;
  end;
  Result := UpdateValue;
end;

function InitializeSetup: Boolean;
begin
  IsUpdate;
  Result := True;
end;

function WantDesktop: Boolean;
begin
  if IsUpdate then Result := False
  else if DesktopCheck = nil then Result := True
  else Result := DesktopCheck.Checked;
end;

function WantAssoc: Boolean;
begin
  if IsUpdate then Result := False
  else if AssocCheck = nil then Result := True
  else Result := AssocCheck.Checked;
end;

function NewHero(Parent: TWinControl; FileName: String): TBitmapImage;
begin
  Result := TBitmapImage.Create(WizardForm);
  Result.Parent := Parent;
  Result.Left := 0;
  Result.Top := 0;
  Result.Width := Parent.ClientWidth;
  Result.Height := Parent.ClientWidth * 220 div 960;
  Result.Stretch := True;
  Result.BackColor := $121410;
  Result.Bitmap.LoadFromFile(ExpandConstant('{tmp}\' + FileName));
end;

procedure UpdateFolderLabel;
begin
  FolderLabel.Caption := CustomMessage('Folder') + ' ' + WizardForm.DirEdit.Text;
end;

procedure ChangeClick(Sender: TObject);
var
  Dir: String;
begin
  Dir := WizardForm.DirEdit.Text;
  if BrowseForFolder(CustomMessage('ChooseFolder'), Dir, True) then
  begin
    if CompareText(ExtractFileName(RemoveBackslashUnlessRoot(Dir)), '{#MyAppName}') <> 0 then
      Dir := AddBackslash(Dir) + '{#MyAppName}';
    WizardForm.DirEdit.Text := Dir;
    UpdateFolderLabel;
  end;
end;

procedure StyleTitle(L: TNewStaticText);
begin
  L.Font.Size := 17;
  L.Font.Style := [fsBold];
  L.AutoSize := False;
  L.WordWrap := True;
end;

procedure InitializeWizard;
var
  I, Y, W, Pad: Integer;
  Page: TNewNotebookPage;
begin
  for I := 0 to FRAMES - 1 do
    ExtractTemporaryFile(Format('frame%.2d.bmp', [I]));
  ExtractTemporaryFile('done.bmp');
  WizardForm.Font.Name := 'Segoe UI';
  Pad := ScaleX(28);

  { ---- Bienvenida: el logo arriba, texto y opciones ---- }
  Page := WizardForm.WelcomePage;
  WizardForm.WizardBitmapImage.Visible := False;
  WelcomeHero := NewHero(Page, 'frame00.bmp');
  W := Page.ClientWidth - 2 * Pad;
  Y := WelcomeHero.Top + WelcomeHero.Height + ScaleY(6);

  StyleTitle(WizardForm.WelcomeLabel1);
  WizardForm.WelcomeLabel1.SetBounds(Pad, Y, W, ScaleY(34));
  if IsUpdate then WizardForm.WelcomeLabel1.Caption := CustomMessage('WelcomeUpdate')
  else WizardForm.WelcomeLabel1.Caption := CustomMessage('Welcome');
  Y := Y + ScaleY(40);

  WizardForm.WelcomeLabel2.AutoSize := False;
  WizardForm.WelcomeLabel2.WordWrap := True;
  WizardForm.WelcomeLabel2.Font.Size := 10;
  WizardForm.WelcomeLabel2.SetBounds(Pad, Y, W, ScaleY(48));
  if IsUpdate then WizardForm.WelcomeLabel2.Caption := CustomMessage('WelcomeTextUpdate')
  else WizardForm.WelcomeLabel2.Caption := CustomMessage('WelcomeText');
  Y := Y + ScaleY(58);

  DesktopCheck := TNewCheckBox.Create(WizardForm);
  DesktopCheck.Parent := Page;
  DesktopCheck.SetBounds(Pad, Y, W, ScaleY(22));
  DesktopCheck.Caption := CustomMessage('OptDesktop');
  DesktopCheck.Checked := True;
  Y := Y + ScaleY(28);

  AssocCheck := TNewCheckBox.Create(WizardForm);
  AssocCheck.Parent := Page;
  AssocCheck.SetBounds(Pad, Y, W, ScaleY(22));
  AssocCheck.Caption := CustomMessage('OptAssoc');
  AssocCheck.Checked := True;
  Y := Y + ScaleY(36);

  ChangeButton := TNewButton.Create(WizardForm);
  ChangeButton.Parent := Page;
  ChangeButton.Caption := CustomMessage('Change');
  ChangeButton.SetBounds(Page.ClientWidth - Pad - ScaleX(96), Y - ScaleY(4), ScaleX(96), ScaleY(26));
  ChangeButton.OnClick := @ChangeClick;

  FolderLabel := TNewStaticText.Create(WizardForm);
  FolderLabel.Parent := Page;
  FolderLabel.AutoSize := False;
  FolderLabel.SetBounds(Pad, Y, W - ScaleX(106), ScaleY(20));
  FolderLabel.Font.Size := 8;
  UpdateFolderLabel;

  { En una actualización no se cambian las opciones ni la carpeta. }
  if IsUpdate then
  begin
    DesktopCheck.Visible := False;
    AssocCheck.Visible := False;
    ChangeButton.Visible := False;
    FolderLabel.Visible := False;
  end;

  { ---- Instalando: el logo que gira mientras avanza (sin el logo pequeño de la cabecera, que se repetía) ---- }
  WizardForm.WizardSmallBitmapImage.Visible := False;
  Hero := NewHero(WizardForm.InstallingPage, 'frame00.bmp');
  LastFrame := 0;
  WizardForm.StatusLabel.Top := Hero.Top + Hero.Height + ScaleY(14);
  WizardForm.FilenameLabel.Top := WizardForm.StatusLabel.Top + ScaleY(22);
  WizardForm.ProgressGauge.Top := WizardForm.FilenameLabel.Top + ScaleY(26);

  { ---- Final: el logo con un check y la casilla para abrir la app ---- }
  Page := WizardForm.FinishedPage;
  DoneHero := NewHero(Page, 'done.bmp');
  W := Page.ClientWidth - 2 * Pad;
  Y := DoneHero.Top + DoneHero.Height + ScaleY(6);
  StyleTitle(WizardForm.FinishedHeadingLabel);
  WizardForm.FinishedHeadingLabel.SetBounds(Pad, Y, W, ScaleY(34));
  if IsUpdate then WizardForm.FinishedHeadingLabel.Caption := CustomMessage('DoneUpdate')
  else WizardForm.FinishedHeadingLabel.Caption := CustomMessage('Done');
  Y := Y + ScaleY(40);
  WizardForm.FinishedLabel.AutoSize := False;
  WizardForm.FinishedLabel.WordWrap := True;
  WizardForm.FinishedLabel.Font.Size := 10;
  WizardForm.FinishedLabel.SetBounds(Pad, Y, W, ScaleY(48));
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if CurPageID = wpWelcome then
  begin
    if IsUpdate then WizardForm.NextButton.Caption := CustomMessage('Update')
    else WizardForm.NextButton.Caption := CustomMessage('Install');
  end;
  if CurPageID = wpFinished then
  begin
    { El texto de Inno ("Setup ha terminado de instalar…") se cambia por uno propio. }
    WizardForm.FinishedLabel.Caption := CustomMessage('DoneText');
    WizardForm.RunList.Left := WizardForm.FinishedLabel.Left - ScaleX(2);
    WizardForm.RunList.Width := WizardForm.FinishedLabel.Width;
    WizardForm.RunList.Top := WizardForm.FinishedLabel.Top + WizardForm.FinishedLabel.Height + ScaleY(14);
  end;
end;

procedure CurInstallProgressChanged(CurProgress, MaxProgress: Integer);
var
  F: Integer;
begin
  if MaxProgress <= 0 then Exit;
  F := (CurProgress * FRAMES * 4 div MaxProgress) mod FRAMES;
  if F <> LastFrame then
  begin
    LastFrame := F;
    Hero.Bitmap.LoadFromFile(ExpandConstant(Format('{tmp}\frame%.2d.bmp', [F])));
  end;
end;

procedure Unassoc(Ext: String);
begin
  RegDeleteValue(HKCU, 'Software\Classes\.' + Ext + '\OpenWithProgids', 'ZeroPlayer.media');
end;

{ Al desinstalar se quita también "Abrir con ZeroPlayer" (aunque lo activara la propia app). }
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep <> usPostUninstall then Exit;
  RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\ZeroPlayer.media');
  Unassoc('mp4'); Unassoc('mkv'); Unassoc('avi'); Unassoc('mov'); Unassoc('webm'); Unassoc('wmv'); Unassoc('m4v');
  Unassoc('ts'); Unassoc('mp3'); Unassoc('flac'); Unassoc('m4a'); Unassoc('ogg'); Unassoc('opus'); Unassoc('wav');
end;

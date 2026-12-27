param(
  [Parameter(Mandatory)][ValidateSet('legacy', 'new', 'canonical2719', 'backward')][string] $Case,
  [Parameter(Mandatory)][ValidateSet('first', 'second', 'third', 'fourth')][string] $Phase,
  [Parameter(Mandatory)][int] $ProcessId,
  [Parameter(Mandatory)][long] $WindowHandle,
  [Parameter(Mandatory)][string] $ProbeDirectory,
  [Parameter(Mandatory)][string] $EvidenceDirectory,
  [Parameter(Mandatory)][string] $SavedPath,
  [string] $LegacySourcePath = '',
  [string] $BackwardSourcePath = '',
  [string] $BackwardSourceSha256 = '',
  [string] $MsiProductVersion = '',
  [int] $CommandTimeoutSeconds = 60,
  [string] $FirstSavedSha256 = '',
  [switch] $VerifiedDistributionCanonicalAutoRecovery
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

if (-not $IsWindows -or $env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
    $env:RUNNER_OS -ne 'Windows' -or $env:RUNNER_ARCH -ne 'X64') {
  throw 'The installed save/reopen journey is restricted to a disposable GitHub-hosted Windows x64 runner.'
}
if ((Get-TimeZone).Id -cne 'Tokyo Standard Time') {
  throw "Expected runner time zone 'Tokyo Standard Time'; found '$((Get-TimeZone).Id)'."
}
$evidence = (Get-Item -LiteralPath $EvidenceDirectory).FullName
$probe = (Get-Item -LiteralPath $ProbeDirectory).FullName
$process = Get-Process -Id $ProcessId -ErrorAction Stop
$process.Refresh()
if ($process.HasExited -or -not $process.Path -or -not $process.Path.EndsWith('\microProject.exe', [StringComparison]::OrdinalIgnoreCase)) {
  throw 'The supplied window process is not a live microProject.exe process.'
}
# Keep the launch path: the process has exited by the time the evidence is written.
$executablePath = $process.Path
$children = @()
$dialog = $null
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.IO.Compression.FileSystem
. (Join-Path $PSScriptRoot 'legacy-mpo-controls.ps1')
. (Join-Path $PSScriptRoot 'installed-journey-expectations.ps1')

Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
using System.Drawing;
public static class LegacyMpoNativeDialog {
  public sealed class DialogInfo {
    public IntPtr Handle; public IntPtr Owner; public int OwnerPid; public int Pid;
    public bool Visible; public bool Enabled; public string Title; public string ClassName;
  }
  public sealed class ChildInfo { public IntPtr Handle; public IntPtr Parent; public string ClassName; public string ParentClass; public string Text; public int Id; public int ParentId; }
  private delegate bool EnumWindowsProc(IntPtr hwnd, IntPtr param);
  private const uint GW_OWNER=4;
  [DllImport("user32.dll")] private static extern bool EnumWindows(EnumWindowsProc callback, IntPtr param);
  [DllImport("user32.dll")] private static extern bool EnumChildWindows(IntPtr hwnd, EnumWindowsProc callback, IntPtr param);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern int GetClassName(IntPtr hwnd, StringBuilder name, int max);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern int GetWindowText(IntPtr hwnd, StringBuilder text, int max);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern IntPtr SendMessageTimeout(IntPtr hwnd, uint msg, IntPtr wParam, StringBuilder text, uint flags, uint timeout, out IntPtr result);
  [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint processId);
  [DllImport("user32.dll")] private static extern IntPtr GetWindow(IntPtr hwnd, uint command);
  [DllImport("user32.dll")] private static extern IntPtr GetParent(IntPtr hwnd);
  [DllImport("user32.dll")] private static extern bool IsWindowVisible(IntPtr hwnd);
  [DllImport("user32.dll")] private static extern bool IsWindowEnabled(IntPtr hwnd);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hwnd);
  [DllImport("user32.dll")] public static extern IntPtr SetFocus(IntPtr hwnd);
  [StructLayout(LayoutKind.Sequential)] private struct GUITHREADINFO { public int cbSize; public uint flags; public IntPtr active,focus,capture,menuOwner,moveSize,caret; public RECT caretRect; }
  [DllImport("user32.dll")] private static extern bool GetGUIThreadInfo(uint threadId, ref GUITHREADINFO info);
  [DllImport("user32.dll")] public static extern IntPtr GetDlgItem(IntPtr hwnd, int id);
  [DllImport("user32.dll")] public static extern int GetDlgCtrlID(IntPtr hwnd);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hwnd, out RECT rect);
  [DllImport("user32.dll")] private static extern bool GetClientRect(IntPtr hwnd, out RECT rect);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
  public static int WindowPid(IntPtr hwnd) { uint pid; GetWindowThreadProcessId(hwnd,out pid); return (int)pid; }
  public static IntPtr ForegroundFocus() { IntPtr foreground=GetForegroundWindow(); uint pid; uint tid=GetWindowThreadProcessId(foreground,out pid); var info=new GUITHREADINFO(); info.cbSize=Marshal.SizeOf(info); return GetGUIThreadInfo(tid,ref info)?info.focus:IntPtr.Zero; }
  public static Rectangle Bounds(IntPtr hwnd) { RECT r; return GetWindowRect(hwnd,out r)?Rectangle.FromLTRB(r.Left,r.Top,r.Right,r.Bottom):Rectangle.Empty; }
  [StructLayout(LayoutKind.Sequential)] private struct POINT { public int X,Y; }
  [DllImport("user32.dll")] private static extern IntPtr WindowFromPoint(POINT point);
  [DllImport("user32.dll")] private static extern bool IsChild(IntPtr parent, IntPtr child);
  public static bool ReadyForInput(IntPtr picker, IntPtr edit, int expectedPid) {
    return GetForegroundWindow()==picker && WindowPid(picker)==expectedPid &&
      WindowPid(edit)==expectedPid && IsChild(picker,edit) && IsWindowEnabled(picker) &&
      IsWindowVisible(edit) && IsWindowEnabled(edit);
  }
  public static void ActivateOwnedPicker(IntPtr picker, IntPtr owner, int expectedPid) {
    IntPtr foreground=GetForegroundWindow();
    if (foreground!=owner || WindowPid(owner)!=expectedPid || WindowPid(picker)!=expectedPid ||
        !IsWindowVisible(picker) || !IsWindowEnabled(picker)) return;
    SetForegroundWindow(picker);
    if (GetForegroundWindow()==picker) return;
    // The shell can take foreground back during initialization. Click only
    // the verified native caption, never a file entry or another window.
    Rectangle r=Bounds(picker);
    if (r.Width<160 || r.Height<80) return;
    var p=new POINT { X=r.Left+60, Y=r.Top+12 };
    if (GetForegroundWindow()!=owner || WindowFromPoint(p)!=picker ||
        !SetCursorPos(p.X,p.Y) || WindowFromPoint(p)!=picker ||
        GetForegroundWindow()!=owner) return;
    mouse_event(2,0,0,0,UIntPtr.Zero); mouse_event(4,0,0,0,UIntPtr.Zero);
  }
  public static bool TryClickPickerEdit(IntPtr picker, IntPtr edit, int expectedPid) {
    if (!ReadyForInput(picker,edit,expectedPid)) return false;
    Rectangle r=Bounds(edit);
    if (r.IsEmpty) return false;
    var p=new POINT { X=r.Left+r.Width/2, Y=r.Top+r.Height/2 };
    if (WindowFromPoint(p)!=edit || !SetCursorPos(p.X,p.Y) ||
        WindowFromPoint(p)!=edit || !ReadyForInput(picker,edit,expectedPid)) return false;
    mouse_event(2,0,0,0,UIntPtr.Zero); mouse_event(4,0,0,0,UIntPtr.Zero);
    return true;
  }
  public static void Click(IntPtr hwnd) { Rectangle r=Bounds(hwnd); if(r.IsEmpty) throw new InvalidOperationException("Control has no screen bounds"); SetCursorPos(r.Left+r.Width/2,r.Top+r.Height/2); mouse_event(2,0,0,0,UIntPtr.Zero); mouse_event(4,0,0,0,UIntPtr.Zero); }
  [DllImport("user32.dll")] private static extern bool SetCursorPos(int x,int y);
  [DllImport("user32.dll")] private static extern void mouse_event(uint flags,uint dx,uint dy,uint data,UIntPtr extra);
  public static List<DialogInfo> Dialogs(int targetPid) {
    var list=new List<DialogInfo>();
    EnumWindows((h,p)=>{ uint pid; GetWindowThreadProcessId(h,out pid); string cls=Class(h);
      if ((int)pid==targetPid && cls=="#32770") { IntPtr owner=GetWindow(h,GW_OWNER);
        list.Add(new DialogInfo { Handle=h, Owner=owner, OwnerPid=owner==IntPtr.Zero?0:WindowPid(owner), Pid=(int)pid,
          Visible=IsWindowVisible(h), Enabled=IsWindowEnabled(h), Title=Text(h), ClassName=cls }); }
      return true; },IntPtr.Zero); return list;
  }
  public static List<ChildInfo> Children(IntPtr root) {
    var list=new List<ChildInfo>(); EnumChildWindows(root,(h,p)=>{IntPtr parent=GetParent(h);list.Add(new ChildInfo{Handle=h,Parent=parent,ClassName=Class(h),ParentClass=Class(parent),Text=ControlText(h),Id=GetDlgCtrlID(h),ParentId=GetDlgCtrlID(parent)});return true;},IntPtr.Zero);return list;
  }
  private static string Class(IntPtr h) { var b=new StringBuilder(256); GetClassName(h,b,b.Capacity); return b.ToString(); }
  private static string Text(IntPtr h) { var b=new StringBuilder(1024); GetWindowText(h,b,b.Capacity); return b.ToString(); }
  private static string ControlText(IntPtr h) { var b=new StringBuilder(1024); IntPtr result; SendMessageTimeout(h, 0x000D, (IntPtr)b.Capacity, b, 2, 500, out result); return b.ToString(); }
}
'@

$script:steps = [System.Collections.Generic.List[object]]::new()
$script:softFailures = [System.Collections.Generic.List[string]]::new()
$script:shaRecords = [ordered]@{}
$script:extra = [ordered]@{}
$script:shaBaseline = $null
if ($Case -eq 'legacy' -and $Phase -eq 'second') {
  $script:shaBaseline = (Get-Content -LiteralPath (Join-Path $evidence 'journey-legacy-first.json') -Raw | ConvertFrom-Json).legacySha256.'before open'
}
$journeyName = "$Case-$Phase"

function Save-FailureEvidence([string] $Reason) {
  [ordered]@{
    reason = $Reason
    timestampUtc = [DateTime]::UtcNow.ToString('o')
    case = $Case
    phase = $Phase
    processId = $ProcessId
    windowHandle = ('0x{0:X}' -f $WindowHandle)
    processPath = $executablePath
    runnerTimeZone = (Get-TimeZone).Id
    chooser = $dialog
    controls = $children
    foregroundHandle = ('0x{0:X}' -f [LegacyMpoNativeDialog]::GetForegroundWindow().ToInt64())
  } | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $evidence "$journeyName-failure.json") -Encoding utf8
  try {
    # Only the application window is captured, never the desktop around it.
    $bounds = [LegacyMpoNativeDialog]::Bounds([IntPtr]::new($WindowHandle))
    if (-not $bounds.IsEmpty) {
      $bitmap = [System.Drawing.Bitmap]::new($bounds.Width, $bounds.Height)
      $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
      $graphics.CopyFromScreen($bounds.Location, [System.Drawing.Point]::Empty, $bounds.Size)
      $bitmap.Save((Join-Path $evidence "$journeyName-failure-window.png"), [System.Drawing.Imaging.ImageFormat]::Png)
      $graphics.Dispose(); $bitmap.Dispose()
    }
  } catch { $_ | Out-String | Set-Content -LiteralPath (Join-Path $evidence "$journeyName-screen-capture-error.txt") }
}

function Send-ProbeCommand {
  param([string[]] $Lines, [int] $TimeoutSeconds = $CommandTimeoutSeconds)
  $resultPath = Join-Path $probe 'result.json'
  Remove-Item -LiteralPath $resultPath -Force -ErrorAction SilentlyContinue
  $pending = Join-Path $probe 'command.pending'
  $Lines | Set-Content -LiteralPath $pending -Encoding utf8
  Move-Item -LiteralPath $pending -Destination (Join-Path $probe 'command.txt')
  $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
  while (-not (Test-Path -LiteralPath $resultPath)) {
    if ([DateTime]::UtcNow -ge $deadline) { throw "Probe command '$($Lines[0])' did not report within $TimeoutSeconds s." }
    if ((Get-Process -Id $ProcessId -ErrorAction SilentlyContinue).HasExited) { throw "Candidate JVM exited during probe command '$($Lines[0])'." }
    Start-Sleep -Milliseconds 150
  }
  # The probe already emits invariant civil timestamps. Keep them as JSON strings;
  # PowerShell's default ISO parsing recasts them as regional DateTime text.
  $result = Get-Content -LiteralPath $resultPath -Raw -Encoding utf8 | ConvertFrom-Json -DateKind String
  if ([int]$result.pid -ne $ProcessId) { throw "Probe result for '$($Lines[0])' came from unexpected PID $($result.pid)." }
  if ($null -ne $result.PSObject.Properties['error']) { throw "In-process probe failed during '$($Lines[0])': $($result.error)" }
  return $result
}

function Get-TaskRow($Snapshot, [string] $Name) {
  return @($Snapshot.rows | Where-Object { $_.name -ceq $Name }) | Select-Object -First 1
}

function Wait-Snapshot {
  param([scriptblock] $Predicate, [int] $TimeoutSeconds = 25)
  $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
  do {
    $snapshot = Send-ProbeCommand @('snapshot')
    $matched = $false
    try { $matched = [bool](& $Predicate $snapshot) } catch { $matched = $false }
    if ($matched) { return $snapshot }
    Start-Sleep -Milliseconds 400
  } while ([DateTime]::UtcNow -lt $deadline)
  return $snapshot
}

# Compares a fixed expected value with what the application displayed. A
# mismatch fails the journey at once; a value not fixed yet is reported and
# fails it at the end, so one run can still show every observation.
function Add-Check {
  param([string] $Step, $Expected, $Observed)
  $observedText = if ($null -eq $Observed) { '' } else { [string]$Observed }
  if ($null -eq $Expected) {
    $script:steps.Add([ordered]@{ step = $Step; expected = $null; observed = $observedText; passed = $false; note = 'expected value is not fixed' })
    $script:softFailures.Add("$Step : no fixed expectation (observed '$observedText')")
    return
  }
  $passed = ([string]$Expected -ceq $observedText)
  $script:steps.Add([ordered]@{ step = $Step; expected = [string]$Expected; observed = $observedText; passed = $passed })
  if (-not $passed) { throw "Step '$Step' mismatch: expected '$Expected', observed '$observedText'." }
}

function Add-Fact([string] $Step, $Value) {
  $script:steps.Add([ordered]@{ step = $Step; observed = $Value; passed = $true })
}

function Add-ShaRecord([string] $Stage) {
  if (-not $LegacySourcePath) { return }
  $hash = (Get-FileHash -LiteralPath $LegacySourcePath -Algorithm SHA256).Hash
  $script:shaRecords[$Stage] = $hash
  $first = if ($script:shaBaseline) { $script:shaBaseline } else { $script:shaRecords.Values | Select-Object -First 1 }
  Add-Check "legacy original SHA-256 $Stage" $first $hash
}

function Invoke-NativeFilePicker {
  param([string] $Path, [string] $Purpose)
  $script:dialog = $null
  $deadline = [DateTime]::UtcNow.AddSeconds(40)
  while ([DateTime]::UtcNow -lt $deadline) {
    $owned = @([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Visible -and $_.Enabled -and $_.Owner -ne [IntPtr]::Zero -and $_.OwnerPid -eq $ProcessId })
    if ($owned.Count -gt 1) { throw "Expected one owned native dialog for '$Purpose'; found $($owned.Count)." }
    if ($owned.Count -eq 1) { $script:dialog = $owned[0]; break }
    if ((Get-Process -Id $ProcessId -ErrorAction SilentlyContinue).HasExited) { throw "Candidate JVM exited before the '$Purpose' dialog appeared." }
    Start-Sleep -Milliseconds 100
  }
  if ($null -eq $script:dialog) { throw "'$Purpose' did not produce one owned, visible native dialog before the deadline." }
  $picker = $script:dialog
  $script:children = @([LegacyMpoNativeDialog]::Children($picker.Handle))
  $edits = @(Select-LegacyFilenameEdit $script:children)
  if ($edits.Count -ne 1) { throw "Expected one native filename edit (ID 0x480 or ComboBoxEx32 ID 0x47c); found $($edits.Count)." }
  $edit = $edits[0]
  [void][LegacyMpoNativeDialog]::SetForegroundWindow($picker.Handle)
  $foregroundDeadline = [DateTime]::UtcNow.AddSeconds(5)
  while ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle -and [DateTime]::UtcNow -lt $foregroundDeadline) {
    [LegacyMpoNativeDialog]::ActivateOwnedPicker($picker.Handle, $picker.Owner, $ProcessId)
    Start-Sleep -Milliseconds 100
  }
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle) { throw "The owned '$Purpose' dialog did not become foreground." }
  $focusDeadline = [DateTime]::UtcNow.AddSeconds(5)
  $clicked = $false
  $stable = 0
  do {
    # Revalidate the exact chooser and the exact control marker during
    # initialization, before any click or keystroke. Never adopt replacements.
    $dialogs = @([LegacyMpoNativeDialog]::Dialogs($ProcessId))
    $script:extra["native picker $Purpose dialogs"] = @($dialogs | ForEach-Object {
      [ordered]@{ handle = $_.Handle.ToInt64(); owner = $_.Owner.ToInt64()
        visible = $_.Visible; enabled = $_.Enabled; title = $_.Title }
    })
    $matching = @($dialogs | Where-Object {
      $_.Handle -eq $picker.Handle -and $_.Owner -eq $picker.Owner -and $_.OwnerPid -eq $ProcessId
    })
    $others = @($dialogs | Where-Object { $_.Handle -ne $picker.Handle -and $_.Visible })
    if ($matching.Count -ne 1 -or $others.Count -gt 0) {
      throw "The '$Purpose' chooser identity changed or another visible native dialog appeared; refusing input."
    }
    $script:children = @([LegacyMpoNativeDialog]::Children($picker.Handle))
    $confirmed = @(Select-LegacyFilenameEdit $script:children)
    # Windows can return foreground to the owning frame while the native
    # chooser initializes. Reacquire only from that verified same-process
    # owner; never activate or send input over an unrelated foreground window.
    $foreground = [LegacyMpoNativeDialog]::GetForegroundWindow()
    if ($foreground -eq $picker.Owner -and
        [LegacyMpoNativeDialog]::WindowPid($foreground) -eq $ProcessId -and
        [LegacyMpoNativeDialog]::WindowPid($picker.Handle) -eq $ProcessId) {
      [LegacyMpoNativeDialog]::ActivateOwnedPicker($picker.Handle, $picker.Owner, $ProcessId)
    }
    $ready = $matching[0].Visible -and $matching[0].Enabled -and $confirmed.Count -eq 1 -and
      $confirmed[0].Handle -eq $edit.Handle -and $confirmed[0].Parent -eq $edit.Parent -and
      [LegacyMpoNativeDialog]::ReadyForInput($picker.Handle, $edit.Handle, $ProcessId)
    if (-not $ready) {
      $stable = 0
      Start-Sleep -Milliseconds 75
      continue
    }
    $stable++
    if ($stable -lt 2) { Start-Sleep -Milliseconds 75; continue }
    if ([LegacyMpoNativeDialog]::ForegroundFocus() -eq $edit.Handle) { break }
    if (-not $clicked) {
      $clicked = [LegacyMpoNativeDialog]::TryClickPickerEdit($picker.Handle, $edit.Handle, $ProcessId)
    }
    Start-Sleep -Milliseconds 50
  } while ([DateTime]::UtcNow -lt $focusDeadline)
  $requireFilenameFocus = {
    $actualFocus = [LegacyMpoNativeDialog]::ForegroundFocus()
    if (-not [LegacyMpoNativeDialog]::ReadyForInput($picker.Handle, $edit.Handle, $ProcessId) -or $actualFocus -ne $edit.Handle) {
      throw ("'{0}' filename field did not retain focus; expected={1}, actual={2}, clickSent={3}." -f $Purpose,$edit.Handle,$actualFocus,$clicked)
    }
  }
  if ($stable -lt 2) {
    $foreground = [LegacyMpoNativeDialog]::GetForegroundWindow()
    throw "The '$Purpose' chooser and filename marker did not stabilize; refusing input. foreground=$foreground picker=$($picker.Handle) owner=$($picker.Owner)"
  }
  & $requireFilenameFocus
  Set-Clipboard -Value $Path
  & $requireFilenameFocus
  [System.Windows.Forms.SendKeys]::SendWait('^a')
  & $requireFilenameFocus
  [System.Windows.Forms.SendKeys]::SendWait('^v')
  $entered = $null
  $pasteDeadline = [DateTime]::UtcNow.AddSeconds(5)
  while ([DateTime]::UtcNow -lt $pasteDeadline) {
    $entered = [LegacyMpoNativeDialog]::Children($picker.Handle) | Where-Object { $_.Handle -eq $edit.Handle } | Select-Object -First 1
    if ($null -ne $entered -and ($entered.Text -eq $Path -or $entered.Text -eq [IO.Path]::GetFileName($Path))) { break }
    Start-Sleep -Milliseconds 100
  }
  if ($null -eq $entered -or ($entered.Text -ne $Path -and $entered.Text -ne [IO.Path]::GetFileName($Path))) {
    $observedFieldText = if ($null -eq $entered) { '<missing>' } else { $entered.Text }
    throw "Keyboard paste did not populate the verified filename field; observed '$observedFieldText'."
  }
  & $requireFilenameFocus
  [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
  $pickerDeadline = [DateTime]::UtcNow.AddSeconds(15)
  while ([DateTime]::UtcNow -lt $pickerDeadline) {
    $stillOpen = @([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Handle -eq $picker.Handle -and $_.Visible -and $_.Enabled })
    if ($stillOpen.Count -eq 0) { break }
    Start-Sleep -Milliseconds 100
  }
  if (@([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Handle -eq $picker.Handle -and $_.Visible }).Count -ne 0) {
    throw "Native '$Purpose' dialog remained visible after physical filename paste and Enter."
  }
  $script:steps.Add([ordered]@{ step = "native dialog: $Purpose"; observed = "title '$($picker.Title)', path '$Path'"; passed = $true })
}

function Wait-SavedMpo {
  param([string] $Path, [int] $TimeoutSeconds = 40)
  $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
  $lastError = 'file was not created'
  $lastLength = -1
  while ([DateTime]::UtcNow -lt $deadline) {
    if (Test-Path -LiteralPath $Path -PathType Leaf) {
      $length = (Get-Item -LiteralPath $Path).Length
      if ($length -gt 0 -and $length -eq $lastLength) {
        try { return Read-MpoMeta $Path } catch { $lastError = $_.Exception.Message }
      }
      $lastLength = $length
    }
    Start-Sleep -Milliseconds 500
  }
  throw "Save As did not publish a readable MPO at $Path ($lastError)."
}

function Save-ProbeFiles {
  foreach ($file in Get-ChildItem -LiteralPath $probe -File -ErrorAction SilentlyContinue |
      Where-Object { $_.Name -in @('ready.json', 'result.json') -or $_.Name -like 'dump-*.txt' }) {
    Copy-Item -LiteralPath $file.FullName -Destination (Join-Path $evidence "$journeyName-probe-$($file.Name)") -Force
  }
}

function Test-PendingFailures {
  if ($script:softFailures.Count -gt 0) { throw ("Expected values are not fixed yet:`n" + ($script:softFailures -join "`n")) }
}

function Test-BackwardArchive([string] $Path, [string] $Stage, [string] $FinishDay) {
  $archive = [IO.Compression.ZipFile]::OpenRead($Path)
  try {
    $entry = $archive.GetEntry('content.xml')
    if ($null -eq $entry) { throw 'Backward MPO missing content.xml.' }
    $settings = [Xml.XmlReaderSettings]::new()
    $settings.DtdProcessing = [Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $stream = $entry.Open()
    $reader = [Xml.XmlReader]::Create($stream, $settings)
    try {
      $doc = [Xml.XmlDocument]::new()
      $doc.XmlResolver = $null
      $doc.Load($reader)
    } finally { $reader.Dispose(); $stream.Dispose() }
    $project = $doc.DocumentElement
    Add-Check "$Stage format: backward" '0' ($project.SelectSingleNode("*[local-name()='ScheduleFromStart']").InnerText)
    Add-Check "$Stage format: start" '2030-06-17T08:00:00' ($project.SelectSingleNode("*[local-name()='StartDate']").InnerText)
    Add-Check "$Stage format: anchor (not roll-up)" "${FinishDay}T17:00:00" ($project.SelectSingleNode("*[local-name()='FinishDate']").InnerText)
    $names = @('Backward QA T1', 'Backward QA T2', 'Backward QA T3')
    $days = @('2030-06-17', '2030-06-24', '2030-07-01')
    for ($i = 0; $i -lt $names.Count; $i++) {
      $name = $names[$i]
      $task = @($project.SelectNodes("*[local-name()='Tasks']/*[local-name()='Task'][*[local-name()='Name']='$name']"))
      Add-Check "$Stage format: unique $name" '1' $task.Count
      Add-Check "$Stage format: $name start" "$($days[$i])T08:00:00" ($task[0].SelectSingleNode("*[local-name()='Start']").InnerText)
      Add-Check "$Stage format: $name finish" "$($days[$i])T10:00:00" ($task[0].SelectSingleNode("*[local-name()='Finish']").InnerText)
    }
  } finally { $archive.Dispose() }
}

function Test-BackwardVisible($Info, $Sheet, [string] $Path, [string] $Stage,
    [ValidateSet('2030-07-31', '2030-08-07')][string] $FinishDay = '2030-07-31') {
  Add-Check "$Stage Project Information bound path" ([IO.Path]::GetFullPath($Path)) ([IO.Path]::GetFullPath($Info.boundPath))
  Add-Check "$Stage Project Information document name" 'Backward Anchor QA' $Info.projectName
  Add-Check "$Stage Project Information visible direction" 'backward' $Info.forwardSelected
  Add-Check "$Stage model direction" 'backward' $Info.modelDirection
  Add-Check "$Stage Project Information visible start day" '2030-06-17' $Info.startDay
  Add-Fact "$Stage Project Information displayed text" "'$($Info.startText)' -> '$($Info.finishText)'"
  Add-Check "$Stage Project Information visible finish day" $FinishDay $Info.finishDay
  Add-Check "$Stage Project Information start editor value" '2030-06-17T08:00:00' $Info.startEditorValue
  Add-Check "$Stage Project Information editable finish value" "${FinishDay}T17:00:00" $Info.finishEditorValue
  $names = @('Backward QA T1', 'Backward QA T2', 'Backward QA T3')
  $days = @('2030-06-17', '2030-06-24', '2030-07-01')
  for ($i = 0; $i -lt $names.Count; $i++) {
    $name = $names[$i]
    $row = Get-TaskRow $Sheet $name
    Add-Check "$Stage task table: $name start" $days[$i] $row.startDate
    Add-Check "$Stage task table: $name finish" $days[$i] $row.finishDate
    $task = @($Info.schedule | Where-Object { $_.name -ceq $name })
    Add-Check "$Stage mapped schedule: unique $name" '1' $task.Count
    Add-Check "$Stage mapped schedule: $name start" "$($days[$i])T08:00:00" $task[0].start
    Add-Check "$Stage mapped schedule: $name finish" "$($days[$i])T10:00:00" $task[0].finish
  }
  $gantt = Send-ProbeCommand @('dependencies') 60
  Test-GanttDependency $gantt "$Stage backward plan," 'Backward QA T2' 'Backward QA T1' 'FS' '0'
}

function Read-BackwardStage([string] $Path, [string] $Stage, [string] $FinishDay) {
  $info = Send-ProbeCommand @('backward-info') 90
  $sheet = Send-ProbeCommand @('await-rows', 'Backward QA T1', 'Backward QA T2', 'Backward QA T3') 90
  Test-BackwardVisible $info $sheet $Path $Stage $FinishDay
  Add-BackwardHash $Stage
  return $info
}

# Runs the installed application's standard XML serializer on the open document, not the
# Save As dialog. microProject writes the calculated finish into this header, unlike the
# MPO header that Test-BackwardArchive reads.
function Test-BackwardStandardMspdi([string] $Path) {
  $standard = Send-ProbeCommand @('backward-standard-mspdi') 90
  $sheet = Send-ProbeCommand @('await-rows', 'Backward QA T1', 'Backward QA T2', 'Backward QA T3') 90
  Test-BackwardVisible $standard $sheet $Path 'standard MSPDI source document' '2030-08-07'
  $xmlPath = Join-Path $evidence 'backward-standard-mspdi.xml'
  [IO.File]::WriteAllBytes($xmlPath, [Convert]::FromBase64String($standard.standardMspdiBase64))
  $settings = [Xml.XmlReaderSettings]::new()
  $settings.DtdProcessing = [Xml.DtdProcessing]::Prohibit
  $settings.XmlResolver = $null
  $reader = [Xml.XmlReader]::Create($xmlPath, $settings)
  try {
    $doc = [Xml.XmlDocument]::new()
    $doc.XmlResolver = $null
    $doc.Load($reader)
  } finally { $reader.Dispose() }
  $ns = [Xml.XmlNamespaceManager]::new($doc.NameTable)
  $ns.AddNamespace('m', 'http://schemas.microsoft.com/project')
  foreach ($field in @('FinishDate', 'ScheduleFromStart')) {
    Add-Check "standard MSPDI has one $field header" '1' $doc.SelectNodes("/m:Project/m:$field", $ns).Count
  }
  Add-Check 'standard MSPDI calculated finish' $BackwardCalculatedFinish $doc.SelectSingleNode('/m:Project/m:FinishDate', $ns).InnerText
  Add-Check 'standard MSPDI backward flag' '0' $doc.SelectSingleNode('/m:Project/m:ScheduleFromStart', $ns).InnerText
  Add-BackwardHash 'after standard MSPDI export'
  Add-Check 'saved MPO unchanged after standard MSPDI export' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
}

function Test-BackwardDirectionChange([string] $Path) {
  $toggle = Send-ProbeCommand @('backward-toggle-direction') 90
  Add-Check 'direction change bound document' ([IO.Path]::GetFullPath($Path)) ([IO.Path]::GetFullPath($toggle.boundPath))
  Add-Check 'direction checkbox after physical click' 'forward' $toggle.afterClick
  Add-Check 'direction change accepted with actual OK result' '0' $toggle.dialogResult
  Add-Check 'model direction after physical OK' 'forward' $toggle.afterOk
  $forward = Send-ProbeCommand @('backward-info') 90
  $sheet = Send-ProbeCommand @('await-rows', 'Backward QA T1', 'Backward QA T2', 'Backward QA T3') 90
  Add-Check 'forward plan: visible direction when opened again' 'forward' $forward.forwardSelected
  Add-Check 'forward plan: model direction when opened again' 'forward' $forward.modelDirection
  Add-Check 'forward plan: start' '2030-06-17T08:00:00' $forward.startEditorValue
  foreach ($expected in $BackwardForwardPlan) {
    $name = $expected.name
    $task = @($forward.schedule | Where-Object { $_.name -ceq $name })
    Add-Check "forward plan: unique $name" '1' $task.Count
    Add-Check "forward plan: $name keeps its constraint" 'SNLT' $task[0].constraintKind
    Add-Check "forward plan: $name keeps its constraint date" $expected.constraintDate $task[0].constraintDate
    Add-Check "forward plan: $name start" $expected.start $task[0].start
    Add-Check "forward plan: $name finish" $expected.finish $task[0].finish
    $row = Get-TaskRow $sheet $name
    Add-Check "forward plan: $name visible start" '2030-06-17' $row.startDate
    Add-Check "forward plan: $name visible finish" '2030-06-17' $row.finishDate
  }
  # Saving the forward plan to its own file lets the window close normally and leaves both backward files alone.
  $forwardCopy = Join-Path (Split-Path -Parent $SavedPath) 'backward-to-forward-copy.mpo'
  if (Test-Path -LiteralPath $forwardCopy) { throw 'The forward plan Save As target is not fresh.' }
  $null = Send-ProbeCommand @('backstage', 'saveAs', 'RibbonSaveProjectAs')
  Invoke-NativeFilePicker -Path $forwardCopy -Purpose 'Save As forward plan'
  Add-Check 'forward plan copy format version' $ExpectedSavedMpoFormatVersion (Wait-SavedMpo $forwardCopy).formatVersion
  Add-BackwardHash 'after direction change and separate Save As'
  Add-Check 'saved backward MPO unchanged after direction change' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
}

function Add-BackwardHash([string] $Stage) {
  $hash = (Get-FileHash -LiteralPath $BackwardSourcePath -Algorithm SHA256).Hash
  $script:shaRecords[$Stage] = $hash
  Add-Check "backward original SHA-256 $Stage" $BackwardSourceSha256 $hash
}

function Stop-ApplicationWindow {
  $closing = Get-Process -Id $ProcessId -ErrorAction Stop
  $null = $closing.Handle
  $requested = $closing.CloseMainWindow()
  $exited = $closing.WaitForExit(45000)
  if (-not $exited) {
    try { $null = Send-ProbeCommand @('dump', 'exit-blocked') 15 } catch { }
    throw 'The application did not exit after its main window was closed.'
  }
  Assert-JourneyNormalExit $requested $closing.ExitCode
  $script:steps.Add([ordered]@{
    step = 'application exit by closing the main window'
    observed = "CloseMainWindow=$requested; PID $ProcessId exited with code $($closing.ExitCode)"
    passed = $true
  })
  $script:extra['exitCode'] = $closing.ExitCode
  $closing.Dispose()
}

function Test-LegacyChecksAfterEdit($Snapshot, [string] $Stage) {
  $predecessor = Get-TaskRow $Snapshot $LegacyPredecessor
  $successor = Get-TaskRow $Snapshot $LegacySuccessor
  $ganttTask = Get-TaskRow $Snapshot $LegacyGanttTask
  Add-Check "$Stage task sheet: Predecessor start" $LegacyExpected.openedPredecessorStart $predecessor.startDate
  Add-Check "$Stage task sheet: Predecessor duration" $LegacyExpected.editedDurationDisplayed $predecessor.duration
  Add-Check "$Stage task sheet: Predecessor finish" $LegacyExpected.editedPredecessorFinish $predecessor.finishDate
  Add-Check "$Stage task sheet: Successor start" $LegacyExpected.editedSuccessorStart $successor.startDate
  Add-Check "$Stage task sheet: Gantt-linked task start" $LegacyExpected.ganttTaskStart $ganttTask.startDate
  Add-Check "$Stage task sheet: Gantt-linked task predecessors" $LegacyExpected.ganttTaskPredecessorsDisplayed $ganttTask.predecessors
}

function Test-GanttDependency($Dependencies, [string] $Stage, [string] $Task, [string] $Predecessor, $Kind, $Lag) {
  $row = @($Dependencies.tasks | Where-Object { $_.name -ceq $Task }) | Select-Object -First 1
  $links = if ($null -eq $row) { @() } else { @($row.predecessors) }
  Add-Check "$Stage Gantt: dependency count of $Task" '1' $links.Count
  if ($links.Count -eq 1) {
    Add-Check "$Stage Gantt: predecessor of $Task" $Predecessor $links[0].predecessor
    Add-Check "$Stage Gantt: dependency kind" $Kind $links[0].kind
    Add-Check "$Stage Gantt: dependency lag" $Lag $links[0].lag
  }
  $script:extra["$Stage-gantt-tasks"] = $Dependencies.tasks
}

function Test-Ccpm($Ccpm, [string] $Stage, $ExpectedTasks, $ExpectedBuffer) {
  Add-Check "$Stage CCPM: critical chain task count" $ExpectedTasks $Ccpm.criticalChainTasks
  Add-Check "$Stage CCPM: recommended project buffer" $ExpectedBuffer $Ccpm.recommendedProjectBuffer
  Add-Fact "$Stage CCPM: dialog status text" $Ccpm.status
}

try {
  if ([LegacyMpoNativeDialog]::WindowPid([IntPtr]::new($WindowHandle)) -ne $ProcessId) {
    throw 'The supplied window handle does not belong to the supplied microProject process.'
  }
  $readyPath = Join-Path $probe 'ready.json'
  $readyDeadline = [DateTime]::UtcNow.AddSeconds(20)
  while (-not (Test-Path -LiteralPath $readyPath) -and [DateTime]::UtcNow -lt $readyDeadline) {
    if ((Get-Process -Id $ProcessId -ErrorAction SilentlyContinue).HasExited) { throw 'Candidate JVM exited before its GUI probe became ready.' }
    Start-Sleep -Milliseconds 100
  }
  if (-not (Test-Path -LiteralPath $readyPath)) { throw 'Installed JVM did not load the test-only accessibility probe.' }
  $ready = Get-Content -LiteralPath $readyPath -Raw | ConvertFrom-Json
  if ([int]$ready.pid -ne $ProcessId) { throw "Probe belongs to PID $($ready.pid), expected the owned window process $ProcessId." }
  if ($ready.zoneId -cne 'Asia/Tokyo') { throw "Installed JVM default zone must be Asia/Tokyo; found '$($ready.zoneId)'." }
  Add-Fact 'target JVM' "PID $ProcessId, zone $($ready.zoneId), Windows zone $((Get-TimeZone).Id), $($process.Path)"

  if ($Phase -ne 'first') {
    # The preceding process's successful Save As is the baseline, never what we find at restart.
    $observed = Get-JourneySavedDigest -Path $SavedPath -FirstSavedSha256 $FirstSavedSha256
    Add-Check 'saved MPO SHA-256 before reopen' $FirstSavedSha256 $observed
  }

  if ($Case -eq 'canonical2719') {
    if (-not $VerifiedDistributionCanonicalAutoRecovery -and $env:MP_QA_2719_FULL -cne '1') {
      throw 'Canonical QA route must be opted into.'
    }
    . (Join-Path $PSScriptRoot 'canonical-2719-journey.ps1')
    Invoke-Canonical2719
  } elseif ($Case -eq 'backward') {
    if (-not $BackwardSourcePath -or $BackwardSourceSha256 -cnotmatch '\A[0-9A-F]{64}\z' -or
        [IO.Path]::GetFullPath($BackwardSourcePath) -ieq [IO.Path]::GetFullPath($SavedPath)) {
      throw 'The backward journey requires a pinned isolated original and a distinct Save As path.'
    }
    Add-BackwardHash 'before open'
    $openPath = if ($Phase -eq 'first') { $BackwardSourcePath } else { $SavedPath }
    $expectedAnchor = if ($Phase -eq 'first') { '2030-07-31' } else { '2030-08-07' }
    Test-BackwardArchive $openPath "$Phase before open" $expectedAnchor
    $null = Send-ProbeCommand @('welcome', 'open')
    Invoke-NativeFilePicker -Path $openPath -Purpose "Open backward plan ($Phase)"
    $sheet = Send-ProbeCommand @('await-rows', 'Backward QA T1', 'Backward QA T2', 'Backward QA T3') 90
    $info = Send-ProbeCommand @('backward-info') 90
    Test-BackwardVisible $info $sheet $openPath "$Phase after open" $expectedAnchor
    Add-BackwardHash 'after open'

    if ($Phase -eq 'first') {
      $edit = Send-ProbeCommand @('backward-edit-finish', '8/7/30') 90
      Add-Fact 'finish edit before typing' ($edit.editBefore | ConvertTo-Json -Compress)
      Add-Fact 'finish edit after typing' ($edit.editTyped | ConvertTo-Json -Compress)
      Add-Fact 'finish edit after physical Tab' ($edit.editAfterTab | ConvertTo-Json -Compress)
      Add-Fact 'finish edit after physical OK' ($edit.editAfterOk | ConvertTo-Json -Compress)
      Add-Check 'finish physically typed' '8/7/30' $edit.typedFinish
      Add-Check 'Project Information accepted with actual OK result' 0 $edit.editAfterOk.dialogResult
      Add-Check 'Tab finish editor vs independent expectation' '2030-08-07T17:00:00' $edit.editAfterTab.editorDate
      Add-Check 'Tab finish model vs independent expectation' '2030-08-07T17:00:00' $edit.editAfterTab.boundModelFinish
      Add-Check 'OK finish model vs independent expectation' '2030-08-07T17:00:00' $edit.editAfterOk.boundModelFinish
      $null = Read-BackwardStage $openPath 'after finish edit' '2030-08-07'
      $null = Send-ProbeCommand @('backward-history', 'undo')
      $null = Read-BackwardStage $openPath 'after Undo finish edit' '2030-07-31'
      $null = Send-ProbeCommand @('backward-history', 'redo')
      $previous = Read-BackwardStage $openPath 'after Redo finish edit' '2030-08-07'
      for ($recalc = 1; $recalc -le 2; $recalc++) {
        $recalcInput = Send-ProbeCommand @('backward-recalculate')
        Add-Check "recalculate $recalc ribbon command" 'RibbonRecalculate' $recalcInput.command
        Add-Fact "recalculate $recalc physical route" $recalcInput.route
        $current = Read-BackwardStage $openPath "after Recalculate $recalc" '2030-08-07'
        Add-Fact "recalculate $recalc scheduler state" "$($previous.calculationState) -> $($current.calculationState)"
        Add-Check "recalculate $recalc actually ran the scheduler" $true ([int]$current.calculationState -gt [int]$previous.calculationState)
        $previous = $current
      }
      # Save the edited finish, never the original, to prove acceptance survives a new process.
      if (Test-Path -LiteralPath $SavedPath) { throw 'The backward test Save As target is not fresh.' }
      $null = Send-ProbeCommand @('backstage', 'saveAs', 'RibbonSaveProjectAs')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Save As backward plan'
      $meta = Wait-SavedMpo $SavedPath
      Add-Check 'backward copy MPO format version' $ExpectedSavedMpoFormatVersion $meta.formatVersion
      Add-Check 'backward copy manifest format version' $ExpectedSavedMpoFormatVersion $meta.manifestFormatVersion
      Add-Check 'backward copy applicationVersion is from installed MSI' $MsiProductVersion $meta.applicationVersion
      Test-BackwardArchive $SavedPath 'after Save As' '2030-08-07'
      Add-BackwardHash 'after Save As'
      $script:extra['savedSha256'] = (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
    } else {
      $meta = Read-MpoMeta $SavedPath
      Add-Check 'reopened backward copy MPO format version' $ExpectedSavedMpoFormatVersion $meta.formatVersion
      Add-Check 'reopened backward copy manifest format version' $ExpectedSavedMpoFormatVersion $meta.manifestFormatVersion
      Add-Check 'backward copy SHA-256 after reopen' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
      $previous = $info
      for ($recalc = 1; $recalc -le 2; $recalc++) {
        $recalcInput = Send-ProbeCommand @('backward-recalculate')
        Add-Check "reopened recalculate $recalc ribbon command" 'RibbonRecalculate' $recalcInput.command
        Add-Fact "reopened recalculate $recalc physical route" $recalcInput.route
        $current = Read-BackwardStage $openPath "fresh process after Recalculate $recalc" '2030-08-07'
        Add-Fact "reopened recalculate $recalc scheduler state" "$($previous.calculationState) -> $($current.calculationState)"
        Add-Check "reopened recalculate $recalc actually ran the scheduler" $true ([int]$current.calculationState -gt [int]$previous.calculationState)
        $previous = $current
      }
      Add-BackwardHash 'after fresh-process recalculation'
      Add-Check 'saved MPO unchanged after fresh-process recalculation' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
      Test-BackwardStandardMspdi $openPath
      Test-BackwardDirectionChange $openPath
    }
  } elseif ($Case -eq 'legacy') {
    if (-not $LegacySourcePath) { throw 'The legacy case needs the isolated legacy input path.' }
    Add-ShaRecord 'before open'
    if ($Phase -eq 'first') {
      $null = Send-ProbeCommand @('welcome', 'open')
      Invoke-NativeFilePicker -Path $LegacySourcePath -Purpose 'Open legacy MPO'
    } else {
      $null = Send-ProbeCommand @('welcome', 'open')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Open saved copy'
    }
    $names = if ($Phase -eq 'first') { @($LegacyPredecessor, $LegacySuccessor) } else { @($LegacyPredecessor, $LegacySuccessor, $LegacyGanttTask) }
    $snapshot = Send-ProbeCommand (@('await-rows') + $names) 90
    Add-Fact 'window title' $snapshot.windowTitle
    Add-Fact 'task sheet columns' ($snapshot.columns -join ', ')
    Add-ShaRecord 'after open'

    if ($Phase -eq 'first') {
      Add-Check 'opened task sheet: Predecessor start' $LegacyExpected.openedPredecessorStart (Get-TaskRow $snapshot $LegacyPredecessor).startDate
      Add-Check 'opened task sheet: Successor start' $LegacyExpected.openedSuccessorStart (Get-TaskRow $snapshot $LegacySuccessor).startDate

      $null = Send-ProbeCommand @('edit', $LegacyPredecessor, 'Field.duration', $LegacyExpected.editedDuration)
      $snapshot = Wait-Snapshot { param($s) (Get-TaskRow $s $LegacySuccessor).startDate -ceq $LegacyExpected.editedSuccessorStart }
      Add-Check 'edited task sheet: Predecessor duration' $LegacyExpected.editedDurationDisplayed (Get-TaskRow $snapshot $LegacyPredecessor).duration
      Add-Check 'edited task sheet: Predecessor finish' $LegacyExpected.editedPredecessorFinish (Get-TaskRow $snapshot $LegacyPredecessor).finishDate
      Add-Check 'edited task sheet: Successor start' $LegacyExpected.editedSuccessorStart (Get-TaskRow $snapshot $LegacySuccessor).startDate

      $null = Send-ProbeCommand @('add-task', [string]@($snapshot.rows).Count, $LegacyGanttTask)
      $link = Send-ProbeCommand @('link', $LegacySuccessor, $LegacyGanttTask) 90
      Add-Fact 'Gantt drag points (screen)' "$($link.sourcePoint) -> $($link.targetPoint)"
      Add-Check 'Gantt link: dependency predecessor' $LegacyExpected.ganttDependencyPredecessor $link.dependencyPredecessor
      Add-Check 'Gantt link: dependency kind' $LegacyExpected.ganttDependencyKind $link.dependencyKind
      Add-Check 'Gantt link: dependency lag' $LegacyExpected.ganttDependencyLag $link.dependencyLag
      $snapshot = Wait-Snapshot { param($s) (Get-TaskRow $s $LegacyGanttTask).startDate -ceq $LegacyExpected.ganttTaskStart }
      Test-LegacyChecksAfterEdit $snapshot 'after Gantt link,'
      $dependencies = Send-ProbeCommand @('dependencies')
      Test-GanttDependency $dependencies 'after Gantt link,' $LegacyGanttTask $LegacyExpected.ganttDependencyPredecessor $LegacyExpected.ganttDependencyKind $LegacyExpected.ganttDependencyLag
      $ccpm = Send-ProbeCommand @('ccpm') 120
      Test-Ccpm $ccpm 'before save,' $LegacyExpected.ccpmTasks $LegacyExpected.ccpmBuffer

      Remove-Item -LiteralPath $SavedPath -Force -ErrorAction SilentlyContinue
      $null = Send-ProbeCommand @('backstage', 'saveAs', 'RibbonSaveProjectAs')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Save As to a different path'
      $meta = Wait-SavedMpo $SavedPath
      Add-Check 'saved copy MPO format version' $ExpectedSavedMpoFormatVersion $meta.formatVersion
      Add-Check 'saved copy manifest format version' $ExpectedSavedMpoFormatVersion $meta.manifestFormatVersion
      Add-Check 'saved copy writer' 'microProject' $meta.generator
      Add-Check 'saved copy applicationVersion equals the installed MSI product version (legacy original is 0.0.23)' $MsiProductVersion $meta.applicationVersion
      if ($meta.applicationVersion -ceq '0.0.23' -or [string]::IsNullOrWhiteSpace($meta.applicationVersion)) {
        throw "Saved copy was not written by the installed application (applicationVersion '$($meta.applicationVersion)')."
      }
      Add-Fact 'saved copy archive entries' ($meta.entries -join ', ')
      Add-ShaRecord 'after Save As'
      $script:extra['savedSha256'] = (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
      $snapshot = Send-ProbeCommand @('snapshot')
      Test-LegacyChecksAfterEdit $snapshot 'after Save As,'
    } else {
      Test-LegacyChecksAfterEdit $snapshot 'after reopen,'
      $dependencies = Send-ProbeCommand @('dependencies')
      Test-GanttDependency $dependencies 'after reopen,' $LegacyGanttTask $LegacyExpected.ganttDependencyPredecessor $LegacyExpected.ganttDependencyKind $LegacyExpected.ganttDependencyLag
      $ccpm = Send-ProbeCommand @('ccpm') 120
      Test-Ccpm $ccpm 'after reopen,' $LegacyExpected.ccpmTasks $LegacyExpected.ccpmBuffer
      $meta = Read-MpoMeta $SavedPath
      Add-Check 'reopened saved copy MPO format version' $ExpectedSavedMpoFormatVersion $meta.formatVersion
      Add-Check 'reopened saved copy manifest format version' $ExpectedSavedMpoFormatVersion $meta.manifestFormatVersion
      $savedAfter = (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
      Add-Check 'saved copy SHA-256 after reopen' $FirstSavedSha256 $savedAfter
      Add-ShaRecord 'after reopen'
    }
  } else {
    $names = @($NewDesign, $NewBuild, $NewDeliver)
    if ($Phase -eq 'first') {
      $null = Send-ProbeCommand @('welcome', 'create')
      $created = Send-ProbeCommand @('create-project', $NewProjectName, $NewProjectStart) 120
      Add-Fact 'New project dialog default start text' $created.defaultStartText
      Add-Check 'New project dialog typed start text' $NewProjectStart $created.typedStart
      for ($index = 0; $index -lt $names.Count; $index++) {
        $null = Send-ProbeCommand @('add-task', [string]$index, $names[$index])
      }
      $snapshot = Wait-Snapshot { param($s) @($s.rows).Count -ge 3 }
      Add-Fact 'window title' $snapshot.windowTitle
      Add-Fact 'task sheet columns' ($snapshot.columns -join ', ')
      foreach ($name in $names) { Add-Check "new task sheet: $name start" $NewExpected.initialStart (Get-TaskRow $snapshot $name).startDate }

      $null = Send-ProbeCommand @('edit', $NewDesign, 'Field.duration', $NewExpected.editedDuration)
      $snapshot = Wait-Snapshot { param($s) (Get-TaskRow $s $NewDesign).finishDate -ceq $NewExpected.editedDesignFinish }
      Add-Check 'edited task sheet: Design duration' $NewExpected.editedDurationDisplayed (Get-TaskRow $snapshot $NewDesign).duration
      Add-Check 'edited task sheet: Design finish' $NewExpected.editedDesignFinish (Get-TaskRow $snapshot $NewDesign).finishDate

      $link = Send-ProbeCommand @('link', $NewDesign, $NewBuild) 90
      Add-Fact 'Gantt drag points (screen)' "$($link.sourcePoint) -> $($link.targetPoint)"
      Add-Check 'Gantt link: dependency predecessor' $NewExpected.ganttDependencyPredecessor $link.dependencyPredecessor
      Add-Check 'Gantt link: dependency kind' $NewExpected.ganttDependencyKind $link.dependencyKind
      Add-Check 'Gantt link: dependency lag' $NewExpected.ganttDependencyLag $link.dependencyLag
      $snapshot = Wait-Snapshot { param($s) (Get-TaskRow $s $NewBuild).startDate -ceq $NewExpected.linkedBuildStart }
      Add-Check 'linked task sheet: Build start' $NewExpected.linkedBuildStart (Get-TaskRow $snapshot $NewBuild).startDate
      Add-Check 'linked task sheet: Build predecessors' $NewExpected.buildPredecessorsDisplayed (Get-TaskRow $snapshot $NewBuild).predecessors
      $dependencies = Send-ProbeCommand @('dependencies')
      Test-GanttDependency $dependencies 'after Gantt link,' $NewBuild $NewExpected.ganttDependencyPredecessor $NewExpected.ganttDependencyKind $NewExpected.ganttDependencyLag
      $ccpm = Send-ProbeCommand @('ccpm') 120
      Test-Ccpm $ccpm 'before save,' $NewExpected.ccpmTasks $NewExpected.ccpmBuffer

      Remove-Item -LiteralPath $SavedPath -Force -ErrorAction SilentlyContinue
      $null = Send-ProbeCommand @('backstage', 'saveAs', 'RibbonSaveProjectAs')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Save As new project'
      $meta = Wait-SavedMpo $SavedPath
      Add-Check 'saved new project MPO format version' $ExpectedSavedMpoFormatVersion $meta.formatVersion
      Add-Check 'saved new project manifest format version' $ExpectedSavedMpoFormatVersion $meta.manifestFormatVersion
      Add-Check 'saved new project writer' 'microProject' $meta.generator
      Add-Check 'saved new project applicationVersion equals the installed MSI product version' $MsiProductVersion $meta.applicationVersion
      if ([string]::IsNullOrWhiteSpace($meta.applicationVersion)) { throw 'Saved new project has no applicationVersion.' }
      Add-Fact 'saved new project archive entries' ($meta.entries -join ', ')
      $script:extra['savedSha256'] = (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
      $snapshot = Send-ProbeCommand @('snapshot')
      Add-Check 'after Save As task sheet: Build start' $NewExpected.linkedBuildStart (Get-TaskRow $snapshot $NewBuild).startDate
      if ($env:MP_QA_2719 -ceq '1') {
        $before = $script:extra['savedSha256']
        $link2 = Send-ProbeCommand @('link', $NewBuild, $NewDeliver) 90
        Add-Check 'ordinary save: new predecessor before save' $NewBuild $link2.dependencyPredecessor
        $null = Wait-Snapshot { param($s) (Get-TaskRow $s $NewDeliver).startDate -ceq '2030-06-07' }
        Test-PendingFailures
        $hwnd = [IntPtr]::new($WindowHandle)
        $process.Refresh()
        if ($process.HasExited -or $process.MainWindowHandle -ne $hwnd -or
          [LegacyMpoNativeDialog]::WindowPid($hwnd) -ne $ProcessId -or
          [LegacyMpoNativeDialog]::GetForegroundWindow() -ne $hwnd) { throw 'Refusing Ctrl+S outside the verified foreground application.' }
        [System.Windows.Forms.SendKeys]::SendWait('^s')
        $deadline = [DateTime]::UtcNow.AddSeconds(45)
        $after = $before
        do {
          Start-Sleep -Milliseconds 200
          try {
            $null = Read-MpoMeta $SavedPath
            $after = (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256 -ErrorAction Stop).Hash
          } catch [IO.IOException] { continue }
        } while ($after -ceq $before -and [DateTime]::UtcNow -lt $deadline)
        if ($after -ceq $before) { throw 'Ctrl+S did not replace the same saved MPO before deadline.' }
        Add-Fact 'ordinary save: before SHA-256' $before
        $script:extra['savedSha256'] = $after
      }
    } else {
      $null = Send-ProbeCommand @('welcome', 'open')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Open saved new project'
      $snapshot = Send-ProbeCommand (@('await-rows') + $names) 90
      Add-Fact 'window title' $snapshot.windowTitle
      Add-Check 'after reopen task sheet: Design start' $NewExpected.initialStart (Get-TaskRow $snapshot $NewDesign).startDate
      Add-Check 'after reopen task sheet: Design duration' $NewExpected.editedDurationDisplayed (Get-TaskRow $snapshot $NewDesign).duration
      Add-Check 'after reopen task sheet: Design finish' $NewExpected.editedDesignFinish (Get-TaskRow $snapshot $NewDesign).finishDate
      Add-Check 'after reopen task sheet: Build start' $NewExpected.linkedBuildStart (Get-TaskRow $snapshot $NewBuild).startDate
      Add-Check 'after reopen task sheet: Build predecessors' $NewExpected.buildPredecessorsDisplayed (Get-TaskRow $snapshot $NewBuild).predecessors
      if ($env:MP_QA_2719 -ceq '1') {
        Add-Check 'ordinary save independent reopen: Deliver start' '2030-06-07' (Get-TaskRow $snapshot $NewDeliver).startDate
        Test-GanttDependency (Send-ProbeCommand @('dependencies')) 'ordinary save independent reopen,' $NewDeliver $NewBuild 'FS' '0'
      } else {
        Add-Check 'after reopen task sheet: Deliver start' $NewExpected.initialStart (Get-TaskRow $snapshot $NewDeliver).startDate
      }
      $dependencies = Send-ProbeCommand @('dependencies')
      Test-GanttDependency $dependencies 'after reopen,' $NewBuild $NewExpected.ganttDependencyPredecessor $NewExpected.ganttDependencyKind $NewExpected.ganttDependencyLag
      $ccpm = Send-ProbeCommand @('ccpm') 120
      if ($env:MP_QA_2719 -ceq '1') { Test-Ccpm $ccpm 'after linked-chain reopen,' '3' '20h' } else { Test-Ccpm $ccpm 'after reopen,' $NewExpected.ccpmTasks $NewExpected.ccpmBuffer }
      $meta = Read-MpoMeta $SavedPath
      Add-Check 'reopened saved new project MPO format version' $ExpectedSavedMpoFormatVersion $meta.formatVersion
      Add-Check 'reopened saved new project manifest format version' $ExpectedSavedMpoFormatVersion $meta.manifestFormatVersion
      Add-Check 'saved new project SHA-256 after reopen' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
    }
  }

  Stop-ApplicationWindow
  Test-PendingFailures
} catch {
  $script:steps.Add([ordered]@{ step = 'journey failure'; observed = $_.Exception.Message; passed = $false })
  try { $null = Send-ProbeCommand @('dump', 'failure') 15 } catch { }
  $reason = $_.Exception.Message
  if ($Case -eq 'canonical2719') {
    # Preserve only this synthetic test's canonical, conflict and sidecar files.
    try {
      $dest = Join-Path $evidence "2719-$Phase-failure-files"
      $null = New-Item -ItemType Directory -Force -Path $dest
      Get-ChildItem -LiteralPath (Split-Path -Parent $SavedPath) -File -Force |
        Where-Object { $_.Name.StartsWith('canonical2719-saved-copy',[StringComparison]::OrdinalIgnoreCase) } |
        ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $dest }
    } catch { Write-Warning "Could not retain all fixture files: $_" }
  }
  Save-FailureEvidence $reason
  throw
} finally {
  [ordered]@{
    case = $Case
    phase = $Phase
    processId = $ProcessId
    executablePath = $executablePath
    runnerTimeZone = (Get-TimeZone).Id
    msiProductVersion = $MsiProductVersion
    savedPath = $SavedPath
    legacySha256 = $script:shaRecords
    details = $script:extra
    steps = $script:steps
  } | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath (Join-Path $evidence "journey-$journeyName.json") -Encoding utf8
  Save-ProbeFiles
}
foreach ($step in $script:steps) {
  $expectedText = if ($step.Contains('expected')) { " expected '$($step['expected'])'" } else { '' }
  Write-Host "PASS $($step['step']):$expectedText observed '$($step['observed'])'"
}
Write-Output "PASS: installed $Case journey, phase $Phase"

param(
  [Parameter(Mandatory)][int] $ProcessId,
  [Parameter(Mandatory)][long] $WindowHandle,
  [Parameter(Mandatory)][string] $FixturePath,
  [Parameter(Mandatory)][string] $ExpectedTask,
  [Parameter(Mandatory)][string] $ExpectedDate,
  [Parameter(Mandatory)][string] $ProbeDirectory,
  [Parameter(Mandatory)][string] $EvidenceDirectory,
  [int] $TimeoutSeconds = 75
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

if (-not $IsWindows -or $env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
    $env:RUNNER_OS -ne 'Windows' -or $env:RUNNER_ARCH -ne 'X64') {
  throw 'The installed legacy MPO journey is restricted to a disposable GitHub-hosted Windows x64 runner.'
}
if ((Get-TimeZone).Id -cne 'Tokyo Standard Time') {
  throw "Expected runner time zone 'Tokyo Standard Time'; found '$((Get-TimeZone).Id)'."
}
$fixture = (Get-Item -LiteralPath $FixturePath).FullName
$evidence = (Get-Item -LiteralPath $EvidenceDirectory).FullName
$probe = (Get-Item -LiteralPath $ProbeDirectory).FullName
$fixtureHashBefore = (Get-FileHash -LiteralPath $fixture -Algorithm SHA256).Hash
$process = Get-Process -Id $ProcessId -ErrorAction Stop
$process.Refresh()
if ($process.HasExited -or -not $process.Path -or -not $process.Path.EndsWith('\microProject.exe', [StringComparison]::OrdinalIgnoreCase)) {
  throw 'The supplied window process is not a live microProject.exe process.'
}
$dialog = $null
$children = @()
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
. (Join-Path $PSScriptRoot 'legacy-mpo-controls.ps1')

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

function Save-FailureEvidence([string] $Reason, [object] $Chooser, [object[]] $Children) {
  $zoneEvidence = $null
  if (Test-Path -LiteralPath (Join-Path $probe 'ready.json')) {
    try { $zoneEvidence = (Get-Content -LiteralPath (Join-Path $probe 'ready.json') -Raw | ConvertFrom-Json).zoneId } catch { }
  }
  [ordered]@{
    reason = $Reason
    timestampUtc = [DateTime]::UtcNow.ToString('o')
    processId = $ProcessId
    windowHandle = ('0x{0:X}' -f $WindowHandle)
    processPath = $process.Path
    runnerTimeZone = (Get-TimeZone).Id
    targetZoneId = $zoneEvidence
    chooser = $Chooser
    controls = $Children
    foregroundHandle = ('0x{0:X}' -f [LegacyMpoNativeDialog]::GetForegroundWindow().ToInt64())
  } | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $evidence 'legacy-mpo-failure.json') -Encoding utf8
  try {
    $screen = [System.Windows.Forms.Screen]::FromHandle([IntPtr]::new($WindowHandle))
    $bounds = $screen.Bounds
    $bitmap = [System.Drawing.Bitmap]::new($bounds.Width, $bounds.Height)
    $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
    $graphics.CopyFromScreen($bounds.Location, [System.Drawing.Point]::Empty, $bounds.Size)
    $bitmap.Save((Join-Path $evidence 'legacy-mpo-failure-screen.png'), [System.Drawing.Imaging.ImageFormat]::Png)
    $graphics.Dispose(); $bitmap.Dispose()
  } catch { $_ | Out-String | Set-Content -LiteralPath (Join-Path $evidence 'legacy-mpo-screen-capture-error.txt') }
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

  Remove-Item -LiteralPath (Join-Path $probe 'result.json'), (Join-Path $probe 'open-request.json') -Force -ErrorAction SilentlyContinue
  $commandPending = Join-Path $probe 'command.pending'
  @('open', $fixture, $ExpectedTask, $ExpectedDate) | Set-Content -LiteralPath $commandPending -Encoding utf8
  Move-Item -LiteralPath $commandPending -Destination (Join-Path $probe 'command.txt')
  $requestPath = Join-Path $probe 'open-request.json'
  $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
  $dialog = $null
  while ([DateTime]::UtcNow -lt $deadline) {
    $earlyResult = Join-Path $probe 'result.json'
    if (Test-Path -LiteralPath $earlyResult) {
      $early = Get-Content -LiteralPath $earlyResult -Raw | ConvertFrom-Json
      if ($null -ne $early.PSObject.Properties['error']) { throw "In-process GUI probe failed: $($early.error)" }
    }
    if (Test-Path -LiteralPath $requestPath) {
      $request = Get-Content -LiteralPath $requestPath -Raw | ConvertFrom-Json
      if ([int]$request.pid -ne $ProcessId) { throw 'Open request came from an unexpected process.' }
      $owned = @([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Visible -and $_.Enabled -and $_.Owner -ne [IntPtr]::Zero -and $_.OwnerPid -eq $ProcessId })
      if ($owned.Count -ne 1) {
        if ($owned.Count -gt 1) { throw "Expected one owned native Open dialog; found $($owned.Count)." }
      } else { $dialog = $owned[0]; break }
    }
    if ((Get-Process -Id $ProcessId -ErrorAction SilentlyContinue).HasExited) { throw 'Candidate JVM exited before the Open dialog appeared.' }
    Start-Sleep -Milliseconds 100
  }
  if ($null -eq $dialog) { throw 'Welcome Open Project did not produce one owned, visible native Open dialog before the deadline.' }

  $children = @([LegacyMpoNativeDialog]::Children($dialog.Handle))
  $edits = @(Select-LegacyFilenameEdit $children)
  if ($edits.Count -ne 1) { throw "Expected one native filename edit (ID 0x480 or ComboBoxEx32 ID 0x47c); found $($edits.Count)." }
  $edit = $edits[0]
  [void][LegacyMpoNativeDialog]::SetForegroundWindow($dialog.Handle)
  $foregroundDeadline = [DateTime]::UtcNow.AddSeconds(3)
  while ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $dialog.Handle -and [DateTime]::UtcNow -lt $foregroundDeadline) {
    Start-Sleep -Milliseconds 50
  }
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $dialog.Handle) { throw 'The owned Open dialog did not become foreground.' }
  [LegacyMpoNativeDialog]::Click($edit.Handle)
  if ([LegacyMpoNativeDialog]::ForegroundFocus() -ne $edit.Handle) { throw 'The identified native filename field did not receive keyboard focus.' }
  Set-Clipboard -Value $fixture
  [System.Windows.Forms.SendKeys]::SendWait('^a')
  [System.Windows.Forms.SendKeys]::SendWait('^v')
  $entered = $null
  $pasteDeadline = [DateTime]::UtcNow.AddSeconds(5)
  while ([DateTime]::UtcNow -lt $pasteDeadline) {
    $entered = [LegacyMpoNativeDialog]::Children($dialog.Handle) | Where-Object { $_.Handle -eq $edit.Handle } | Select-Object -First 1
    if ($null -ne $entered -and ($entered.Text -eq $fixture -or $entered.Text -eq [IO.Path]::GetFileName($fixture))) { break }
    Start-Sleep -Milliseconds 100
  }
  if ($null -eq $entered -or ($entered.Text -ne $fixture -and $entered.Text -ne [IO.Path]::GetFileName($fixture))) {
    $observedFieldText = if ($null -eq $entered) { '<missing>' } else { $entered.Text }
    throw "Keyboard paste did not populate the verified filename field; observed '$observedFieldText'."
  }
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $dialog.Handle -or
      [LegacyMpoNativeDialog]::ForegroundFocus() -ne $edit.Handle) {
    throw 'The native Open dialog lost focus before Enter; refusing to send input to another window.'
  }
  [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
  $pickerDeadline = [DateTime]::UtcNow.AddSeconds(12)
  while ([DateTime]::UtcNow -lt $pickerDeadline) {
    $stillOpen = @([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Handle -eq $dialog.Handle -and $_.Visible -and $_.Enabled })
    if ($stillOpen.Count -eq 0) { break }
    Start-Sleep -Milliseconds 100
  }
  if (@([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Handle -eq $dialog.Handle -and $_.Visible }).Count -ne 0) {
    throw 'Native Open dialog remained visible after physical filename paste and Enter.'
  }

  $resultPath = Join-Path $probe 'result.json'
  while (-not (Test-Path -LiteralPath $resultPath) -and [DateTime]::UtcNow -lt $deadline) {
    if ((Get-Process -Id $ProcessId -ErrorAction SilentlyContinue).HasExited) { throw 'Candidate JVM exited before the displayed-date assertion completed.' }
    Start-Sleep -Milliseconds 150
  }
  if (-not (Test-Path -LiteralPath $resultPath)) { throw 'Rendered task-table date was not reported before the deadline.' }
  $result = Get-Content -LiteralPath $resultPath -Raw | ConvertFrom-Json
  if ([int]$result.pid -ne $ProcessId) { throw 'Rendered-date evidence came from an unexpected process.' }
  if ($null -ne $result.PSObject.Properties['error']) { throw "In-process GUI probe failed: $($result.error)" }
  if (-not $result.passed) { throw "Displayed start date mismatch: expected $ExpectedDate; observed '$($result.displayedStartDate)' ($($result.canonicalDate))." }
  $fixtureHashAfter = (Get-FileHash -LiteralPath $fixture -Algorithm SHA256).Hash
  if ($fixtureHashAfter -cne $fixtureHashBefore) { throw 'Opening the legacy MPO changed its original bytes.' }

  [ordered]@{
    passed = $true
    candidateProcessId = $ProcessId
    executablePath = $process.Path
    windowHandle = ('0x{0:X}' -f $WindowHandle)
    chooserHandle = ('0x{0:X}' -f $dialog.Handle.ToInt64())
    fixturePath = $fixture
    fixtureSha256Before = $fixtureHashBefore
    fixtureSha256After = $fixtureHashAfter
    runnerTimeZone = (Get-TimeZone).Id
    targetZoneId = $ready.zoneId
    task = $result.task
    startColumn = $result.startColumn
    displayedStartDate = $result.displayedStartDate
    canonicalDate = $result.canonicalDate
    expectedDate = $ExpectedDate
    windowTitle = $result.windowTitle
    probeStartedAt = $ready.startedAt
    observedAtUtc = [DateTime]::UtcNow.ToString('o')
    dialogControls = $children | ForEach-Object { [ordered]@{ class = $_.ClassName; text = $_.Text; controlId = $_.Id } }
  } | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $evidence 'legacy-mpo-open-result.json') -Encoding utf8
  Write-Output "PASS: $($result.task) start date '$($result.displayedStartDate)' ($($result.canonicalDate)); source SHA-256 $fixtureHashAfter"
} catch {
  Save-FailureEvidence $_.Exception.Message $dialog $children
  throw
} finally {
  foreach ($name in @('ready.json', 'open-request.json', 'result.json')) {
    $path = Join-Path $probe $name
    if (Test-Path -LiteralPath $path -PathType Leaf) {
      Copy-Item -LiteralPath $path -Destination (Join-Path $evidence "legacy-probe-$name")
    }
  }
}

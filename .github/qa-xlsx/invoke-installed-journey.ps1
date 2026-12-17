param(
  [Parameter(Mandatory)][ValidateSet('small','large','ccpm')][string] $Case,
  [Parameter(Mandatory)][ValidateSet('first', 'second')][string] $Phase,
  [Parameter(Mandatory)][int] $ProcessId,
  [Parameter(Mandatory)][long] $WindowHandle,
  [Parameter(Mandatory)][string] $ProbeDirectory,
  [Parameter(Mandatory)][string] $EvidenceDirectory,
  [Parameter(Mandatory)][string] $SavedPath,
  [string] $LegacySourcePath = '',
  [string] $MsiProductVersion = '',
  [int] $CommandTimeoutSeconds = 60,
  [string] $FirstSavedSha256 = ''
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
  [DllImport("user32.dll", EntryPoint="SendMessageTimeoutW")] private static extern IntPtr ComboState(IntPtr hwnd, uint msg, IntPtr w, IntPtr l, uint flags, uint timeout, out IntPtr result);
  public static int ComboValue(IntPtr h,uint message,int index) {
    IntPtr value;
    if (ComboState(h,message,(IntPtr)index,IntPtr.Zero,2,1000,out value)==IntPtr.Zero)
      throw new InvalidOperationException("ComboBox query timed out");
    return value.ToInt32();
  }
  public static string[] ComboItems(IntPtr h) {
    int count=ComboValue(h,0x146,0); // CB_GETCOUNT
    if(count<1 || count>64) throw new InvalidOperationException("Unexpected filter count: "+count);
    var items=new string[count];
    for (int i=0;i<count;i++) {
      int len=ComboValue(h,0x149,i); // CB_GETLBTEXTLEN
      if(len<1 || len>2047) throw new InvalidOperationException("Invalid filter length");
      var b=new StringBuilder(2048); IntPtr result;
      if(SendMessageTimeout(h,0x148,(IntPtr)i,b,2,1000,out result)==IntPtr.Zero || result.ToInt32()<1)
        throw new InvalidOperationException("File filter unavailable");
      items[i]=b.ToString();
    }
    return items;
  }
  public static bool IsDropped(IntPtr hwnd) {
    IntPtr value;
    if (ComboState(hwnd, 0x0157, IntPtr.Zero, IntPtr.Zero, 2, 1000, out value) == IntPtr.Zero)
      throw new InvalidOperationException("Timed out reading the type dropdown state.");
    return value != IntPtr.Zero;
  }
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
  $result = Get-Content -LiteralPath $resultPath -Raw -Encoding utf8 | ConvertFrom-Json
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



function Select-ExcelType([IntPtr] $PickerHandle) {
  # The real common picker exposes two id-0 FloatNotifySink/ComboBox pairs
  # on the hosted runner. Only the file type has a wildcard extension.
  $owned = [LegacyMpoNativeDialog]::Children($PickerHandle)
  $types = @($owned | Where-Object {
    $_.ClassName -eq 'ComboBox' -and $_.ParentClass -eq 'FloatNotifySink' -and
    $_.Text -match '\*\.(mpo|xlsx|xml)\b' -and [LegacyMpoNativeDialog]::WindowPid($_.Handle) -eq $ProcessId })
  if ($types.Count -ne 1) { throw 'Expected one owned document type ComboBox with extension text.' }
  $handle = $types[0].Handle
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $PickerHandle) { throw 'Picker lost foreground.' }
  $items = [LegacyMpoNativeDialog]::ComboItems($handle)
  Add-Fact 'Native Save As filters' ($items -join ' | ')
  $indices = @(0..($items.Length-1) | Where-Object { $items[$_] -eq 'Excel Workbook (*.xlsx)' })
  if ($indices.Count -ne 1) { throw 'Expected one exact Excel-only filter.' }
  $index = $indices[0]
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $PickerHandle) { throw 'Picker lost foreground.' }
  [LegacyMpoNativeDialog]::Click($handle)
  $until = [DateTime]::UtcNow.AddSeconds(4)
  while ([DateTime]::UtcNow -lt $until -and -not [LegacyMpoNativeDialog]::IsDropped($handle)) {
    Start-Sleep -Milliseconds 70
  }
  # A click opens the exact native dropdown. Do not press F4 (address bar)
  # or Tab (filename autocomplete). Verify the real selection before Enter.
  for ($i=0; $i -le $index; $i++) {
    if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $PickerHandle -or
        [LegacyMpoNativeDialog]::ForegroundFocus() -ne $handle -or
        -not [LegacyMpoNativeDialog]::IsDropped($handle)) { throw 'Type dropdown not active.' }
    $key = if ($i -eq 0) { '{HOME}' } else { '{DOWN}' }
    [System.Windows.Forms.SendKeys]::SendWait($key)
    Start-Sleep -Milliseconds 150
  }
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $PickerHandle -or
      [LegacyMpoNativeDialog]::ForegroundFocus() -ne $handle -or
      -not [LegacyMpoNativeDialog]::IsDropped($handle) -or
      [LegacyMpoNativeDialog]::ComboValue($handle,0x147,0) -ne $index) { throw 'Excel was not selected in the open type dropdown.' }
  [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
  Start-Sleep -Milliseconds 400
  $script:children = @([LegacyMpoNativeDialog]::Children($PickerHandle))
  $chosen = @($script:children | Where-Object { $_.Handle -eq $handle -and $_.ClassName -eq 'ComboBox' })
  if ($chosen.Count -ne 1 -or $chosen[0].Text -ne $items[$index] -or
      [LegacyMpoNativeDialog]::IsDropped($handle) -or
      [LegacyMpoNativeDialog]::GetForegroundWindow() -ne $PickerHandle) { throw 'Save As did not commit the selected Excel filter.' }
  Add-Fact 'Verified native Excel file type' $chosen[0].Text
}

function Confirm-PrivateOverwrite([IntPtr] $PickerHandle,[string] $Target) {
  if ([IO.Path]::GetFileName($Target) -notin @('large-existing.xlsx','ccpm-existing.xlsx') -or
      [IO.Path]::GetDirectoryName($Target) -ine [IO.Path]::GetDirectoryName($SavedPath)) {
    throw 'Overwrite target was not the private seeded workbook.'
  }
  $until = [DateTime]::UtcNow.AddSeconds(12)
  $lastPrompt = 'no owned foreground confirmation'
  do {
    $dialogs = @([LegacyMpoNativeDialog]::Dialogs($ProcessId))
    $owned = @($dialogs | Where-Object {
      $_.Visible -and $_.Enabled -and $_.Owner -eq $PickerHandle -and $_.OwnerPid -eq $ProcessId -and
      $_.Title -eq 'Confirm Save As' -and $_.Handle -eq [LegacyMpoNativeDialog]::GetForegroundWindow() })
    if ($owned.Count -eq 1) {

      $controls = @([LegacyMpoNativeDialog]::Children($owned[0].Handle))
      $script:children = $controls
      $labels = @($controls | ForEach-Object { $_.Text }) -join '|'
      $needle = [IO.Path]::GetFileNameWithoutExtension($Target)
      if (-not $labels.Contains($needle) -or $labels -notmatch 'replace') {
        # DirectUI can paint task-dialog labels without a Static HWND. Read
        # only this verified prompt's accessible names; never invoke via UIA.
        Add-Type -AssemblyName UIAutomationClient
        Add-Type -AssemblyName UIAutomationTypes
        $prompt = [Windows.Automation.AutomationElement]::FromHandle($owned[0].Handle)
        if ($null -ne $prompt -and $prompt.Current.ProcessId -eq $ProcessId) {
          $desc = $prompt.FindAll([Windows.Automation.TreeScope]::Descendants,[Windows.Automation.Condition]::TrueCondition)
          $labels += '|' + (@($desc | Where-Object { $_.Current.ProcessId -eq $ProcessId -and -not $_.Current.IsOffscreen } |
            ForEach-Object { $_.Current.Name }) -join '|')
        }
      }
      $lastPrompt = $labels
      if (-not $labels.Contains($needle) -or $labels -notmatch 'replace') {
        Start-Sleep -Milliseconds 120
        continue
      }
      $yes = @($controls | Where-Object { $_.ClassName -eq 'Button' -and $_.Id -eq 6 -and
        $_.Text.Replace('&','') -eq 'Yes' -and [LegacyMpoNativeDialog]::WindowPid($_.Handle) -eq $ProcessId })
      # Hosted Windows DirectUI uses two id-zero CtrlNotifySink buttons.
      # Require the full expected workbook filename, replacement question,
      # and the exact observed pair. Never use button position or default.
      if ($yes.Count -eq 0 -and $labels.Contains([IO.Path]::GetFileName($Target) + ' already exists.') -and
          $labels.Contains('Do you want to replace it?')) {
        $pair = @($controls | Where-Object { $_.ClassName -eq 'Button' -and $_.Id -eq 0 -and
          $_.ParentClass -eq 'CtrlNotifySink' -and [LegacyMpoNativeDialog]::WindowPid($_.Handle) -eq $ProcessId })
        if ($pair.Count -eq 2 -and @($pair | Where-Object { $_.Text -ceq '&No' }).Count -eq 1) {
          $yes = @($pair | Where-Object { $_.Text -ceq '&Yes' })
        }
      }
      if ($yes.Count -eq 0) { Start-Sleep -Milliseconds 120; continue }
      if ($yes.Count -ne 1 -or $owned[0].Handle -ne [LegacyMpoNativeDialog]::GetForegroundWindow()) { throw 'Unverified overwrite control' }
      [LegacyMpoNativeDialog]::Click($yes[0].Handle)
      Add-Fact 'Confirmed overwrite of private seeded workbook' $Target
      return
    }
    Start-Sleep -Milliseconds 120
  } while ([DateTime]::UtcNow -lt $until)
  $titles = @($dialogs | Where-Object { $_.Visible } | ForEach-Object { "$($_.Title) owner=$($_.Owner) hwnd=$($_.Handle)" }) -join '; '
  throw "Expected controlled native overwrite prompt: $lastPrompt; owned dialogs: $titles"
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
  # After Welcome closes, Swing may briefly return foreground to the frame.
  # Accept only this picker or its exact application frame as the foreground
  # during that transition. Require continuous ownership before typing.
  $foregroundDeadline = [DateTime]::UtcNow.AddSeconds(8)
  $stableSince = $null
  do {
    $fg = [LegacyMpoNativeDialog]::GetForegroundWindow()
    if ($fg -eq $picker.Handle) {
      if ($null -eq $stableSince) { $stableSince = [DateTime]::UtcNow }
      if (([DateTime]::UtcNow - $stableSince).TotalMilliseconds -ge 900) { break }
    } else {
      $stableSince = $null
      if (($fg -eq $picker.Owner -or $fg -eq [IntPtr]::new($WindowHandle)) -and [LegacyMpoNativeDialog]::WindowPid($fg) -eq $ProcessId -and
          [LegacyMpoNativeDialog]::WindowPid($picker.Handle) -eq $ProcessId) {
        [void][LegacyMpoNativeDialog]::SetForegroundWindow($picker.Handle)
      }
    }
    Start-Sleep -Milliseconds 75
  } while ([DateTime]::UtcNow -lt $foregroundDeadline)
  if ($null -eq $stableSince -or ([DateTime]::UtcNow - $stableSince).TotalMilliseconds -lt 900 -or
      [LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle) { throw "The owned '$Purpose' dialog did not settle in foreground." }
  if ($Path.EndsWith('.xlsx') -and $Purpose -ne 'Open project') { Select-ExcelType $picker.Handle }
  # Changing the filter can recreate controls and moves focus off the edit.
  # Re-resolve the same field and let the asynchronous mouse click settle.
  $script:children = @([LegacyMpoNativeDialog]::Children($picker.Handle))
  $edits = @(Select-LegacyFilenameEdit $script:children)
  if ($edits.Count -ne 1 -or [LegacyMpoNativeDialog]::WindowPid($edits[0].Handle) -ne $ProcessId -or
      [LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle) { throw 'Filename field no longer unique and owned.' }
  $edit = $edits[0]
  [LegacyMpoNativeDialog]::Click($edit.Handle)
  $focusDeadline = [DateTime]::UtcNow.AddSeconds(4)
  while ([DateTime]::UtcNow -lt $focusDeadline -and
      [LegacyMpoNativeDialog]::GetForegroundWindow() -eq $picker.Handle -and
      [LegacyMpoNativeDialog]::ForegroundFocus() -ne $edit.Handle) { Start-Sleep -Milliseconds 50 }
  if ([LegacyMpoNativeDialog]::ForegroundFocus() -ne $edit.Handle -or
      [LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle) { throw 'The identified native filename field did not receive keyboard focus.' }
  Set-Clipboard -Value $Path
  foreach ($chord in @('^a','^v')) {
    if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle -or
        [LegacyMpoNativeDialog]::ForegroundFocus() -ne $edit.Handle) { throw 'Lost picker before filename entry.' }
    [System.Windows.Forms.SendKeys]::SendWait($chord)
  }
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
  if ([LegacyMpoNativeDialog]::GetForegroundWindow() -ne $picker.Handle -or
      [LegacyMpoNativeDialog]::ForegroundFocus() -ne $edit.Handle) {
    throw 'The native dialog lost focus before Enter; refusing to send input to another window.'
  }
  [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
  if ($Purpose -eq 'Replace seeded XLSX') { Confirm-PrivateOverwrite $picker.Handle $Path }
  $pickerDeadline = [DateTime]::UtcNow.AddSeconds(15)
  while ([DateTime]::UtcNow -lt $pickerDeadline) {
    $stillOpen = @([LegacyMpoNativeDialog]::Dialogs($ProcessId) | Where-Object { $_.Handle -eq $picker.Handle -and $_.Visible })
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


  $root = [IO.Path]::GetDirectoryName($SavedPath)
  $inputFile = Join-Path $root "$Case.mpo"
  $inputHash = (Get-FileHash -LiteralPath $inputFile -Algorithm SHA256).Hash
  $rows = if ($Case -eq 'large') { '1000' } else { '4' }
  $firstLabel = 'Audit task 0'
  $changedLabel = 'Edited audit task'
  $source = $inputFile
  if ($Phase -eq 'second') {
    $source = $SavedPath
    if ($Case -ne 'small') { $firstLabel = $changedLabel }
    Add-Check 'before reopen: saved SHA-256' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
  }
  $null = Send-ProbeCommand @('welcome', 'open')
  Invoke-NativeFilePicker -Path $source -Purpose 'Open project'
  $state = Send-ProbeCommand @('xlsx-state',$firstLabel,$rows) 125
  Add-Check 'visible document: task count' $rows $state.rows
  Add-Fact 'observed JVM locale' $state.locale
  Add-Fact 'observed dates, durations, assignments and units' $state.sample
  if ($Case -eq 'ccpm') { Add-Check 'private CCPM setting' '0.42' $state.fraction }
  if ($Phase -eq 'first') {
    Add-Check 'initial MPO binding' $inputFile $state.binding
    if ($Case -eq 'small') {
      $null = Send-ProbeCommand @('backstage','saveAs','RibbonSaveProjectAs')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Save supported XLSX'
      $until = [DateTime]::UtcNow.AddSeconds(60)
      $workbookReady = $false
      do {
        if (Test-Path -LiteralPath $SavedPath -PathType Leaf) {
          try {
            $book = [IO.Compression.ZipFile]::OpenRead($SavedPath)
            try {
              if ($null -eq $book.GetEntry('xl/workbook.xml')) { throw 'Wrong file type' }
              $workbookReady = $true
            } finally { $book.Dispose() }
          } catch { $workbookReady = $false }
        }
        if (-not $workbookReady) { Start-Sleep -Milliseconds 400 }
      } while (-not $workbookReady -and [DateTime]::UtcNow -lt $until)
      if (-not $workbookReady) { throw 'Excel workbook was not published.' }
      $after = Send-ProbeCommand @('xlsx-state',$firstLabel,$rows) 125
      Add-Check 'no schedule change on successful export' $state.schedule $after.schedule
    } else {
      $clean = $state
      Add-Check 'before edit: clean document' $false $clean.needsSaving
      Add-Check 'before edit: committed task name' $firstLabel $clean.committedTaskName
      $null = Send-ProbeCommand @('edit', $firstLabel, 'Field.name', $changedLabel)
      $state = Send-ProbeCommand @('xlsx-state',$changedLabel,$rows) 125
      Add-Check 'edited same live document' $clean.documentIdentity $state.documentIdentity
      Add-Check 'committed task name in Gantt model' $changedLabel $state.committedTaskName
      Add-Fact 'project-only dirty flag after task edit' $state.projectOnlyDirty
      Add-Check 'visible edit marks group dirty' $true $state.groupDirty
      Add-Check 'visible edit needs saving on close' $true $state.needsSaving
      Add-Check 'edit retains original binding' $inputFile $state.binding
      $expected = if ($Case -eq 'ccpm') {
        'XLSX cannot save CCPM settings, a CCPM baseline, or buffer history. The destination was not changed. Save as MPO to keep this information.'
      } else {
        'The XLSX was not saved because the workbook could not be verified for reopening. The destination was not changed. Save a copy in MPO format instead.'
      }
      foreach ($kind in @('new','existing')) {
        $target = Join-Path $root "$Case-$kind.xlsx"
        if (Test-Path -LiteralPath $target) { throw 'Unexpected pre-existing QA target' }
        if ($kind -eq 'existing') {
          Copy-Item -LiteralPath (Join-Path $root 'small.xlsx') -Destination $target
          $before = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash
          $purpose = 'Replace seeded XLSX'
        } else { $purpose = 'Save to unused XLSX path' }
        $null = Send-ProbeCommand @('backstage','saveAs','RibbonSaveProjectAs')
        Invoke-NativeFilePicker -Path $target -Purpose $purpose
        $alert = Send-ProbeCommand @('xlsx-error',$expected) 130
        Add-Check "$kind : displayed refusal and MPO guidance" $expected $alert.message
        $after = Send-ProbeCommand @('xlsx-state',$changedLabel,$rows) 125
        Add-Check "$kind : same document" $state.documentIdentity $after.documentIdentity
        Add-Check "$kind : committed task name" $changedLabel $after.committedTaskName
        Add-Fact "$kind : project-only dirty flag" $after.projectOnlyDirty
        Add-Check "$kind : still group dirty" $true $after.groupDirty
        Add-Check "$kind : still needs saving on close" $true $after.needsSaving
        Add-Check "$kind : original file binding" $state.binding $after.binding
        Add-Check "$kind : edits, dates, assignments unchanged" $state.schedule $after.schedule
        if ($Case -eq 'ccpm') { Add-Check "$kind : CCPM setting" '0.42' $after.fraction }
        if ($kind -eq 'existing') {
          Add-Check 'existing workbook SHA-256 preserved' $before (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash
        } else {
          Add-Check 'absent path still absent' $false (Test-Path -LiteralPath $target)
        }
        Add-Check 'source MPO bytes preserved' $inputHash (Get-FileHash -LiteralPath $inputFile -Algorithm SHA256).Hash
      }
      $null = Send-ProbeCommand @('backstage','saveAs','RibbonSaveProjectAs')
      Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Save edits as separate MPO'
      $meta = Wait-SavedMpo $SavedPath 90
      Add-Check 'saved from installed version' $MsiProductVersion $meta.applicationVersion
    }
    $script:extra['schedule'] = $state.schedule
    $script:extra['savedSha256'] = (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
    $script:extra['sourceSha256'] = $inputHash
  } else {
    $first = Get-Content -LiteralPath (Join-Path $evidence "journey-$Case-first.json") -Raw | ConvertFrom-Json
    Add-Check 'fresh process: full schedule, units and assignments' $first.details.schedule $state.schedule
    Add-Check 'fresh process: source bytes unchanged' $first.details.sourceSha256 $inputHash
    Add-Check 'after reopening: saved SHA-256' $FirstSavedSha256 (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash
  }
  Stop-ApplicationWindow
  Add-Check 'after exit: input bytes unchanged' $inputHash (Get-FileHash -LiteralPath $inputFile -Algorithm SHA256).Hash
  Test-PendingFailures
} catch {
  $script:steps.Add([ordered]@{ step = 'journey failure'; observed = $_.Exception.Message; passed = $false })
  try { $null = Send-ProbeCommand @('dump', 'failure') 15 } catch { }
  Save-FailureEvidence $_.Exception.Message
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

param(
 [Parameter(Mandatory)][string]$Msi,
 [Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{64}$')][string]$ExpectedMsiHash,
 [Parameter(Mandatory)][string]$InstalledExe,
 [Parameter(Mandatory)][string]$FixtureA,
 [Parameter(Mandatory)][string]$FixtureB,
 [Parameter(Mandatory)][string]$TitleA,
 [Parameter(Mandatory)][string]$TitleB,
 [Parameter(Mandatory)][string]$Evidence,
 [Parameter(Mandatory)][switch]$DisposableInteractiveRunner
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not $IsWindows -or -not $DisposableInteractiveRunner -or -not [Environment]::UserInteractive) { throw 'Requires disposable interactive Windows.' }
$me = Get-Process -Id $PID
if (-not @(Get-Process explorer -ErrorAction SilentlyContinue | Where-Object SessionId -eq $me.SessionId).Count) { throw 'Explorer is not running in the current session.' }
$exe = (Get-Item -LiteralPath $InstalledExe).FullName
$a = (Get-Item -LiteralPath $FixtureA).FullName
$b = (Get-Item -LiteralPath $FixtureB).FullName
if ($a -eq $b -or [IO.Path]::GetExtension($a) -ne '.mpo' -or [IO.Path]::GetExtension($b) -ne '.mpo' -or
    [string]::IsNullOrWhiteSpace($TitleA) -or [string]::IsNullOrWhiteSpace($TitleB) -or $TitleA.Contains($TitleB) -or $TitleB.Contains($TitleA)) { throw 'Use two distinct MPOs and independent title markers.' }
function Hash([string]$Path) { (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash }
if ((Hash $Msi) -ne $ExpectedMsiHash) { throw 'Wrong MSI bytes.' }
$beforeA = Hash $a
$beforeB = Hash $b
function AppProcesses {
 Get-Process -Name ([IO.Path]::GetFileNameWithoutExtension($exe)) -ErrorAction SilentlyContinue |
  Where-Object { $_.SessionId -eq $me.SessionId -and $_.Path -eq $exe }
}
Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
public static class Qa2141Windows {
  public sealed class Window { public IntPtr Handle; public int Pid; public string Caption; }
  private delegate bool Callback(IntPtr h, IntPtr arg);
  [DllImport("user32.dll")] private static extern bool EnumWindows(Callback cb, IntPtr arg);
  [DllImport("user32.dll")] private static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern int GetWindowText(IntPtr h, StringBuilder text, int cap);
  [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr h, out int pid);
  [DllImport("user32.dll", SetLastError=true)] private static extern bool PostMessage(IntPtr h, uint message, IntPtr w, IntPtr l);
  public static Window[] Snapshot() {
    var list = new List<Window>();
    if (!EnumWindows((h,x) => {
      if (!IsWindowVisible(h)) return true;
      var text = new StringBuilder(1024);
      if (GetWindowText(h,text,text.Capacity) == 0) return true;
      int pid; GetWindowThreadProcessId(h,out pid);
      list.Add(new Window { Handle=h, Pid=pid, Caption=text.ToString() });
      return true;
    }, IntPtr.Zero)) throw new InvalidOperationException("EnumWindows failed.");
    return list.ToArray();
  }
  [DllImport("user32.dll")] private static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] private static extern bool IsWindowEnabled(IntPtr h);
  [DllImport("user32.dll")] private static extern IntPtr GetWindow(IntPtr h, uint cmd);
  public static bool Active(IntPtr h, int expectedPid) {
    int pid;
    return GetForegroundWindow()==h && IsWindowVisible(h) && IsWindowEnabled(h) &&
      GetWindow(h,4)==IntPtr.Zero && GetWindowThreadProcessId(h,out pid)!=0 && pid==expectedPid;
  }
  public static bool RequestClose(IntPtr h, int expectedPid) {
    return Active(h,expectedPid) &&
      PostMessage(h,0x0010,IntPtr.Zero,IntPtr.Zero);
  }
}
'@
function OwnedWindows {
 $owners = @{}
 foreach ($p in @(AppProcesses)) { $owners[$p.Id] = $p }
 foreach ($w in [Qa2141Windows]::Snapshot()) {
  if ($owners.ContainsKey($w.Pid)) { [pscustomobject]@{ Window=$w; Process=$owners[$w.Pid] } }
 }
}
function Write-Stage($Record) {
 ConvertTo-Json -InputObject $Record -Depth 5 -Compress |
  Add-Content -LiteralPath "$Evidence.jsonl" -Encoding utf8
}
function Observe([string]$Marker) {
 $clock = [Diagnostics.Stopwatch]::StartNew()
 do {
  $windows = @(OwnedWindows | Where-Object { $_.Window.Caption.Contains($Marker) })
  if ($windows.Count -eq 1) { return $windows[0] }
  if ($windows.Count -gt 1) { throw "Ambiguous title: $Marker" }
  Start-Sleep -Milliseconds 250
 } while ($clock.Elapsed.TotalSeconds -lt 60)
 throw "Installed process never displayed: $Marker"
}
function EvidenceRow([string]$Step, $Observation) {
 $p = $Observation.Process
 [ordered]@{ step=$Step; utc=[DateTime]::UtcNow.ToString('o'); pid=$p.Id; started=$p.StartTime.ToUniversalTime().ToString('o'); title=$Observation.Window.Caption; hwnd=$Observation.Window.Handle.ToInt64(); path=$p.Path }
}
$shell = New-Object -ComObject Shell.Application
function ShellOpen([string]$Path) {
 $dir = $shell.NameSpace([IO.Path]::GetDirectoryName($Path))
 if ($null -eq $dir) { throw 'Explorer namespace unavailable.' }
 $item = $dir.ParseName([IO.Path]::GetFileName($Path))
 if ($null -eq $item) { throw 'Explorer item not found.' }
 $item.InvokeVerb('open')
}
function SameWindowIdentity($Left, $Right) {
 return ($Left.Window.Handle -eq $Right.Window.Handle -and $Left.Process.Id -eq $Right.Process.Id -and
         $Left.Process.StartTime.Ticks -eq $Right.Process.StartTime.Ticks -and $Left.Process.SessionId -eq $Right.Process.SessionId -and $Left.Process.Path -ieq $Right.Process.Path)
}
function SameFrame($Left, $Right) {
 return ((SameWindowIdentity $Left $Right) -and $Left.Window.Caption -ceq $Right.Window.Caption)
}
function CaptureUnexpected {
 # Never capture the desktop. Print only a revalidated installed-app HWND.
 foreach ($o in @(OwnedWindows)) {
  $row = EvidenceRow 'shutdown-window' $o
  Write-Stage $row
  $png = "$Evidence.$($row.pid).$($row.hwnd).png"
  $job = Start-Job -ArgumentList $row.pid,$row.started,$row.hwnd,$row.path,$me.SessionId,$png -ScriptBlock {
   param($ownerId,$started,$handle,$path,$session,$png)
   $ErrorActionPreference = 'Stop'
   Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class Qa2141Capture {
 public struct Rect { public int Left, Top, Right, Bottom; }
 [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out Rect r);
 [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr dc, uint flags);
 [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out int pid);
}
'@
   $h = [IntPtr]::new([long]$handle)
   function CheckOwner {
    $p = Get-Process -Id $ownerId
    $id = 0
    if (-not [Qa2141Capture]::GetWindowThreadProcessId($h,[ref]$id) -or $id -ne $ownerId -or
        $p.SessionId -ne $session -or $p.Path -ine $path -or $p.StartTime.ToUniversalTime().ToString('o') -ne $started) {
     throw 'Diagnostic window identity changed.'
    }
   }
   try {
    Add-Type -AssemblyName System.Drawing
    CheckOwner
    $r = New-Object 'Qa2141Capture+Rect'
    if (-not [Qa2141Capture]::GetWindowRect($h,[ref]$r)) { throw 'No bounds' }
    $w = $r.Right - $r.Left; $height = $r.Bottom - $r.Top
    if ($w -gt 8192 -or $height -gt 8192) { throw 'Unexpected dimensions' }
    $bmp = [Drawing.Bitmap]::new($w,$height)
    try {
     $g = [Drawing.Graphics]::FromImage($bmp)
     try {
      $dc = $g.GetHdc()
      try {
       CheckOwner
       if (-not [Qa2141Capture]::PrintWindow($h,$dc,2)) { throw 'PrintWindow failed' }
      } finally { $g.ReleaseHdc($dc) }
     } finally { $g.Dispose() }
     CheckOwner
     $bmp.Save($png,[Drawing.Imaging.ImageFormat]::Png)
     "image=$png"
    } finally { $bmp.Dispose() }
   } catch { "capture-error=$_" }
   try {
    Add-Type -AssemblyName @('UIAutomationClient','UIAutomationTypes')
    CheckOwner
    $root = [Windows.Automation.AutomationElement]::FromHandle($h)
    $walk = [Windows.Automation.TreeWalker]::RawViewWalker
    $todo = [Collections.Generic.Queue[object]]::new()
    $todo.Enqueue($root)
    $budget = 128
    while ($todo.Count -and $budget -gt 0) {
     $node = $todo.Dequeue()
     $budget--
     if ($node.Current.ProcessId -ne $ownerId) { continue }
     "$($node.Current.ControlType.ProgrammaticName): $($node.Current.Name) $($node.Current.HelpText)"
     $child = $walk.GetFirstChild($node)
     while ($null -ne $child -and $todo.Count -lt $budget) {
      $todo.Enqueue($child)
      $child = $walk.GetNextSibling($child)
     }
    }
   } catch { "accessibility-error=$_" }
  }
  $done = Wait-Job $job -Timeout 12
  Write-Stage @{step='window-diagnostics'; hwnd=$row.hwnd; timedOut=($null -eq $done); details=@(Receive-Job $job -ErrorAction Continue)}
  if ($done) { Remove-Job $job }
 }
}
function CloseOne($Target, $Keep) {
 # jpackage may leave a launcher parent. Wait for the complete B-only process
 # delta to disappear, never sending messages to non-window/launcher processes.
 $clock = [Diagnostics.Stopwatch]::StartNew()
 $posted = $false
 $ready = 0
 $sawBlankFrame = $false
 do {
  $windows = @(OwnedWindows)
  $frame = $null
  $survivor = $null
  foreach ($o in $windows) {
   if (SameFrame $o $Target) { $frame = $o }
   elseif ($posted -and $o.Window.Caption -ceq 'microProject' -and (SameWindowIdentity $o $Target)) {
    # The document can detach before its top-level frame is disposed. This is
    # neither a modal nor exit evidence; wait for exact process and HWND exit.
    $frame = $o
    if (-not $sawBlankFrame) {
     Write-Stage (EvidenceRow 'post-close-empty-frame' $o)
     $sawBlankFrame = $true
    }
   }
   elseif ($null -ne $Keep -and (SameFrame $o $Keep)) { $survivor = $o }
   else { throw "Unexpected installed window: $($o.Window.Caption)" }
  }
  if ($null -ne $Keep -and ($null -eq $survivor -or $Keep.Process.HasExited)) { throw 'A disappeared while B was open or closing.' }
  if (-not $posted) {
   if ($null -eq $frame -or $Target.Process.HasExited) { throw 'Expected frame disappeared before close.' }
   if ([Qa2141Windows]::Active($frame.Window.Handle,$frame.Process.Id)) { $ready++ } else { $ready = 0 }
   if ($ready -ge 5) {
    $row = EvidenceRow 'wm-close-posted' $frame
    $p = $frame.Process
    $p.Refresh()
    if ($p.HasExited -or $p.SessionId -ne $me.SessionId -or $p.Path -ine $exe -or
        -not [Qa2141Windows]::RequestClose($frame.Window.Handle,$p.Id)) { throw 'Active document close refused.' }
    $posted = $true
    Write-Stage $row
   }
  } elseif ($Target.Process.HasExited -and $null -eq $frame) {
   $pending = @(AppProcesses | Where-Object { $null -eq $Keep -or $aOwners -notcontains "$($_.Id):$($_.StartTime.Ticks)" })
   if (-not $pending.Count) {
    Write-Stage @{step='normal-exit-observed'; pid=$Target.Process.Id; utc=[DateTime]::UtcNow.ToString('o')}
    return
   }
  }
  Start-Sleep -Milliseconds 250
 } while ($clock.Elapsed.TotalSeconds -lt 30)
 Write-Stage @{step='shutdown-timeout'; posted=$posted; remaining=@(AppProcesses | ForEach-Object Id)}
 throw 'No stable active document or normal exit within deadline.'
}
if (@(AppProcesses).Count) { throw 'Installed process already running; baseline is not clean.' }
$rows = [Collections.Generic.List[object]]::new()
try {
 ShellOpen $a
 $first = Observe $TitleA
 $rows.Add((EvidenceRow 'shell-cold-A' $first)); Write-Stage $rows[-1]
 $aOwners = @(AppProcesses | ForEach-Object { "$($_.Id):$($_.StartTime.Ticks)" })
 ShellOpen $b
 $second = Observe $TitleB
 Write-Stage @{step='A-pid-observation-only'; alive=(-not $first.Process.HasExited); documentContinuityVerified=$false}
 $rows.Add((EvidenceRow 'shell-while-running-B' $second)); Write-Stage $rows[-1]
 if ($second.Process.Id -eq $first.Process.Id) { throw 'Different window topology; cannot verify independent exit.' }
 Write-Stage (EvidenceRow 'A-visible-with-B' (@(OwnedWindows | Where-Object { SameFrame $_ $first })[0]))
 CloseOne $second $first
 CloseOne $first $null
 ShellOpen $a
 $third = Observe $TitleA
 if ($third.Process.Id -eq $rows[0].pid -and $third.Process.StartTime.ToUniversalTime().ToString('o') -eq $rows[0].started) { throw 'A reopen did not start a new process.' }
 $rows.Add((EvidenceRow 'shell-restart-same-user-A' $third)); Write-Stage $rows[-1]
 CloseOne $third $null
 if ((Hash $a) -ne $beforeA -or (Hash $b) -ne $beforeB -or (Hash $Msi) -ne $ExpectedMsiHash) { throw 'Fixture or installer bytes changed.' }
 [ordered]@{msiSha256=$ExpectedMsiHash; fixtureASha256=$beforeA; fixtureBSha256=$beforeB; session=$me.SessionId; languageVerified=$false; observations=$rows.ToArray()} |
  ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Evidence -Encoding utf8
} catch {
 $failure = $_
 Write-Stage @{step='primary-failure'; message=$failure.ToString()}
 # No additional close attempts after a failure: avoid masking it or repeating interactions.
 try { CaptureUnexpected } catch { Write-Warning "Window diagnostics failed: $_" }
 throw $failure
}

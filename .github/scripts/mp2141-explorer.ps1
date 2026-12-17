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
  public static bool RequestClose(IntPtr h, int expectedPid) {
    int pid;
    return GetWindowThreadProcessId(h,out pid)!=0 && pid==expectedPid &&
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
function CloseInstalled {
 $clock = [Diagnostics.Stopwatch]::StartNew()
 $requested = @{}
 while (@(AppProcesses).Count) {
  foreach ($w in @(OwnedWindows)) {
   $p = $w.Process
   # Do not close unrelated owned modal dialogs or non-document windows.
   if (-not ($w.Window.Caption.Contains($TitleA) -or $w.Window.Caption.Contains($TitleB))) { continue }
   $key = "$($p.Id):$($p.StartTime.Ticks):$($w.Window.Handle)"
   if ($requested.ContainsKey($key)) { continue }
   $p.Refresh()
   if ($p.HasExited -or $p.SessionId -ne $me.SessionId -or $p.Path -ine $exe) { continue }
   if ([Qa2141Windows]::RequestClose($w.Window.Handle,$p.Id)) {
    $requested[$key] = $true
    Write-Stage (EvidenceRow 'wm-close-posted' $w)
   }
  }
  if ($clock.Elapsed.TotalSeconds -gt 30) {
   $remaining = @(AppProcesses | ForEach-Object Id)
   Write-Stage @{step='shutdown-timeout'; remaining=$remaining; captioned=@(OwnedWindows | ForEach-Object { $_.Window.Caption })}
   throw 'Normal exit did not finish.'
  }
  Start-Sleep -Milliseconds 250
 }
 Write-Stage @{step='normal-exit-observed'; requested=$requested.Count}
}
if (@(AppProcesses).Count) { throw 'Installed process already running; baseline is not clean.' }
$rows = [Collections.Generic.List[object]]::new()
try {
 ShellOpen $a
 $first = Observe $TitleA
 $rows.Add((EvidenceRow 'shell-cold-A' $first)); Write-Stage $rows[-1]
 ShellOpen $b
 $second = Observe $TitleB
 Write-Stage @{step='A-pid-observation-only'; alive=(-not $first.Process.HasExited); documentContinuityVerified=$false}
 $rows.Add((EvidenceRow 'shell-while-running-B' $second)); Write-Stage $rows[-1]
 CloseInstalled
 ShellOpen $a
 $third = Observe $TitleA
 if ($third.Process.Id -eq $rows[0].pid -and $third.Process.StartTime.ToUniversalTime().ToString('o') -eq $rows[0].started) { throw 'A reopen did not start a new process.' }
 $rows.Add((EvidenceRow 'shell-restart-same-user-A' $third)); Write-Stage $rows[-1]
 CloseInstalled
 if ((Hash $a) -ne $beforeA -or (Hash $b) -ne $beforeB -or (Hash $Msi) -ne $ExpectedMsiHash) { throw 'Fixture or installer bytes changed.' }
 [ordered]@{msiSha256=$ExpectedMsiHash; fixtureASha256=$beforeA; fixtureBSha256=$beforeB; session=$me.SessionId; languageVerified=$false; observations=$rows.ToArray()} |
  ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Evidence -Encoding utf8
} catch {
 $failure = $_
 Write-Stage @{step='primary-failure'; message=$failure.ToString()}
 # No additional close attempts after a failure: avoid masking it or repeating interactions.
 throw $failure
}

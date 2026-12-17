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
function Observe([string]$Marker) {
 $clock = [Diagnostics.Stopwatch]::StartNew()
 do {
  $windows = @(AppProcesses | Where-Object { $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle.Contains($Marker) })
  if ($windows.Count -eq 1) { return $windows[0] }
  if ($windows.Count -gt 1) { throw "Ambiguous title: $Marker" }
  Start-Sleep -Milliseconds 250
 } while ($clock.Elapsed.TotalSeconds -lt 60)
 throw "Installed process never displayed: $Marker"
}
function EvidenceRow([string]$Step, $Process) {
 [ordered]@{ step=$Step; utc=[DateTime]::UtcNow.ToString('o'); pid=$Process.Id; started=$Process.StartTime.ToUniversalTime().ToString('o'); title=$Process.MainWindowTitle; path=$Process.Path }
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
 foreach ($p in @(AppProcesses)) {
  if (-not $p.CloseMainWindow()) { throw "No normal close for PID $($p.Id)." }
 }
 $clock = [Diagnostics.Stopwatch]::StartNew()
 while (@(AppProcesses).Count) {
  if ($clock.Elapsed.TotalSeconds -gt 30) { throw 'Normal exit did not finish.' }
  Start-Sleep -Milliseconds 250
 }
}
if (@(AppProcesses).Count) { throw 'Installed process already running; baseline is not clean.' }
$rows = [Collections.Generic.List[object]]::new()
try {
 ShellOpen $a
 $first = Observe $TitleA
 $rows.Add((EvidenceRow 'shell-cold-A' $first))
 ShellOpen $b
 $second = Observe $TitleB
 $rows.Add([ordered]@{step='A-process-observation-only'; pid=$first.Id; stillRunning=(-not $first.HasExited); documentContinuityVerified=$false})
 $rows.Add((EvidenceRow 'shell-while-running-B' $second))
 CloseInstalled
 ShellOpen $a
 $third = Observe $TitleA
 if ($third.Id -eq $first.Id -and $third.StartTime -eq $first.StartTime) { throw 'A reopen did not start a new process.' }
 $rows.Add((EvidenceRow 'shell-restart-same-user-A' $third))
 CloseInstalled
 if ((Hash $a) -ne $beforeA -or (Hash $b) -ne $beforeB -or (Hash $Msi) -ne $ExpectedMsiHash) { throw 'Fixture or installer bytes changed.' }
 [ordered]@{msiSha256=$ExpectedMsiHash; fixtureASha256=$beforeA; fixtureBSha256=$beforeB; session=$me.SessionId; languageVerified=$false; observations=$rows.ToArray()} |
  ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Evidence -Encoding utf8
} catch {
 $failure = $_
 try { CloseInstalled } catch { Write-Warning $_ }
 throw $failure
}

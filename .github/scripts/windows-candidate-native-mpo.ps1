# Optional #2141 evidence only. Called inside the disposable candidate MSI installation.
function Invoke-NativeMpoAssociation {
  param([string] $PackageRoot, [string] $Workspace, [string] $Evidence,
        [string] $UiHash, [string] $ProbeJar, [string] $Fixture)
  if ($env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or
      $env:RUNNER_OS -cne 'Windows' -or $env:RUNNER_ARCH -cne 'X64' -or -not $IsWindows) {
    throw 'Native association evidence requires the disposable hosted Windows x64 candidate.'
  }
  . (Join-Path $PSScriptRoot 'installed-journey-expectations.ps1')
  if (-not ('CandidateMpoAssociation' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;
public static class CandidateMpoAssociation {
    [DllImport("shlwapi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    private static extern int AssocQueryStringW(uint flags, uint str, string assoc, string extra,
        StringBuilder output, ref uint chars);
    // ASSOCSTR_EXECUTABLE=2; ASSOCF_NOFIXUPS|ASSOCF_NOTRUNCATE=0x120. Query the effective open verb without fixups.
    public static string Executable() {
        uint chars=32768;
        var output=new StringBuilder((int)chars);
        int hr=AssocQueryStringW(0x120, 2, ".mpo", "open", output, ref chars);
        if (hr != 0 || output.Length == 0) throw new InvalidOperationException("No effective .mpo open executable, HRESULT=" + hr);
        return output.ToString();
    }
}
'@
  }
  $exe = (Get-Item -LiteralPath (Join-Path $PackageRoot 'microProject.exe')).FullName
  $ui = Join-Path $PackageRoot 'app\microproject_ui.jar'
  if ((Get-FileHash -LiteralPath $ui -Algorithm SHA256).Hash -cne $UiHash) { throw 'Association candidate UI jar differs.' }
  $handler = [CandidateMpoAssociation]::Executable()
  if ([IO.Path]::GetFullPath($handler) -ine $exe) { throw "Effective .mpo handler is not the exact candidate executable: $handler" }
  if (@(Get-CimInstance -ClassName Win32_Process -Filter "Name = 'microProject.exe'" |
      Where-Object { $_.ExecutablePath -ieq $exe }).Count -ne 0) {
    throw 'Candidate process was already running before the cold association check.'
  }
  $scope = Join-Path $Workspace 'native-mpo-association'
  $probe = Join-Path $scope 'probe'
  $inputFile = Join-Path $scope 'Native association plan with spaces.mpo'
  $local = Join-Path $scope 'local'
  $roaming = Join-Path $scope 'roaming'
  $temp = Join-Path $scope 'tmp'
  New-Item -ItemType Directory -Path $scope,$probe,$local,$roaming,$temp -Force | Out-Null
  Copy-Item -LiteralPath $Fixture -Destination $inputFile
  $beforeHash = (Get-FileHash -LiteralPath $inputFile -Algorithm SHA256).Hash
  $beforeTime = (Get-Item -LiteralPath $inputFile).LastWriteTimeUtc
  if ($beforeHash -cne (Get-FileHash -LiteralPath $Fixture -Algorithm SHA256).Hash) { throw 'Association fixture copy differs from the pinned source.' }
  $proof = [ordered]@{route='native Windows ShellExecute .mpo open'; effectiveHandler=$handler;
    expectedExecutable=$exe; executableSha256=(Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash;
    uiJarSha256=$UiHash; inputPath=$inputFile; beforeSha256=$beforeHash; beforeLastWriteUtc=$beforeTime.ToString('o'); passed=$false}
  $launcher = $null
  $windowProcess = $null
  $ownsLauncher = $false
  try {
    $values = @{LOCALAPPDATA=$local; APPDATA=$roaming; TEMP=$temp; TMP=$temp;
      JAVA_TOOL_OPTIONS=('"-Xbootclasspath/a:{0}" -Djavax.accessibility.assistive_technologies=LegacyMpoProbe "-Dmicroproject.legacyProbe.directory={1}"' -f $ProbeJar,$probe)}
    $prior = @{}
    foreach ($key in $values.Keys) { $prior[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
    try {
      foreach ($key in $values.Keys) { [Environment]::SetEnvironmentVariable($key,$values[$key],'Process') }
      $start = [Diagnostics.ProcessStartInfo]::new($inputFile)
      $start.UseShellExecute = $true
      $start.Verb = 'open'
      $start.WorkingDirectory = $scope
      $issued = [DateTime]::UtcNow
      $launcher = [Diagnostics.Process]::Start($start)
    } finally {
      foreach ($key in $prior.Keys) { [Environment]::SetEnvironmentVariable($key,$prior[$key],'Process') }
    }
    if ($null -eq $launcher) { throw 'ShellExecute did not return a process; no explicit launcher fallback.' }
    $null = $launcher.Handle
    $launcherStart = $launcher.StartTime.ToUniversalTime()
    $launcherRow = @(Get-CimInstance -ClassName Win32_Process -Filter "ProcessId = $($launcher.Id)")
    if ($launcherRow.Count -ne 1 -or $launcherRow[0].ExecutablePath -ine $exe -or
        -not (Test-CandidateProcessBirth $launcherRow[0].CreationDate $launcherStart) -or
        $launcherStart -lt $issued.AddMilliseconds(-1)) {
      throw 'ShellExecute did not return the newly owned exact candidate executable.'
    }
    $ownsLauncher = $true
    $proof.launcherPid = $launcher.Id
    $proof.launcherStartUtc = $launcherStart.ToString('o')
    $deadline = [DateTime]::UtcNow.AddSeconds(55)
    while ($null -eq $windowProcess -and [DateTime]::UtcNow -lt $deadline) {
      if ($launcher.HasExited) { throw 'Association launcher exited before its candidate window.' }
      $rows = @(Get-CimInstance -ClassName Win32_Process -OperationTimeoutSec 5 -Filter "ProcessId = $($launcher.Id) OR ParentProcessId = $($launcher.Id)")
      foreach ($row in (Select-CandidateProcessRows $launcher.Id $launcherStart $exe $rows)) {
        $candidate = Get-Process -Id $row.ProcessId -ErrorAction SilentlyContinue
        if ($null -eq $candidate) { continue }
        try {
          $candidate.Refresh()
          if ($candidate.HasExited) { continue }
          $null = $candidate.Handle
          if (Test-CandidateWindowEvidence $row $candidate.Id $($candidate.StartTime.ToUniversalTime()) $candidate.MainWindowHandle $candidate.MainWindowTitle) {
            $windowProcess = $candidate
            break
          }
        } finally { if (-not [object]::ReferenceEquals($candidate,$windowProcess)) { $candidate.Dispose() } }
      }
      if ($null -eq $windowProcess) { Start-Sleep -Milliseconds 250 }
    }
    if ($null -eq $windowProcess) { throw 'No owned association window.' }
    $proof.windowPid = $windowProcess.Id
    $proof.windowStartUtc = $windowProcess.StartTime.ToUniversalTime().ToString('o')
    $proof.windowHandle = $windowProcess.MainWindowHandle.ToInt64()
    $readyFile = Join-Path $probe 'ready.json'
    $deadline = [DateTime]::UtcNow.AddSeconds(25)
    while (-not (Test-Path -LiteralPath $readyFile) -and [DateTime]::UtcNow -lt $deadline) {
      if ($windowProcess.HasExited) { throw 'Association window exited before probe startup.' }
      Start-Sleep -Milliseconds 100
    }
    if (-not (Test-Path -LiteralPath $readyFile)) { throw 'Shell activation did not inherit test observer; no native result.' }
    $ready = Get-Content -LiteralPath $readyFile -Raw | ConvertFrom-Json
    if ([int]$ready.pid -ne $windowProcess.Id -or $ready.zoneId -cne 'Asia/Tokyo') { throw 'Native association observer ownership/zone mismatch.' }
    $command = Join-Path $probe 'command.pending'
    [IO.File]::WriteAllLines($command, [string[]]@('observe-association',$inputFile,$LegacyPredecessor,$LegacySuccessor), [Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $command -Destination (Join-Path $probe 'command.txt')
    $resultFile = Join-Path $probe 'result.json'
    $deadline = [DateTime]::UtcNow.AddSeconds(75)
    while (-not (Test-Path -LiteralPath $resultFile) -and [DateTime]::UtcNow -lt $deadline) {
      if ($windowProcess.HasExited) { throw 'Association window exited during observation.' }
      Start-Sleep -Milliseconds 100
    }
    if (-not (Test-Path -LiteralPath $resultFile)) { throw 'Association observer did not return a receipt.' }
    $result = Get-Content -LiteralPath $resultFile -Raw | ConvertFrom-Json
    if ($result.passed -ne $true -or [int]$result.pid -ne $windowProcess.Id -or $result.commandId -cne 'observe-association' -or
        [IO.Path]::GetFullPath($result.boundPath) -ine $inputFile) { throw 'Association document identity/observer receipt mismatch.' }
    foreach ($expected in @(@{name=$LegacyPredecessor; start=$LegacyExpected.openedPredecessorStart},@{name=$LegacySuccessor; start=$LegacyExpected.openedSuccessorStart})) {
      $match = @($result.rows | Where-Object { $_.name -ceq $expected.name })
      if ($match.Count -ne 1 -or $match[0].startDate -cne $expected.start) { throw "Association visible task/date mismatch: $($expected.name)" }
    }
    $proof.document = $result
    $requested = $windowProcess.CloseMainWindow()
    if (-not $windowProcess.WaitForExit(30000)) { throw 'Associated document did not close normally.' }
    Assert-JourneyNormalExit $requested $windowProcess.ExitCode
    $proof.normalExit = $true
    $proof.passed = $true
  } finally {
    try {
      if ($null -ne $windowProcess -and -not $windowProcess.HasExited) { $null = $windowProcess.CloseMainWindow(); Stop-OwnedCandidateProcess $windowProcess }
      if ($ownsLauncher -and -not $launcher.HasExited) { Stop-OwnedCandidateProcess $launcher }
      $proof.cleanupCompleted = $true
    } catch {
      $proof.passed = $false
      throw
    } finally {
      if ($null -ne $windowProcess) { $windowProcess.Dispose() }
      if ($null -ne $launcher) { $launcher.Dispose() }
      $proof.afterSha256 = (Get-FileHash -LiteralPath $inputFile -Algorithm SHA256).Hash
      $proof.afterLastWriteUtc = (Get-Item -LiteralPath $inputFile).LastWriteTimeUtc.ToString('o')
      if ($proof.afterSha256 -cne $beforeHash -or $proof.afterLastWriteUtc -cne $beforeTime.ToString('o')) { $proof.passed=$false }
      $proof | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath (Join-Path $Evidence 'native-mpo-association.json')
      foreach ($name in @('ready.json','result.json')) {
        $p = Join-Path $probe $name
        if (Test-Path -LiteralPath $p -PathType Leaf) { Copy-Item -LiteralPath $p -Destination (Join-Path $Evidence "native-mpo-association-$name") }
      }
      if ($proof.afterSha256 -cne $beforeHash -or $proof.afterLastWriteUtc -cne $beforeTime.ToString('o')) { throw 'Association input content or timestamp changed.' }
    }
  }
}

# Disposable hosted #2141 evidence only; never modifies the association or publishes packages.
function Invoke-NativeWarmMpoAssociation {
  param([string] $PackageRoot, [string] $Workspace, [string] $Evidence,
        [string] $UiHash, [string] $ProbeJar, [string] $Fixture)
  if ($env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or
      $env:RUNNER_OS -cne 'Windows' -or $env:RUNNER_ARCH -cne 'X64' -or -not $IsWindows) {
    throw 'Warm association evidence requires the disposable hosted Windows x64 candidate.'
  }
  . (Join-Path $PSScriptRoot 'installed-journey-expectations.ps1')
  if (-not ('CandidateWarmMpoAssociation' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;
public static class CandidateWarmMpoAssociation {
    [DllImport("shlwapi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    private static extern int AssocQueryStringW(uint flags, uint str, string assoc, string extra,
        StringBuilder output, ref uint chars);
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
  if ((Get-FileHash -LiteralPath (Join-Path $PackageRoot 'app\microproject_ui.jar') -Algorithm SHA256).Hash -cne $UiHash) {
    throw 'Association candidate UI jar differs.'
  }
  $handler = [CandidateWarmMpoAssociation]::Executable()
  if ([IO.Path]::GetFullPath($handler) -ine $exe) { throw "Effective .mpo handler is not the exact candidate executable: $handler" }
  if (@(Get-CimInstance -ClassName Win32_Process -Filter "Name = 'microProject.exe'" |
      Where-Object { $_.ExecutablePath -ieq $exe }).Count -ne 0) {
    throw 'Unowned candidate process already exists.'
  }
  $scope = Join-Path $Workspace 'native-warm-mpo-association'
  $sharedProfile = Join-Path $scope 'profile'
  $local = Join-Path $sharedProfile 'local'
  $roaming = Join-Path $sharedProfile 'roaming'
  $temp = Join-Path $sharedProfile 'tmp'
  $aPath = Join-Path $scope 'First association input with spaces.mpo'
  $bPath = Join-Path $scope 'Second association input with spaces.mpo'
  $aProbe = Join-Path $scope 'probe-a'
  $bProbe = Join-Path $scope 'probe-b'
  New-Item -ItemType Directory -Path $scope,$sharedProfile,$local,$roaming,$temp,$aProbe,$bProbe | Out-Null
  $pinned = (Get-FileHash -LiteralPath $Fixture -Algorithm SHA256).Hash
  $inputs = @{}
  foreach ($path in @($aPath,$bPath)) {
    Copy-Item -LiteralPath $Fixture -Destination $path
    $hash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
    if ($hash -cne $pinned) { throw 'Fixture copy does not match its pinned input.' }
    $inputs[$path] = [ordered]@{beforeSha256=$hash; beforeLastWriteUtc=(Get-Item -LiteralPath $path).LastWriteTimeUtc.ToString('o')}
  }
  $proof = [ordered]@{route='two consecutive native Windows ShellExecute .mpo opens while first remains live';
    effectiveHandler=$handler; expectedExecutable=$exe; executableSha256=(Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash;
    uiJarSha256=$UiHash; sharedProcessProfile=$sharedProfile; inputs=$inputs; passed=$false; cleanupCompleted=$false}
  $owned = [Collections.Generic.List[object]]::new()

  function Open-AssociationDocument([string] $path, [string] $probe, [string] $tag) {
    # Always the actual open verb of the document itself; no explicit executable fallback.
    $record = [ordered]@{tag=$tag; path=$path; probe=$probe; launcher=$null; window=$null; ownsLauncher=$false; normalExit=$false}
    $owned.Add($record)
    $values = @{LOCALAPPDATA=$local; APPDATA=$roaming; TEMP=$temp; TMP=$temp; MP_QA_WARM_ASSOCIATION_SCOPE=$scope;
      JAVA_TOOL_OPTIONS=('"-Xbootclasspath/a:{0}" -Djavax.accessibility.assistive_technologies=LegacyMpoProbe "-Dmicroproject.legacyProbe.directory={1}"' -f $ProbeJar,$probe)}
    $prior = @{}
    foreach ($key in $values.Keys) { $prior[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
    try {
      foreach ($key in $values.Keys) { [Environment]::SetEnvironmentVariable($key,$values[$key],'Process') }
      $start = [Diagnostics.ProcessStartInfo]::new($path)
      $start.UseShellExecute = $true
      $start.Verb = 'open'
      $start.WorkingDirectory = $scope
      $issued = [DateTime]::UtcNow
      $record.launcher = [Diagnostics.Process]::Start($start)
    } finally {
      foreach ($key in $prior.Keys) { [Environment]::SetEnvironmentVariable($key,$prior[$key],'Process') }
    }
    $launcher = $record.launcher
    if ($null -eq $launcher) { throw 'ShellExecute did not return a process; warm routing is unmeasured, no fallback.' }
    $null = $launcher.Handle
    $launcherStart = $launcher.StartTime.ToUniversalTime()
    $row = @(Get-CimInstance -ClassName Win32_Process -Filter "ProcessId = $($launcher.Id)")
    if ($row.Count -ne 1 -or $row[0].ExecutablePath -ine $exe -or
        -not (Test-CandidateProcessBirth $row[0].CreationDate $launcherStart) -or
        $launcherStart -lt $issued.AddMilliseconds(-1)) {
      throw 'ShellExecute did not produce a newly owned exact candidate launcher; no cleanup of returned unverified process.'
    }
    $record.ownsLauncher = $true
    $deadline = [DateTime]::UtcNow.AddSeconds(55)
    while ($null -eq $record.window -and [DateTime]::UtcNow -lt $deadline) {
      if ($launcher.HasExited) { throw 'Association launcher exited before an owned candidate window; alternate routing not measured.' }
      $rows = @(Get-CimInstance -ClassName Win32_Process -OperationTimeoutSec 5 -Filter "ProcessId = $($launcher.Id) OR ParentProcessId = $($launcher.Id)")
      foreach ($ownedRow in (Select-CandidateProcessRows $launcher.Id $launcherStart $exe $rows)) {
        $candidate = Get-Process -Id $ownedRow.ProcessId -ErrorAction SilentlyContinue
        if ($null -eq $candidate) { continue }
        try {
          $candidate.Refresh()
          if ($candidate.HasExited) { continue }
          $null = $candidate.Handle
          if (Test-CandidateWindowEvidence $ownedRow $candidate.Id $($candidate.StartTime.ToUniversalTime()) $candidate.MainWindowHandle $candidate.MainWindowTitle) {
            $record.window = $candidate
            break
          }
        } finally { if (-not [object]::ReferenceEquals($candidate,$record.window)) { $candidate.Dispose() } }
      }
      if ($null -eq $record.window) { Start-Sleep -Milliseconds 250 }
    }
    if ($null -eq $record.window) { throw 'No owned association window; diagnostic did not establish routing.' }
    $readyFile = Join-Path $probe 'ready.json'
    $deadline = [DateTime]::UtcNow.AddSeconds(25)
    while (-not (Test-Path -LiteralPath $readyFile) -and [DateTime]::UtcNow -lt $deadline) {
      if ($record.window.HasExited) { throw 'Association window exited before probe startup.' }
      Start-Sleep -Milliseconds 100
    }
    if (-not (Test-Path -LiteralPath $readyFile)) { throw 'Shell activation did not inherit the test observer.' }
    $ready = Get-Content -LiteralPath $readyFile -Raw | ConvertFrom-Json
    if ([int]$ready.pid -ne $record.window.Id -or $ready.zoneId -cne 'Asia/Tokyo') { throw 'Observer ownership/zone mismatch.' }
    $proof[$tag] = [ordered]@{launcherPid=$launcher.Id; launcherStartUtc=$launcherStart.ToString('o');
      windowPid=$record.window.Id; windowStartUtc=$record.window.StartTime.ToUniversalTime().ToString('o');
      windowHandle=$record.window.MainWindowHandle.ToInt64(); boundInput=$path}
    return $record
  }

  function Start-ProbeCommand([object] $record, [string[]] $lines) {
    if ($record.window.HasExited) { throw 'Candidate observer owner exited.' }
    $result = Join-Path $record.probe 'result.json'
    if (Test-Path -LiteralPath $result) { Remove-Item -LiteralPath $result }
    $command = Join-Path $record.probe 'command.pending'
    [IO.File]::WriteAllLines($command,$lines,[Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $command -Destination (Join-Path $record.probe 'command.txt')
  }
  function Invoke-ProbeCommand([object] $record, [string[]] $lines, [string] $receiptName) {
    Start-ProbeCommand $record $lines
    $path = Join-Path $record.probe 'result.json'
    $deadline = [DateTime]::UtcNow.AddSeconds(75)
    while (-not (Test-Path -LiteralPath $path) -and [DateTime]::UtcNow -lt $deadline) {
      if ($record.window.HasExited) { throw 'Candidate exited during observation.' }
      Start-Sleep -Milliseconds 100
    }
    if (-not (Test-Path -LiteralPath $path)) { throw "No receipt for $receiptName" }
    Copy-Item -LiteralPath $path -Destination (Join-Path $Evidence "$receiptName.json")
    $result = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json -DateKind String
    if ($result.passed -ne $true -or [int]$result.pid -ne $record.window.Id -or $result.commandId -cne $lines[0]) {
      throw "Observer mismatch or failure for $receiptName"
    }
    return $result
  }
  function Assert-Document([object] $result, [string] $path, [string] $firstName, [bool] $dirty) {
    if ([IO.Path]::GetFullPath($result.boundPath) -ine $path -or $result.dirty -ne $dirty -or
        $result.ownerCount -ne 1 -or $result.registeredOwnerCount -ne 1 -or
        $result.frameCount -ne 1 -or $result.registeredModelCount -ne 1) { throw 'Document and model owner evidence differs.' }
    foreach ($expected in @(@{name=$firstName; start=$LegacyExpected.openedPredecessorStart},@{name=$LegacySuccessor; start=$LegacyExpected.openedSuccessorStart})) {
      $match = @($result.rows | Where-Object { $_.name -ceq $expected.name })
      if ($match.Count -ne 1 -or $match[0].startDate -cne $expected.start) { throw "Visible task/date mismatch: $($expected.name)" }
    }
  }
  try {
    $a = Open-AssociationDocument $aPath $aProbe 'first'
    $initialA = Invoke-ProbeCommand $a @('observe-warm-association',$aPath,$LegacyPredecessor,$LegacySuccessor) 'warm-association-first-initial'
    Assert-Document $initialA $aPath $LegacyPredecessor $false
    $draft = 'Warm association unsaved marker'
    $null = Invoke-ProbeCommand $a @('edit',$LegacyPredecessor,'Field.name',$draft) 'warm-association-first-edit'
    $before = Invoke-ProbeCommand $a @('observe-warm-association',$aPath,$draft,$LegacySuccessor) 'warm-association-first-draft'
    Assert-Document $before $aPath $draft $true
    if (@($before.undo).Count -eq 0 -or $before.projectIdentity -ne $initialA.projectIdentity -or
        $before.frameIdentity -ne $initialA.frameIdentity) { throw 'First actual task edit did not retain the expected undoable owner.' }
    if ($a.window.HasExited) { throw 'First document not live before warm shell open.' }
    $b = Open-AssociationDocument $bPath $bProbe 'second'
    if ($a.window.HasExited -or $a.window.Id -eq $b.window.Id) { throw 'The two-live-window route was not established.' }
    $other = Invoke-ProbeCommand $b @('observe-warm-association',$bPath,$LegacyPredecessor,$LegacySuccessor) 'warm-association-second'
    Assert-Document $other $bPath $LegacyPredecessor $false
    $after = Invoke-ProbeCommand $a @('observe-warm-association',$aPath,$draft,$LegacySuccessor) 'warm-association-first-after-second'
    Assert-Document $after $aPath $draft $true
    foreach ($key in @('projectId','projectIdentity','frameIdentity','revision','dirty','ownerCount','frameCount','registeredOwnerCount','registeredModelCount','undo','redo','rows')) {
      if (($after.$key | ConvertTo-Json -Depth 8 -Compress) -cne ($before.$key | ConvertTo-Json -Depth 8 -Compress)) {
        throw "Warm association changed the unrelated dirty document: $key"
      }
    }
    if ($b.window.HasExited) { throw 'Second document did not remain live through the first-owner receipt.' }
    $proof.routing = 'distinct newly owned application processes on the same disposable profile'
    $proof.firstDraftBefore = $before
    $proof.secondDocument = $other
    $proof.firstDraftAfter = $after
    # Normal close of the clean shell-opened document, then explicit No on the actual first document save prompt.
    $requested = $b.window.CloseMainWindow()
    if (-not $b.window.WaitForExit(30000)) { throw 'Second associated document did not close.' }
    Assert-JourneyNormalExit $requested $b.window.ExitCode
    $b.normalExit = $true
    $requested = $a.window.CloseMainWindow()
    if (-not $requested) { throw 'First associated document did not receive close request.' }
    Start-ProbeCommand $a @('discard-warm-association',$aPath)
    $discard = Join-Path $aProbe 'discard-receipt.json'
    if (-not $a.window.WaitForExit(30000) -or -not (Test-Path -LiteralPath $discard)) {
      throw 'First actual save prompt was not acknowledged and closed normally.'
    }
    $receipt = Get-Content -LiteralPath $discard -Raw | ConvertFrom-Json
    if ($receipt.passed -ne $true -or $receipt.commandId -cne 'discard-warm-association' -or
        $receipt.decision -cne 'No' -or $receipt.expectedFile -ine $aPath -or [int]$receipt.pid -ne $a.window.Id) {
      throw 'Unexpected owned discard acknowledgement.'
    }
    Copy-Item -LiteralPath $discard -Destination (Join-Path $Evidence 'warm-association-first-discard.json')
    Assert-JourneyNormalExit $requested $a.window.ExitCode
    $a.normalExit = $true
    $proof.first.normalExit = $a.normalExit
    $proof.second.normalExit = $b.normalExit
    $proof.passed = $true
  } finally {
    try {
      # Only verified live process handles belonging to these exact launches, never a process-name kill.
      foreach ($record in $owned) {
        if ($null -ne $record.window -and -not $record.window.HasExited) { $null = $record.window.CloseMainWindow(); Stop-OwnedCandidateProcess $record.window }
        if ($record.ownsLauncher -and -not $record.launcher.HasExited) { Stop-OwnedCandidateProcess $record.launcher }
      }
      $proof.cleanupCompleted = $true
    } catch {
      $proof.passed = $false
      throw
    } finally {
      foreach ($record in $owned) {
        if ($null -ne $record.window) { $record.window.Dispose() }
        if ($null -ne $record.launcher) { $record.launcher.Dispose() }
        foreach ($name in @('ready.json','result.json','discard-receipt.json')) {
          $file = Join-Path $record.probe $name
          if (Test-Path -LiteralPath $file -PathType Leaf) { Copy-Item -LiteralPath $file -Destination (Join-Path $Evidence "warm-association-$($record.tag)-$name") }
        }
      }
      foreach ($path in @($aPath,$bPath)) {
        $inputReceipt = $inputs[$path]
        $inputReceipt.afterSha256 = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
        $inputReceipt.afterLastWriteUtc = (Get-Item -LiteralPath $path).LastWriteTimeUtc.ToString('o')
        if ($inputReceipt.afterSha256 -cne $inputReceipt.beforeSha256 -or $inputReceipt.afterLastWriteUtc -cne $inputReceipt.beforeLastWriteUtc) { $proof.passed=$false }
      }
      $proof | ConvertTo-Json -Depth 16 | Set-Content -LiteralPath (Join-Path $Evidence 'native-warm-mpo-association.json')
      if (@($inputs.Values | Where-Object { $_.afterSha256 -cne $_.beforeSha256 -or $_.afterLastWriteUtc -cne $_.beforeLastWriteUtc }).Count -ne 0) {
        throw 'Association input content or timestamp changed.'
      }
    }
  }
}

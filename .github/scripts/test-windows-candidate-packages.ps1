[CmdletBinding(DefaultParameterSetName = 'RebuiltCandidate', PositionalBinding = $false)]
param(
  [Parameter(ParameterSetName = 'RebuiltCandidate', Position = 0)][string] $MsiPath,
  [Parameter(ParameterSetName = 'Distribution')][string] $DistributionMsiPath,
  [Parameter(ParameterSetName = 'Distribution')][string] $ExpectedMsiSha256,
  [Parameter(ParameterSetName = 'Distribution')][switch] $RequireCanonicalAutoRecovery,
  [Parameter(ParameterSetName = 'Distribution')][string] $ExpectedZipSha256,
  [switch] $RequireBackwardPlan,
  [Parameter(ParameterSetName = 'RebuiltCandidate')][switch] $RequireWarmMpoAssociation,
  [Parameter(Mandatory, Position = 1)][string] $ZipPath,
  [Parameter(Mandatory, Position = 2)][string] $ExpectedUiJar,
  [Parameter(Mandatory, Position = 3)][string] $EvidenceDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# The production MSI is machine-scoped. Never install it on a connected
# workstation, self-hosted runner, or an existing microProject installation.
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
    $env:RUNNER_OS -ne 'Windows' -or $env:RUNNER_ARCH -ne 'X64' -or -not $IsWindows) {
  throw 'Run this smoke only on a disposable GitHub-hosted Windows x64 runner.'
}

. (Join-Path $PSScriptRoot 'windows-candidate-window-ownership.ps1')
. (Join-Path $PSScriptRoot 'windows-candidate-msi-identity.ps1')

function Invoke-InstallerMember {
  param([object] $Target, [string] $Member, [System.Reflection.BindingFlags] $Flags, [object[]] $Arguments = @())
  # Keep COM StringList/record objects intact instead of enumerating them.
  return ,$Target.GetType().InvokeMember($Member, $Flags, $null, $Target, $Arguments)
}

function Read-MsiProperty {
  param([object] $Database, [ValidateSet('ProductCode', 'ProductName', 'ProductVersion', 'UpgradeCode')][string] $Property)
  $query = 'SELECT {0}Value{0} FROM {0}Property{0} WHERE {0}Property{0} = ''{1}''' -f [char]96, $Property
  $view = Invoke-InstallerMember $Database 'OpenView' InvokeMethod @($query)
  try {
    $null = Invoke-InstallerMember $view 'Execute' InvokeMethod
    $record = Invoke-InstallerMember $view 'Fetch' InvokeMethod
    if ($null -eq $record) { throw "Candidate MSI is missing $Property." }
    return [string](Invoke-InstallerMember $record 'StringData' GetProperty @(1))
  } finally {
    $null = Invoke-InstallerMember $view 'Close' InvokeMethod
  }
}

function Invoke-MsiExec {
  param([string[]] $Arguments, [string] $LogFile)
  $start = [System.Diagnostics.ProcessStartInfo]::new((Join-Path $env:SystemRoot 'System32\msiexec.exe'))
  $start.UseShellExecute = $false
  foreach ($arg in ($Arguments + @('/qn', '/norestart', '/L*v', $LogFile))) {
    $start.ArgumentList.Add($arg)
  }
  $process = [System.Diagnostics.Process]::Start($start)
  try {
    if (-not $process.WaitForExit(180000)) {
      throw "Windows Installer did not return within 3 minutes; see $(Split-Path -Leaf $LogFile)."
    }
    if ($process.ExitCode -ne 0) {
      throw "Windows Installer returned $($process.ExitCode); see $(Split-Path -Leaf $LogFile). No reboot was requested."
    }
  } finally {
    $process.Dispose()
  }
}

function Stop-OwnedCandidateProcess {
  param([System.Diagnostics.Process] $Process)
  if ($Process.WaitForExit(5000)) { return }
  try {
    $Process.Kill($true)
  } catch {
    if (-not $Process.HasExited) { throw }
  }
  if (-not $Process.WaitForExit(5000)) { throw "Owned candidate PID $($Process.Id) could not be stopped." }
}

function Test-CandidateInstallLocation {
  param([string] $Registered, [string] $Expected)
  return (-not [string]::IsNullOrWhiteSpace($Registered) -and
          [IO.Path]::GetFullPath($Registered).TrimEnd('\') -ieq $Expected)
}

function Invoke-PackagedLaunch {
  param([string] $Route, [string] $PackageRoot, [string] $UiHash, [string] $Workspace, [string] $Evidence,
        [string] $ProbeJar = '', [string] $ProbeDirectory = '', [scriptblock] $Journey = $null,
        [string] $ScopeName = '', [string] $VerifiedDistributionRecoveryTarget = '')
  $executable = (Get-Item -LiteralPath (Join-Path $PackageRoot 'microProject.exe')).FullName
  $exeHash = (Get-FileHash -LiteralPath $executable -Algorithm SHA256).Hash
  $uiJar = Join-Path $PackageRoot 'app\microproject_ui.jar'
  $packagedUiHash = (Get-FileHash -LiteralPath $uiJar -Algorithm SHA256).Hash
  if ($packagedUiHash -ne $UiHash) { throw "$Route contains a different UI JAR than the candidate build." }

  # A restart of the same journey reuses its isolated profile directories.
  $scopeKey = if ($ScopeName) { $ScopeName } else { $Route }
  $scope = Join-Path $Workspace "$scopeKey-process"
  $local = Join-Path $scope 'local'
  $roaming = Join-Path $scope 'roaming'
  $temp = Join-Path $scope 'tmp'
  New-Item -ItemType Directory -Force -Path $local, $roaming, $temp | Out-Null
  $start = [System.Diagnostics.ProcessStartInfo]::new($executable)
  $start.UseShellExecute = $false
  $start.WorkingDirectory = $PackageRoot
  $start.ArgumentList.Add('--launch-only')
  $start.Environment['LOCALAPPDATA'] = $local
  $start.Environment['APPDATA'] = $roaming
  $start.Environment['TEMP'] = $temp
  $start.Environment['TMP'] = $temp
  if ($VerifiedDistributionRecoveryTarget -and (-not $ProbeJar -or $Route -cne 'msi-installed-canonical2719-third' -or
      -not [IO.Path]::IsPathFullyQualified($VerifiedDistributionRecoveryTarget) -or $VerifiedDistributionRecoveryTarget.Contains('"') -or
      -not (Test-Path -LiteralPath $VerifiedDistributionRecoveryTarget -PathType Leaf))) {
    throw 'Distribution recovery authorization does not name the existing canonical target for phase three.'
  }
  if ($ProbeJar) {
    # Inject only the test-side observer into the installed process; the MSI,
    # executable, packaged runtime and application JARs stay byte-for-byte intact.
    $start.Environment['JAVA_TOOL_OPTIONS'] = '"-Xbootclasspath/a:{0}" -Djavax.accessibility.assistive_technologies=LegacyMpoProbe "-Dmicroproject.legacyProbe.directory={1}"' -f $ProbeJar, $ProbeDirectory
    if ($VerifiedDistributionRecoveryTarget) {
      $start.Environment['JAVA_TOOL_OPTIONS'] += ' "-Dmicroproject.legacyProbe.distributionAutoRecoveryTarget={0}"' -f $VerifiedDistributionRecoveryTarget
    }
  }

  $launcher = [System.Diagnostics.Process]::Start($start)
  $windowProcess = $null
  $journeyError = $null
  $proof = [ordered]@{
    route = $Route
    expectedExecutable = $executable
    expectedExecutableSha256 = $exeHash
    uiJarSha256 = $packagedUiHash
    launcherPid = $launcher.Id
    passed = $false
    launcherStopped = $false
  }
  try {
    $launcherStart = $launcher.StartTime.ToUniversalTime()
    $proof.launcherStartUtc = $launcherStart.ToString('o')
    $deadline = [DateTime]::UtcNow.AddSeconds(55)
    do {
      if ($launcher.HasExited) { throw "$Route launcher exited before a window appeared (exit $($launcher.ExitCode))." }
      $launcherId = $launcher.Id
      $rows = @(Get-CimInstance -ClassName Win32_Process -OperationTimeoutSec 5 -Filter "ProcessId = $launcherId OR ParentProcessId = $launcherId")
      foreach ($row in (Select-CandidateProcessRows $launcherId $launcherStart $executable $rows)) {
        $candidate = Get-Process -Id $row.ProcessId -ErrorAction SilentlyContinue
        if ($null -eq $candidate) { continue }
        try {
          $candidate.Refresh()
          if ($candidate.HasExited) { continue }
          # Hold this OS process handle as well as its birth-time fingerprint
          # until any cleanup, rather than looking the PID up again later.
          $null = $candidate.Handle
          $observedStart = $candidate.StartTime.ToUniversalTime()
          $handle = $candidate.MainWindowHandle
          $title = $candidate.MainWindowTitle
          if ((Test-CandidateWindowEvidence $row $candidate.Id $observedStart $handle $title) -and
              [DateTime]::UtcNow -lt $deadline) {
            $windowProcess = $candidate
            $proof.windowPid = $candidate.Id
            $proof.windowParentPid = $row.ParentProcessId
            $proof.windowStartUtc = $observedStart.ToString('o')
            $proof.actualExecutable = $row.ExecutablePath
            $proof.windowTitle = $title
            $proof.windowHandle = $handle.ToInt64()
            Write-Host "$($Route): launcher PID $launcherId, verified window PID $($candidate.Id), $executable"
            if ($Journey) {
              try {
                & $Journey $candidate $handle
              } catch {
                $journeyError = $_
                throw
              }
              # The journey closed the window itself; the owned process must be gone.
              $candidate.Refresh()
              $proof.windowExitedBeforeCleanup = $candidate.HasExited
              if (-not $candidate.HasExited) { throw "$Route window process was still running after the journey exited the application." }
            }
            $proof.passed = $true
            return $proof
          }
        } catch {
          # A direct child can finish while WMI and the window are sampled;
          # never use a departed or reused PID as evidence.
          if ($null -ne $journeyError) { throw $journeyError }
          if (-not $candidate.HasExited) { throw }
        } finally {
          if (-not [object]::ReferenceEquals($candidate, $windowProcess)) { $candidate.Dispose() }
        }
      }
      Start-Sleep -Milliseconds 500
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "$Route did not create the microProject window."
  } finally {
    try {
      if ($null -ne $windowProcess -and -not $windowProcess.HasExited) {
        $null = $windowProcess.CloseMainWindow()
      }
      Stop-OwnedCandidateProcess $launcher
      $proof.launcherStopped = $launcher.HasExited
      if ($null -ne $windowProcess) {
        Stop-OwnedCandidateProcess $windowProcess
        $proof.windowOwnerStopped = $windowProcess.HasExited
      }
    } finally {
      if ($null -ne $windowProcess) { $windowProcess.Dispose() }
      $launcher.Dispose()
      $proof | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Evidence "$Route-window.json")
      # Only product logs from the process-local scratch root; no user profile,
      # package files, JVM caches, or general runner files are uploaded.
      $logs = Join-Path $local 'microProject\logs'
      if (Test-Path -LiteralPath $logs) {
        $logEvidence = Join-Path $Evidence "$Route-application-logs"
        New-Item -ItemType Directory -Path $logEvidence | Out-Null
        Get-ChildItem -LiteralPath $logs -File -Filter '*.log' |
          Copy-Item -Destination $logEvidence
      }
    }
  }
}

$evidence = (Get-Item -LiteralPath $EvidenceDirectory).FullName
$safeParent = [IO.Path]::GetFullPath($env:RUNNER_TEMP).TrimEnd('\') + '\'
if (-not $evidence.StartsWith($safeParent, [StringComparison]::OrdinalIgnoreCase)) {
  throw 'Candidate evidence must be under RUNNER_TEMP.'
}
$mode = $PSCmdlet.ParameterSetName
if ($mode -eq 'Distribution' -and ($env:MP_QA_2719_FULL -ceq '1' -or $env:MP_QA_2719 -ceq '1')) {
  throw 'Experimental 2719 environment flags cannot alter Distribution verification.'
}
$pinZip = $mode -eq 'Distribution' -and ($RequireCanonicalAutoRecovery -or $RequireBackwardPlan)
if ($pinZip -and $ExpectedZipSha256 -cnotmatch '\A[0-9A-F]{64}\z') {
  throw 'The requested distribution journey requires an independently pinned portable ZIP SHA-256.'
}
if ($mode -eq 'Distribution' -and @(Get-ChildItem -LiteralPath $evidence -Force).Count -ne 0) {
  throw 'Use a fresh, empty distribution evidence directory; never reuse an earlier journey result.'
}
$workspace = Join-Path $safeParent ("microproject-candidate-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $workspace | Out-Null
$source = if ($mode -eq 'Distribution') { $DistributionMsiPath } else { $MsiPath }
Invoke-WithCandidateMsi -Mode $mode -SourcePath $source -ExpectedSha256 $ExpectedMsiSha256 `
    -Workspace $workspace -EvidenceDirectory $evidence -Verify {
  param($msi, $identity, $sourceName)
  if ($identity.mode -eq 'Distribution') {
    $checkout = & git -C (Join-Path $PSScriptRoot '../..') rev-parse HEAD
    if ($LASTEXITCODE -ne 0 -or $env:CANDIDATE_SHA -cnotmatch '\A[0-9a-f]{40}\z' -or $checkout -cne $env:CANDIDATE_SHA) {
      throw 'Set CANDIDATE_SHA from the distribution build record and check out that exact source before verification.'
    }
  }
  # This runner is disposable; use the actual Windows zone, not only a JVM
  # override, so the packaged launcher observes the same timezone as the OS.
  & (Join-Path $env:SystemRoot 'System32\tzutil.exe') /s 'Tokyo Standard Time'
  if ($LASTEXITCODE -ne 0) { throw 'Could not set the hosted runner timezone to JST.' }
  [TimeZoneInfo]::ClearCachedData()
  if ([TimeZoneInfo]::Local.Id -cne 'Tokyo Standard Time') {
    throw "Expected Tokyo Standard Time; observed $([TimeZoneInfo]::Local.Id)."
  }

  $zip = Get-Item -LiteralPath $ZipPath
  $zipLock = if ($RequireCanonicalAutoRecovery -or $RequireBackwardPlan) { [IO.File]::Open($zip.FullName, 'Open', 'Read', 'Read') } else { $null }
  try {
  if ($pinZip -and [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($zipLock)) -cne $ExpectedZipSha256) {
    throw 'Portable ZIP bytes do not match the independently pinned SHA-256.'
  }
  $installed = Join-Path $workspace 'msi-installed'
  $portable = Join-Path $workspace 'portable'
  $probeJar = Join-Path $workspace 'legacy-mpo-probe.jar'
  $probeDirectory = Join-Path $workspace 'legacy-mpo-probe'
  New-Item -ItemType Directory -Path $probeDirectory | Out-Null
  $caseOrder = @('legacy', 'new')
  $fixtureSource = Join-Path $PSScriptRoot '..\..\modules\microproject_exchange\testdata\mpo\fixed-schedule-previous-writer.mpo'
  $legacyFixture = Join-Path $workspace 'legacy-input.mpo'
  Copy-Item -LiteralPath $fixtureSource -Destination $legacyFixture
  if ((Get-FileHash -LiteralPath $fixtureSource -Algorithm SHA256).Hash -cne
      (Get-FileHash -LiteralPath $legacyFixture -Algorithm SHA256).Hash) {
    throw 'The isolated legacy fixture does not match the checked-in source.'
  }
  if ($env:MP_QA_2719_FULL -ceq '1') {
    $caseOrder += 'canonical2719'
  }
  if ($RequireCanonicalAutoRecovery) { $caseOrder += 'canonical2719' }
  if ($RequireWarmMpoAssociation -and ($RequireBackwardPlan -or $RequireCanonicalAutoRecovery -or $env:MP_QA_2719_FULL -ceq '1')) {
    throw 'The warm association diagnostic has its own disposable candidate route.'
  }
  if ($RequireWarmMpoAssociation) { $caseOrder = @('native-warm-association') }
  if ($RequireBackwardPlan) {
    # Add coverage; do not replace any of the selected installed journeys. The writer
    # classes come from the ZIP checked above; the expected dates are fixed separately
    # in the journey, never read back from this file.
    $fixtureWork = Join-Path $workspace 'backward-fixture'
    Expand-Archive -LiteralPath $zip.FullName -DestinationPath (Join-Path $fixtureWork 'application')
    $writerUi = @(Get-ChildItem -LiteralPath $fixtureWork -Recurse -File -Filter 'microproject_ui.jar')
    if ($writerUi.Count -ne 1 -or (Get-FileHash -LiteralPath $writerUi[0].FullName -Algorithm SHA256).Hash -cne
        (Get-FileHash -LiteralPath $ExpectedUiJar -Algorithm SHA256).Hash) {
      throw 'The portable ZIP does not hold exactly one UI JAR from this build.'
    }
    $writerClasses = Join-Path $writerUi[0].Directory.FullName '*'
    $backwardFixture = Join-Path $workspace 'backward-input.mpo'
    & javac --release 25 -encoding UTF-8 -cp $writerClasses -d $fixtureWork (Join-Path $PSScriptRoot 'legacy-mpo-probe\BackwardAnchorFixture.java')
    if ($LASTEXITCODE -ne 0) { throw "The backward fixture writer did not compile (exit $LASTEXITCODE)." }
    & java '-Djava.awt.headless=true' '-Dfile.encoding=UTF-8' '-Duser.timezone=Asia/Tokyo' '-Duser.language=en' '-Duser.country=US' `
      "-Djava.util.prefs.userRoot=$fixtureWork" -cp "$fixtureWork;$writerClasses" BackwardAnchorFixture $backwardFixture
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $backwardFixture -PathType Leaf)) {
      throw "The backward fixture was not written (exit $LASTEXITCODE)."
    }
    $backwardSha = (Get-FileHash -LiteralPath $backwardFixture -Algorithm SHA256).Hash
    $caseOrder += 'backward'
  }
  & (Join-Path $PSScriptRoot 'build-legacy-mpo-probe.ps1') -OutputJar $probeJar
  if (-not (Test-Path -LiteralPath $probeJar -PathType Leaf)) { throw 'Legacy MPO probe was not built.' }
  $uiHash = (Get-FileHash -LiteralPath $ExpectedUiJar -Algorithm SHA256).Hash
  $installer = New-Object -ComObject WindowsInstaller.Installer
  $database = Invoke-InstallerMember $installer 'OpenDatabase' InvokeMethod @($msi.FullName, 0)
  $productCode = Read-MsiProperty $database 'ProductCode'
  $upgradeCode = Read-MsiProperty $database 'UpgradeCode'
  if ($productCode -notmatch '^\{[0-9A-Fa-f-]{36}\}$' -or $upgradeCode -notmatch '^\{[0-9A-Fa-f-]{36}\}$' -or
      (Read-MsiProperty $database 'ProductName') -cne 'microProject') {
    throw 'Unexpected candidate product identity.'
  }
  $msiVersion = Read-MsiProperty $database 'ProductVersion'
  # Release the read-only DB handle before msiexec takes the MSI.
  $null = [Runtime.InteropServices.Marshal]::FinalReleaseComObject($database)
  $related = Invoke-InstallerMember $installer 'RelatedProducts' GetProperty @($upgradeCode)
  if ([int](Invoke-InstallerMember $related 'Count' GetProperty) -ne 0 -or
      [int](Invoke-InstallerMember $installer 'ProductState' GetProperty @($productCode)) -ne -1) {
    throw 'A related product was already registered; refusing to install, upgrade or uninstall it.'
  }

  [ordered]@{
    sourceSha = $env:CANDIDATE_SHA
    productCode = $productCode
    upgradeCode = $upgradeCode
    msiProductVersion = $msiVersion
    msiFile = $sourceName
    msiIdentityMode = $identity.mode
    expectedMsiSha256 = $identity.expectedMsiSha256
    msiHashComparison = $identity.comparison
    msiSha256 = $identity.observedMsiSha256
    portableFile = $zip.Name
    portableSha256 = (Get-FileHash -LiteralPath $zip.FullName -Algorithm SHA256).Hash
    expectedUiJarSha256 = $uiHash
    windowsTimeZone = [TimeZoneInfo]::Local.Id
    mpoJourneyCases = $caseOrder
    scope = if ($RequireWarmMpoAssociation) { 'Rebuilt MSI install + native warm .mpo association with unrelated dirty first document + portable ZIP startup' } else { 'MSI install + selected journeys (sheet edit, Gantt link, CCPM indicator, Save As, exit, relaunch, reopen) + portable ZIP startup' }
    msiIdentityScope = if ($identity.mode -eq 'Distribution') { 'MSI bytes matched the independently supplied distribution SHA-256; UI journey and cleanup results are separate.' } else { 'Rebuilt candidate only; not proof of distribution MSI identity.' }
  } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $evidence 'package-provenance.json')

  $canonicalReceipt = $null
  try {
    Invoke-MsiExec @('/i', $msi.FullName, "INSTALLDIR=$installed") (Join-Path $evidence 'msi-install.log')
    if ([int](Invoke-InstallerMember $installer 'ProductState' GetProperty @($productCode)) -ne 5) {
      throw 'The candidate product was not registered as installed.'
    }
    $registered = [string](Invoke-InstallerMember $installer 'ProductInfo' GetProperty @($productCode, 'InstallLocation'))
    if (-not (Test-CandidateInstallLocation $registered $installed)) {
      throw "MSI did not register the requested installation path: $registered"
    }
    [ordered]@{ productCode = $productCode; installedLocation = $registered; productState = 5 } |
      ConvertTo-Json | Set-Content -LiteralPath (Join-Path $evidence 'msi-registration.json')
    if ($RequireWarmMpoAssociation) {
      . (Join-Path $PSScriptRoot 'windows-candidate-warm-mpo.ps1')
      Invoke-NativeWarmMpoAssociation -PackageRoot $installed -Workspace $workspace -Evidence $evidence `
        -UiHash $uiHash -ProbeJar $probeJar -Fixture $legacyFixture
    } else {
    # Case A: the legacy MPO fixture. Case B: a new project from the Welcome dialog.
    # Each case runs in two separate application processes of the same installed EXE.
    $journeyScript = Join-Path $PSScriptRoot 'invoke-installed-journey.ps1'
    $journeyRoot = Join-Path $workspace 'journey-files'
    New-Item -ItemType Directory -Path $journeyRoot | Out-Null
    $caseSummary = [ordered]@{}
    foreach ($case in $caseOrder) {
      $savedPath = Join-Path $journeyRoot "$case-saved-copy.mpo"
      $proofs = @{}
      $phases = if ($case -eq 'canonical2719') { @('first','second','third','fourth') } else { @('first','second') }
      $previous = $null
      foreach ($phase in $phases) {
        $route = "msi-installed-$case-$phase"
        $phaseProbe = Join-Path $probeDirectory $route
        New-Item -ItemType Directory -Path $phaseProbe | Out-Null
        $journeyArguments = @{
          Case = $case; Phase = $phase; ProbeDirectory = $phaseProbe; EvidenceDirectory = $evidence
          SavedPath = $savedPath; MsiProductVersion = $msiVersion
        }
        if ($null -ne $previous) {
          $record = Get-Content -LiteralPath (Join-Path $evidence "journey-$case-$previous.json") -Raw | ConvertFrom-Json
          if ($record.case -cne $case -or $record.phase -cne $previous -or $record.savedPath -cne $savedPath -or
              -not $proofs[$previous].windowExitedBeforeCleanup -or $record.processId -ne $proofs[$previous].windowPid) { throw 'Prior saved copy receipt does not match this journey.' }
          $journeyArguments.FirstSavedSha256 = $record.details.savedSha256
        }
        if ($case -eq 'legacy') { $journeyArguments.LegacySourcePath = $legacyFixture }
        if ($case -eq 'backward') {
          $journeyArguments.BackwardSourcePath = $backwardFixture
          $journeyArguments.BackwardSourceSha256 = $backwardSha
        }
        # This parameter is granted only after the exact source, pinned MSI and
        # portable ZIP preflight has succeeded. Built-candidate opt-in stays separate.
        if ($case -eq 'canonical2719' -and $identity.mode -eq 'Distribution' -and $RequireCanonicalAutoRecovery) {
          $journeyArguments.VerifiedDistributionCanonicalAutoRecovery = $true
        }
        $journey = {
          param($candidate, $handle)
          $null = & $journeyScript -ProcessId $candidate.Id -WindowHandle $handle.ToInt64() @journeyArguments
        }.GetNewClosure()
        $launchAuthorization = @{}
        if ($phase -ceq 'third' -and $journeyArguments.ContainsKey('VerifiedDistributionCanonicalAutoRecovery')) {
          $launchAuthorization.VerifiedDistributionRecoveryTarget = $savedPath
        }
        $proofs[$phase] = @(Invoke-PackagedLaunch $route $installed $uiHash $workspace $evidence $probeJar $phaseProbe $journey "msi-installed-$case" @launchAuthorization)[-1]
        if ($previous -and ($proofs[$previous].actualExecutable -ine $proofs[$phase].actualExecutable -or
            ($proofs[$previous].windowPid -eq $proofs[$phase].windowPid -and $proofs[$previous].windowStartUtc -eq $proofs[$phase].windowStartUtc))) {
          throw 'Restart did not launch a distinct process of the same installed executable.'
        }
        $previous = $phase
      }
      if ($case -eq 'canonical2719' -and $RequireCanonicalAutoRecovery) {
        $receipts = @{}
        foreach ($p in $phases) {
          $receipt = Get-Content -LiteralPath (Join-Path $evidence "journey-$case-$p.json") -Raw | ConvertFrom-Json
          if ($receipt.case -cne $case -or $receipt.phase -cne $p -or $receipt.savedPath -cne $savedPath -or
              $receipt.runnerTimeZone -cne 'Tokyo Standard Time' -or $receipt.msiProductVersion -cne $msiVersion -or
              $receipt.executablePath -ine $proofs[$p].actualExecutable -or
              $receipt.processId -ne $proofs[$p].windowPid -or -not $proofs[$p].windowExitedBeforeCleanup -or
              @($receipt.steps).Count -eq 0 -or @($receipt.steps | Where-Object { $_.passed -ne $true }).Count -ne 0) {
            throw "Incomplete installed AutoRecovery proof from phase $p."
          }
          $receipts[$p] = $receipt
        }
        $mid = $receipts['third'].details
        $initial = $receipts['second'].details.savedSha256
        $final = $mid.savedSha256
        $ar = $mid.canonicalAutoRecovery
        $end = $receipts['fourth']
        if ($initial -cnotmatch '\A[0-9A-F]{64}\z' -or $final -cnotmatch '\A[0-9A-F]{64}\z' -or $final -ceq $initial -or
            $ar.canonicalSha256 -cne $initial -or $ar.snapshotSha256 -cnotmatch '\A[0-9A-F]{64}\z' -or
            $ar.snapshotSha256 -cin @($initial,$final) -or [long]$ar.projectId -eq 0 -or [long]$ar.canonicalLagMillis -ne 0 -or
            [long]$ar.snapshotLagMillis -ne 28800000 -or $end.details.canonicalReopenedSha256 -cne $final -or
            (Get-FileHash -LiteralPath $savedPath -Algorithm SHA256).Hash -cne $final) {
          throw 'Incomplete hash-linked canonical AutoRecovery proof.'
        }
        $required = [ordered]@{
          'final independent reopen Planning work complete' = '50%'
          'final independent reopen Implementation start' = '2026-12-24'
          'final independent reopen Implementation finish' = '2026-12-24'
          'final independent reopen dependency working milliseconds' = '28800000'
          'no recovery after final open' = '0'
        }
        foreach ($key in $required.Keys) {
          $rows = @($end.steps | Where-Object { $_.step -ceq $key -and $_.passed -eq $true -and $_.observed -ceq $required[$key] })
          if ($rows.Count -ne 1) { throw "Missing required final canonical AutoRecovery observation: $key." }
        }
        $canonicalReceipt = [ordered]@{
          sourceSha = $env:CANDIDATE_SHA; msiSha256 = $identity.observedMsiSha256; zipSha256 = $ExpectedZipSha256
          canonicalBefore = $initial; snapshot = $ar.snapshotSha256; canonicalAfterFreshReopen = $final
          pidSequence = @($phases | ForEach-Object { $proofs[$_].windowPid })
        }
      }
      $first = $proofs['first']; $second = $proofs['second']
      if ($first.windowPid -eq $second.windowPid -and $first.windowStartUtc -eq $second.windowStartUtc) {
        throw "$case relaunch reused the first application process."
      }
      if (-not $first.windowExitedBeforeCleanup -or $first.actualExecutable -ine $second.actualExecutable) {
        throw "$case restart did not prove exit of the first process and the same installed executable."
      }
      $caseSummary[$case] = [ordered]@{
        installedExecutable = $first.actualExecutable
        firstProcess = [ordered]@{ windowPid = $first.windowPid; launcherPid = $first.launcherPid; startUtc = $first.windowStartUtc; exitedBeforeSecondLaunch = $first.windowExitedBeforeCleanup }
        secondProcess = [ordered]@{ windowPid = $second.windowPid; launcherPid = $second.launcherPid; startUtc = $second.windowStartUtc }
        savedCopy = $savedPath
      }
      $caseSummary[$case] | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $evidence "journey-$case-restart.json") -Encoding utf8
    }
    $caseSummary | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $evidence 'journey-summary.json') -Encoding utf8
    }
  } finally {
    if ([int](Invoke-InstallerMember $installer 'ProductState' GetProperty @($productCode)) -eq 5) {
      # Recheck ownership even after an install failure, or if the registered
      # path was unexpected. The job VM is disposable; do not guess and remove.
      $cleanupLocation = [string](Invoke-InstallerMember $installer 'ProductInfo' GetProperty @($productCode, 'InstallLocation'))
      if (-not (Test-CandidateInstallLocation $cleanupLocation $installed)) {
        throw 'Refusing to uninstall a product outside the owned candidate installation path.'
      }
      Invoke-MsiExec @('/x', $productCode) (Join-Path $evidence 'msi-uninstall.log')
      if ([int](Invoke-InstallerMember $installer 'ProductState' GetProperty @($productCode)) -ne -1 -or
          (Test-Path -LiteralPath (Join-Path $installed 'microProject.exe'))) {
        throw 'Candidate MSI cleanup did not remove product registration and launcher.'
      }
      'Candidate MSI uninstalled by its ProductCode.' | Set-Content -LiteralPath (Join-Path $evidence 'msi-cleanup.txt')
    }
  }

  Expand-Archive -LiteralPath $zip.FullName -DestinationPath $portable
  Invoke-PackagedLaunch 'portable-zip' $portable $uiHash $workspace $evidence
  if ($RequireCanonicalAutoRecovery) {
    if ($null -eq $canonicalReceipt -or (Get-FileHash -LiteralPath $zip.FullName -Algorithm SHA256).Hash -cne $ExpectedZipSha256) {
      throw 'Distribution AutoRecovery proof or pinned ZIP is missing at completion.'
    }
    $canonicalReceipt | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $evidence 'distribution-canonical-autorecovery.json') -Encoding utf8
  }
  } finally { if ($null -ne $zipLock) { $zipLock.Dispose() } }
}

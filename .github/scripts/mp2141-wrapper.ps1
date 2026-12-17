param([Parameter(Mandatory)][string]$DistributionMsiPath,[Parameter(Mandatory)][string]$ExpectedMsiSha256,[Parameter(Mandatory)][string]$ZipPath,[Parameter(Mandatory)][string]$ExpectedUiJar,[Parameter(Mandatory)][string]$EvidenceDirectory)
$testArgs = $PSBoundParameters
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (-not $IsWindows -or $env:GITHUB_ACTIONS -cne 'true' -or $env:RUNNER_ENVIRONMENT -cne 'github-hosted' -or $env:RUNNER_OS -cne 'Windows' -or $env:RUNNER_ARCH -cne 'X64') { throw 'Requires GitHub-hosted Windows x64.' }
$pin = '8a5d45530d59b34624a2440dddd69b8e81f5a0ce'
if ($env:CANDIDATE_SHA -cne $pin -or (git -C (Join-Path $PSScriptRoot '../..') rev-parse HEAD) -cne $pin) { throw 'Wrong QA source.' }
function Assert-Parsed([string]$Path) {
 $tokens = $null; $parseErrors = $null
 $null = [System.Management.Automation.Language.Parser]::ParseFile($Path, [ref]$tokens, [ref]$parseErrors)
 if (@($parseErrors).Count) { throw ($parseErrors -join "`n") }
}
function Replace-One([string]$Content,[string]$Old,[string]$New) {
 # Git checkout may produce CRLF, including PowerShell here-string values.
 $Content = $Content.Replace("`r`n","`n")
 $Old = $Old.Replace("`r`n","`n")
 $New = $New.Replace("`r`n","`n")
 if ([regex]::Matches($Content,[regex]::Escape($Old)).Count -ne 1) { throw "Unexpected source anchor: $Old" }
 $Content.Replace($Old,$New)
}
$helper = Join-Path $PSScriptRoot 'test-windows-candidate-packages.ps1'
$journey = Join-Path $PSScriptRoot 'invoke-installed-journey.ps1'
$modifiedHelper = Join-Path $PSScriptRoot 'scratch-2141-candidate.ps1'
$modifiedJourney = Join-Path $PSScriptRoot 'scratch-2141-journey.ps1'
$witness = Join-Path $PSScriptRoot 'mp2141-explorer.ps1'
$anchor = ((Get-Content -LiteralPath $helper) | Where-Object { $_.TrimStart().StartsWith('$caseSummary | ConvertTo-Json') })
if (@($anchor).Count -ne 1) { throw 'Expected one summary anchor.' }
$hook = @'
    # Supplemental QA: synthesize a second current-writer project in an independent installed process.
    $secondaryJourney = Join-Path $PSScriptRoot 'scratch-2141-journey.ps1'
    $secondaryEvidence = (New-Item -ItemType Directory -Path (Join-Path $evidence '2141-fixture-B')).FullName
    $secondaryProbe = (New-Item -ItemType Directory -Path (Join-Path $probeDirectory '2141-fixture-B')).FullName
    $secondaryPath = Join-Path $journeyRoot 'independent synthetic project B.mpo'
    $makeB = {
      param($candidate, $handle)
      $null = & $secondaryJourney -Case new -Phase first -ProcessId $candidate.Id -WindowHandle $handle.ToInt64() -ProbeDirectory $secondaryProbe -EvidenceDirectory $secondaryEvidence -SavedPath $secondaryPath -MsiProductVersion $msiVersion
    }.GetNewClosure()
    $ownedExe = $caseSummary['new'].installedExecutable
    $proofB = @(Invoke-PackagedLaunch '2141-fixture-B' $installed $uiHash $workspace $secondaryEvidence $probeJar $secondaryProbe $makeB '2141-fixture-B')[-1]
    if ($proofB.actualExecutable -ine $ownedExe -or -not $proofB.windowExitedBeforeCleanup) { throw 'Second fixture did not use and exit the same installed app.' }
    function Read-Manifest([string]$Path) {
      $archive = [IO.Compression.ZipFile]::OpenRead($Path)
      try {
        $entry = $archive.GetEntry('META-INF/manifest.xml')
        if ($null -eq $entry) { throw 'Missing MPO manifest.' }
        $reader = [IO.StreamReader]::new($entry.Open())
        try { return ([xml]$reader.ReadToEnd()).DocumentElement } finally { $reader.Dispose() }
      } finally { $archive.Dispose() }
    }
    $fixtureA = $caseSummary['new'].savedCopy
    $manifestA = Read-Manifest $fixtureA
    $manifestB = Read-Manifest $secondaryPath
    $idA = $manifestA.GetAttribute('documentId'); $idB = $manifestB.GetAttribute('documentId')
    if (-not $idA -or -not $idB -or $idA -eq $idB -or $manifestA.GetAttribute('formatVersion') -cne $manifestB.GetAttribute('formatVersion')) { throw 'Fixtures do not have independent identities under the same current writer format.' }
    . (Join-Path $PSScriptRoot 'installed-journey-expectations.ps1')
    & (Join-Path $PSScriptRoot 'mp2141-explorer.ps1') -Msi $msi.FullName -ExpectedMsiHash $identity.expectedMsiSha256 -InstalledExe $ownedExe -FixtureA $fixtureA -FixtureB $secondaryPath -TitleA $NewProjectName -TitleB 'QA2141 Zulu document' -Evidence (Join-Path $evidence '2141-shell-witness.json') -DisposableInteractiveRunner
'@
foreach ($p in @($modifiedHelper,$modifiedJourney)) { if (Test-Path -LiteralPath $p) { throw "Scratch path exists: $p" } }
try {
 $s = Replace-One ([IO.File]::ReadAllText($journey)) "'create-project', `$NewProjectName, `$NewProjectStart" "'create-project', 'QA2141 Zulu document', `$NewProjectStart"
 # The stock helper has already loaded its native-dialog type in this PowerShell session.
 $s = $s.Replace('LegacyMpoNativeDialog','Qa2141FixtureNativeDialog')
 [IO.File]::WriteAllText($modifiedJourney,$s)
 $s = Replace-One ([IO.File]::ReadAllText($helper)) $anchor ($anchor + "`n" + $hook)
 $beforeCleanup = @'
  } finally {
    if ([int](Invoke-InstallerMember $installer 'ProductState' GetProperty @($productCode)) -eq 5) {
'@
 $preserve = @'
  } catch {
    $qaPrimaryFailure = $_
    throw
  } finally {
    try {
    if ([int](Invoke-InstallerMember $installer 'ProductState' GetProperty @($productCode)) -eq 5) {
'@
 $cleanupEnd = @'
  }

  Expand-Archive -LiteralPath $zip.FullName -DestinationPath $portable
'@
 $safeCleanupEnd = @'
    } catch {
      if ($null -eq $qaPrimaryFailure) { throw }
      Write-Warning "Secondary MSI cleanup failure (primary failure retained): $_"
      try { $_ | Out-String | Set-Content -LiteralPath (Join-Path $evidence '2141-secondary-cleanup-error.txt') -Encoding utf8 } catch { Write-Warning "Could not save secondary cleanup evidence: $_" }
    }
  }

  Expand-Archive -LiteralPath $zip.FullName -DestinationPath $portable
'@
 # Initialize before the owned try, including install failures.
 $installTry = "  try {`n    Invoke-MsiExec @('/i',"
 $s = $s.Replace("`r`n","`n")
 $s = Replace-One $s $installTry ("  `$qaPrimaryFailure = `$null`n" + $installTry)
 $s = Replace-One $s $beforeCleanup $preserve
 $s = Replace-One $s $cleanupEnd $safeCleanupEnd
 [IO.File]::WriteAllText($modifiedHelper,$s)
 foreach ($p in @($witness,$modifiedHelper,$modifiedJourney,$PSCommandPath)) { Assert-Parsed $p }
 & $modifiedHelper @testArgs
} finally {
 foreach ($p in @($modifiedHelper,$modifiedJourney)) { if (Test-Path -LiteralPath $p) { Remove-Item -LiteralPath $p } }
}

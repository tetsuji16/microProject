# Synthetic saved copies exercise the actual portable parts of the installed journey.
# This is not a substitute for a packaged Windows run.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'installed-journey-expectations.ps1')

function Assert-Refusal([scriptblock] $Action, [string] $Pattern) {
  try { & $Action } catch {
    if ($_.Exception.Message -notmatch $Pattern) { throw }
    return
  }
  throw "Expected refusal matching: $Pattern"
}
function Write-TestCopy([string] $Path, [string] $ManifestVersion) {
  $zip = [IO.Compression.ZipFile]::Open($Path, 'Create')
  try {
    $entries = @{'meta.xml'='<meta formatVersion="2.0" generator="microProject" applicationVersion="1"/>'}
    if ($ManifestVersion) { $entries['META-INF/manifest.xml'] = '<manifest formatVersion="' + $ManifestVersion + '"/>' }
    foreach ($name in $entries.Keys) {
      $writer = [IO.StreamWriter]::new($zip.CreateEntry($name).Open())
      try { $writer.Write($entries[$name]) } finally { $writer.Dispose() }
    }
  } finally { $zip.Dispose() }
}

# Exercise the very same fixed comparisons used by the GUI script, without OS input.
$root = [IO.Directory]::CreateTempSubdirectory('microproject-journey-proof-').FullName
try {
  $copy = Join-Path $root 'saved.mpo'
  Write-TestCopy $copy '2.0'
  $receipt = (Get-FileHash -LiteralPath $copy -Algorithm SHA256).Hash
  $meta = Read-MpoMeta $copy
  if ($meta.formatVersion -cne $ExpectedSavedMpoFormatVersion -or $meta.manifestFormatVersion -cne $ExpectedSavedMpoFormatVersion) { throw 'Expected two independent 2.0 values.' }
  if ((Get-JourneySavedDigest $copy $receipt) -cne $receipt) { throw 'Unchanged copy should pass.' }
  Assert-Refusal { Get-JourneySavedDigest $copy '' } 'Missing or invalid'
  [IO.File]::Delete($copy)
  Write-TestCopy $copy '1.0'
  $meta = Read-MpoMeta $copy
  if ($meta.formatVersion -cne $ExpectedSavedMpoFormatVersion -or $meta.manifestFormatVersion -ceq $ExpectedSavedMpoFormatVersion) { throw 'Manifest mismatch was not observed independently.' }
  Assert-Refusal { Get-JourneySavedDigest $copy $receipt } 'differs from the first-phase'
  [IO.File]::Delete($copy)
  Write-TestCopy $copy ''
  Assert-Refusal { Read-MpoMeta $copy } 'exactly one META-INF/manifest.xml'
  Assert-JourneyNormalExit $true 0
  Assert-Refusal { Assert-JourneyNormalExit $false 0 } 'did not exit normally'
  Assert-Refusal { Assert-JourneyNormalExit $true 7 } 'did not exit normally'
  $taskNames = @($NewDesign, $NewBuild, $NewDeliver)
  $rows = @($taskNames | ForEach-Object { [pscustomobject]@{ name = $_ } })
  Assert-JourneyTaskRowSequence $rows $taskNames
  $duplicated = @($rows[0], $rows[1], $rows[1], $rows[2])
  # This duplicate passes the original journey's count and first-match checks.
  if ($duplicated.Count -lt $taskNames.Count) { throw 'Duplicate control must meet the original row-count threshold.' }
  foreach ($name in $taskNames) {
    if (-not ($duplicated | Where-Object { $_.name -ceq $name } | Select-Object -First 1)) {
      throw "Duplicate control must still include $name."
    }
  }
  Assert-Refusal { Assert-JourneyTaskRowSequence $duplicated $taskNames } 'observed \["Design","Build","Build","Deliver"\]'
  Assert-Refusal { Assert-JourneyTaskRowSequence @($rows[1], $rows[0], $rows[2]) $taskNames } 'observed \["Build","Design","Deliver"\]'
  Assert-Refusal { Assert-JourneyTaskRowSequence @($rows[0], $rows[2]) $taskNames } 'observed \["Design","Deliver"\]'
  Write-Host 'PASS: independent meta/manifest, missing manifest, cross-process saved hash, substituted file, missing receipt, clean/non-clean exit, and exact task row sequence'
} finally { [IO.Directory]::Delete($root,$true) }

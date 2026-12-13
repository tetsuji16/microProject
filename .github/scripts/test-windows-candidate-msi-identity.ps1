# No installer is invoked: fixed plain text bytes exercise the exact pinning
# boundary. The entry-point negative uses a missing ZIP as a second guard.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'windows-candidate-msi-identity.ps1')

function Assert-That([bool]$condition, [string]$message) {
  if (-not $condition) { throw "MSI identity test: $message" }
}
function Assert-Refused([scriptblock]$action, [string]$pattern) {
  try { & $action } catch {
    if ($_.Exception.Message -notmatch $pattern) { throw }
    return
  }
  throw "Expected refusal matching: $pattern"
}

$temp = if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { [IO.Path]::GetTempPath() }
$root = [IO.Directory]::CreateTempSubdirectory('microproject-msi-pin-').FullName
try {
  $origin = Join-Path $root 'origin.msi'
  $wrong = Join-Path $root 'wrong.zip'
  [IO.File]::WriteAllText($origin, 'abc')
  [IO.File]::WriteAllText($wrong, 'abc')
  $known = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad' # SHA-256 of UTF-8 "abc"
  $out = [IO.Directory]::CreateDirectory((Join-Path $root 'evidence')).FullName
  $workspace = [IO.Directory]::CreateDirectory((Join-Path $root 'workspace')).FullName
  $called = [Collections.Generic.List[string]]::new()
  $inputs = @{ Mode='Distribution'; SourcePath=$origin; ExpectedSha256=$known; Workspace=$workspace; EvidenceDirectory=$out }
  $check = {
    param($file,$proof,$inputName)
    $called.Add($file.FullName)
    Assert-That ($inputName -ceq 'origin.msi') 'source basename'
    Assert-That ($file.DirectoryName -eq $workspace -and $file.FullName -ne $origin) 'consumer must not receive the source or an evidence file'
    [IO.File]::WriteAllText($origin, 'different later input')
    Assert-That ((Get-FileHash -LiteralPath $file.FullName).Hash -ceq $known.ToUpperInvariant()) 'consumer must see the pinned bytes'
    if ($IsWindows) {
      $writer = $null
      try { $writer = [IO.File]::Open($file.FullName, 'Open', 'Write', 'ReadWrite') } catch [IO.IOException] {}
      try { Assert-That ($null -eq $writer) 'installer input must deny concurrent writes' } finally { if ($writer) { $writer.Dispose() } }
    }
    Assert-That ($proof.comparison -ceq 'matched') 'consumer identity'
  }
  Invoke-WithCandidateMsi @inputs -Verify $check
  Assert-That ($called.Count -eq 1 -and -not (Test-Path -LiteralPath $called[0])) 'release only the owned staging file after use'
  $read = { Get-Content -LiteralPath (Join-Path $out 'msi-identity.json') -Raw | ConvertFrom-Json }
  $record = & $read
  Assert-That ($record.mode -ceq 'Distribution' -and $record.expectedMsiSha256 -ceq $known.ToUpperInvariant() -and
    $record.observedMsiSha256 -ceq $record.expectedMsiSha256) 'record both independent and observed values'

  $unexpected = { throw 'verifier was reached unexpectedly' }
  Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify $unexpected } 'SHA-256 mismatch'
  $record = & $read
  Assert-That ($record.comparison -ceq 'mismatch' -and $record.observedMsiSha256 -ne $record.expectedMsiSha256) 'preserve mismatch evidence'
  foreach ($invalid in @('', 'abc', ('g' * 64), ($known + "`n"))) {
    $inputs.ExpectedSha256 = $invalid
    Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify $unexpected } '64-hex-character'
  }
  $inputs.ExpectedSha256 = $known
  foreach ($badPath in @((Join-Path $root 'missing.msi'), $wrong, $workspace)) {
    $inputs.SourcePath = $badPath
    Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify $unexpected } 'cannot find path|non-empty MSI file'
  }
  $empty = Join-Path $root 'empty.msi'
  [IO.File]::WriteAllBytes($empty, [byte[]]::new(0))
  $inputs.SourcePath = $empty
  Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify $unexpected } 'non-empty MSI file'
  $inputs.SourcePath = $origin
  [IO.File]::WriteAllText($origin, 'abc')
  Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify { throw 'simulated consumer failure' } } 'simulated consumer failure'
  Assert-That (@(Get-ChildItem -LiteralPath $workspace).Count -eq 0 -and (Test-Path -LiteralPath $origin)) 'cleanup after consumer failure preserves the supplied MSI'
  # CreateNew must not take ownership of a pre-existing file, even on failure.
  $alreadyThere = Join-Path $workspace 'distribution-candidate.msi'
  [IO.File]::WriteAllText($alreadyThere, 'not ours')
  $collisionRefused = $false
  try { Invoke-WithCandidateMsi @inputs -Verify $unexpected } catch [IO.IOException] { $collisionRefused = $true }
  Assert-That ($collisionRefused -and [IO.File]::ReadAllText($alreadyThere) -ceq 'not ours') 'never delete a pre-existing staging path'
  [IO.File]::Delete($alreadyThere)

  # A read-only / hidden source does not transfer attributes to our byte copy.
  # We own only the synthetic test source below; restore its original attributes for cleanup.
  $oldAttributes = [IO.File]::GetAttributes($origin)
  try {
    $flags = $oldAttributes -bor [IO.FileAttributes]::ReadOnly
    if ($IsWindows) { $flags = $flags -bor [IO.FileAttributes]::Hidden }
    [IO.File]::SetAttributes($origin, $flags)
    $beforeAttributes = [IO.File]::GetAttributes($origin)
    Invoke-WithCandidateMsi @inputs -Verify {
      param($stagedFile)
      Assert-That (([IO.File]::GetAttributes($stagedFile.FullName) -band ([IO.FileAttributes]::ReadOnly -bor [IO.FileAttributes]::Hidden)) -eq 0) 'staged bytes did not inherit source attributes'
    }
    $inputs.ExpectedSha256 = '0' * 64
    Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify $unexpected } 'SHA-256 mismatch'
    Assert-That ((& $read).comparison -ceq 'mismatch' -and @(Get-ChildItem -LiteralPath $workspace -Force).Count -eq 0) 'hash rejection survives cleanup of a staged read-only-source copy'
    Assert-That ([IO.File]::GetAttributes($origin) -eq $beforeAttributes -and [IO.File]::ReadAllText($origin) -ceq 'abc') 'keep source bytes and attributes unchanged'
  } finally { [IO.File]::SetAttributes($origin, $oldAttributes) }
  $inputs.ExpectedSha256 = $known
  $inputs.Mode = 'RebuiltCandidate'
  Assert-Refused { Invoke-WithCandidateMsi @inputs -Verify $unexpected } 'Only Distribution'
  $inputs.ExpectedSha256 = ''
  Invoke-WithCandidateMsi @inputs -Verify {
    param($file,$proof)
    Assert-That ($file.FullName -eq $origin -and $proof.comparison -ceq 'not-pinned' -and
      $null -eq $proof.expectedMsiSha256) 'same-source rebuild never establishes release byte identity'
  }
  Assert-That ((& $read).mode -ceq 'RebuiltCandidate') 'record rebuild mode'
  Assert-That (@(Get-ChildItem -LiteralPath $out -File).Count -eq 1) 'only JSON evidence; no installer uploads'

  [IO.File]::WriteAllText($origin, 'different later input')
  $main = Join-Path $PSScriptRoot 'test-windows-candidate-packages.ps1'
  $argsForMain = @{ DistributionMsiPath=$origin; ExpectedMsiSha256=$known; ZipPath=$wrong + '.missing'; ExpectedUiJar=$wrong + '.missing'; EvidenceDirectory=$out }
  if ($IsWindows -and $env:GITHUB_ACTIONS -eq 'true' -and $env:RUNNER_ENVIRONMENT -eq 'github-hosted' -and
      $env:RUNNER_OS -eq 'Windows' -and $env:RUNNER_ARCH -eq 'X64') {
    # This call runs before Java setup. The malformed sample must be refused
    # solely on its hash, before timezone changes, probe compilation, COM or install.
    $entryEvidence = Join-Path $temp ('microproject-pin-negative-' + [guid]::NewGuid().ToString('N'))
    [void][IO.Directory]::CreateDirectory($entryEvidence)
    try {
      $argsForMain.EvidenceDirectory = $entryEvidence
      $argsForMain.Remove('ExpectedMsiSha256')
      Assert-Refused { & $main @argsForMain } '64-hex-character'
      $badRecord = Get-Content -LiteralPath (Join-Path $entryEvidence 'msi-identity.json') -Raw | ConvertFrom-Json
      Assert-That ($null -eq $badRecord.observedMsiSha256) 'an omitted pin must not enter the package pipeline'
      Remove-Item -LiteralPath (Join-Path $entryEvidence 'msi-identity.json')
      $argsForMain.ExpectedMsiSha256 = $known
      Assert-Refused { & $main @argsForMain } 'SHA-256 mismatch'
      $actual = Get-Content -LiteralPath (Join-Path $entryEvidence 'msi-identity.json') -Raw | ConvertFrom-Json
      Assert-That ($actual.comparison -ceq 'mismatch' -and @(Get-ChildItem -LiteralPath $entryEvidence -File).Count -eq 1) 'entry point stopped before package processing'
    } finally { [IO.Directory]::Delete($entryEvidence, $true) }
  } else {
    Assert-Refused { & $main @argsForMain } 'disposable GitHub-hosted Windows x64 runner'
  }
  Write-Host 'PASS: pinned MSI identity, mismatch and malformed input, rebuild, cleanup, and entry-point guard'
} finally { [IO.Directory]::Delete($root, $true) }

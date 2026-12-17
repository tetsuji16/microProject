# Pin the bytes that the installer will actually read. No installers or processes
# are started here; tests may call this helper with ordinary temporary files.
function Invoke-WithCandidateMsi {
  param(
    [ValidateSet('RebuiltCandidate', 'Distribution')][string] $Mode,
    [string] $SourcePath, [string] $ExpectedSha256, [string] $Workspace,
    [string] $EvidenceDirectory, [scriptblock] $Verify
  )
  $identity = [ordered]@{
    mode = $Mode
    expectedMsiSha256 = $null
    observedMsiSha256 = $null
    comparison = 'not-checked'
  }
  $lock = $null
  $staged = $null
  try {
    try {
      if ($Mode -eq 'Distribution') {
        if ($ExpectedSha256 -cnotmatch '\A[0-9a-fA-F]{64}\z') {
          throw 'Distribution requires an independently supplied 64-hex-character ExpectedMsiSha256.'
        }
        $identity.expectedMsiSha256 = $ExpectedSha256.ToUpperInvariant()
      } elseif ($ExpectedSha256) {
        throw 'Only Distribution accepts an expected MSI SHA-256.'
      }
      $source = Get-Item -LiteralPath $SourcePath -Force -ErrorAction Stop
      if ($source -isnot [IO.FileInfo] -or $source.Extension -ine '.msi' -or $source.Length -eq 0) {
        throw 'Expected a non-empty MSI file.'
      }
      $msi = $source
      if ($Mode -eq 'Distribution') {
        # Never hand the external source path to msiexec. Copy into the newly
        # created, runner-owned workspace, not the uploaded evidence directory.
        $destination = Join-Path $Workspace 'distribution-candidate.msi'
        # Copy bytes, not file attributes (a read-only supplied MSI must remain
        # read-only, but must not prevent removal of our staged file).
        $inputStream = [IO.File]::Open($source.FullName, 'Open', 'Read', 'Read')
        try {
          $outputStream = [IO.File]::Open($destination, 'CreateNew', 'Write', 'None')
          # Never adopt a pre-existing path. Once CreateNew succeeds, a
          # partial copy belongs to us too, even if CopyTo or Dispose fails.
          $staged = $destination
          try { $inputStream.CopyTo($outputStream) } finally { $outputStream.Dispose() }
        } finally { $inputStream.Dispose() }
        $msi = Get-Item -LiteralPath $staged
      }
      # On Windows FileShare.Read excludes writers and rename/delete while the
      # same path is consumed by both the metadata reader and Windows Installer.
      $lock = [IO.File]::Open($msi.FullName, 'Open', 'Read', 'Read')
      $identity.observedMsiSha256 = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($lock))
      if ($Mode -eq 'Distribution') {
        if ($identity.observedMsiSha256 -cne $identity.expectedMsiSha256) {
          $identity.comparison = 'mismatch'
          throw 'Distribution MSI SHA-256 mismatch; installation refused.'
        }
        $identity.comparison = 'matched'
      } else {
        # Retain the pre-existing rebuilt-candidate installer file-sharing
        # behavior; only the Distribution path is a byte-identity proof.
        $lock.Dispose()
        $lock = $null
        $identity.comparison = 'not-pinned'
      }
    } finally {
      $identity | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $EvidenceDirectory 'msi-identity.json') -ErrorAction Stop
    }
    & $Verify $msi $identity $source.Name
  } finally {
    if ($null -ne $lock) { $lock.Dispose() }
    if ($null -ne $staged) { [IO.File]::Delete($staged) }
  }
}

# Run on the output path printed by Record-2719.ps1. Nonzero exit on null evidence.
param([Parameter(Mandatory=$true)][string]$Evidence)
$ErrorActionPreference='Stop'
function ReadReceipt($Phase) {
  $r=Get-Content -LiteralPath (Join-Path $Evidence "$Phase/receipt.json") -Raw | ConvertFrom-Json
  foreach($f in $r.files) {
    if ($f.captureError) {
      if ($f.path -match '\.(lck|lock)$') { Write-Warning "Transient lock unreadable at ${Phase}: $($f.path)"; continue }
      throw "Inconclusive: ${Phase} $($f.path): $($f.captureError)"
    }
    $p=Join-Path $Evidence "$Phase/$($f.path)"
    if ((Get-FileHash -LiteralPath $p).Hash -ne $f.sha256) { throw "Invalid capture: $p" }
  }
  $m=@($r.files | Where-Object {$_.path -eq 'Trial.mpo' -and $_.sha256})
  if($m.Count -ne 1){throw "Missing canonical MPO at $Phase"}
  return $m[0].sha256
}
$e=Get-Content -LiteralPath (Join-Path $Evidence 'environment.json') -Raw | ConvertFrom-Json
if ($e.timezone -ne 'Tokyo Standard Time') { throw "Expected JST; received $($e.timezone)" }
$a=ReadReceipt '01-new'
$b=ReadReceipt '02-linked'
$c=ReadReceipt '03-before-save'
$d=ReadReceipt '04-after-save'
$f=ReadReceipt '05-after-exit'
$g=ReadReceipt '06-reopened'
if($a -eq $b){throw 'Initial dependency edit did not persist'}
if($b -ne $c){throw 'Canonical MPO unexpectedly changed before final Ctrl+S'}
$warning=(Get-Content -LiteralPath (Join-Path $Evidence 'warnings.txt') -Raw).Trim()
if($warning -ne 'NONE'){throw "Warning requires classification (save/recovery conflict must not pass): $warning"}
if($c -eq $d){throw 'Final Ctrl+S did not change canonical MPO'}
if($d -ne $f -or $f -ne $g){throw 'Close/exit/reopen changed canonical MPO'}
$v=Get-Content -LiteralPath (Join-Path $Evidence 'reopened.json') -Raw | ConvertFrom-Json
if($v.progress -ne '50' -or $v.start -ne '2026-12-25' -or $v.predecessor -notmatch '^1\s*FS\s*\+\s*1\s*(d|day|日)$'){
  throw "Fresh reopen did not show independent expected values: $($v | ConvertTo-Json -Compress)"
}
Write-Host 'Captured canonical persistence matches expected values. Still verify actual input sequence, sole process, and absence of external recovery before declaring a physical-test pass.'

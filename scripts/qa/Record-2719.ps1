# Windows PowerShell 5.1+. Run interactively alongside the installed Windows app.
# Never use a real project. Exit other microProject instances before starting.
param([Parameter(Mandatory=$true)][ValidatePattern('^[0-9a-f]{40}$')][string]$ProductSha,
      [Parameter(Mandatory=$true)][string]$Installer)
$ErrorActionPreference='Stop'
$root=Join-Path $env:TEMP ('microProject-2719-'+[guid]::NewGuid())
$work=Join-Path $root 'project'
New-Item -Type Directory -Path $work | Out-Null
$original=Join-Path $work 'Trial.mpo'
@{productSource=$ProductSha;installer=(Get-FileHash -LiteralPath $Installer).Hash;timezone=(Get-TimeZone).Id;culture=(Get-Culture).Name} | ConvertTo-Json | Set-Content "$root/environment.json"
function Snapshot([string]$Phase){
  $out=Join-Path $root $Phase
  New-Item -Type Directory -Path $out | Out-Null
  $files=@(Get-ChildItem $work -Recurse -Force -File | ForEach-Object {
    $rel=$_.FullName.Substring($work.Length+1)
    $dst=Join-Path $out $rel
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dst)) | Out-Null
    try {
      Copy-Item -LiteralPath $_.FullName -Destination $dst
      @{path=$rel;sha256=(Get-FileHash -LiteralPath $dst).Hash;length=(Get-Item -LiteralPath $dst).Length}
    } catch { @{path=$rel;captureError=$_.Exception.Message} }
  })
  $windows=@(Get-Process | Where-Object {$_.MainWindowTitle -match 'microProject|Trial'} | Select-Object Id,ProcessName,MainWindowTitle)
  @{utc=[DateTime]::UtcNow.ToString('o');files=$files;visibleWindows=$windows} | ConvertTo-Json -Depth 6 | Set-Content "$out/receipt.json"
}
Write-Host "Evidence: $root   New project MUST be saved as $original"
Read-Host 'Use JST, standard Mon-Fri 8h calendar. Create NEW forward project Mon 2026-12-21. Add Planning 3d, Implementation 1d; save as indicated, close document. Enter'
Snapshot '01-new'
Read-Host 'Reopen original, set Implementation predecessor to 1 (FS), Ctrl+S, close. Enter'
Snapshot '02-linked'
Read-Host 'Reopen original, edit predecessor to 1FS+1d; acknowledge any warning; Ctrl+Z then Ctrl+Y; enter Planning % Work Complete = 50, commit cell. Before saving, Enter'
Snapshot '03-before-save'
Read-Host 'Ctrl+S once. Record any warnings verbatim, including conflict type, keys and recovery path; wait for save to finish. Enter'
Snapshot '04-after-save'
(Read-Host 'Exact warning and recovery path, or NONE') | Set-Content "$root/warnings.txt"
Read-Host 'Close without another save, exit fully. Enter'
Snapshot '05-after-exit'
Read-Host 'Start a fresh process and open original by exact path (not Recent or a recovery copy). Inspect values. Enter'
$pred=Read-Host 'Observed predecessor'
$progress=Read-Host 'Observed Planning % Work Complete (numeric only)'
$start=Read-Host 'Observed Implementation start (YYYY-MM-DD)'
@{predecessor=$pred;progress=$progress;start=$start;expected='one FS link with one working day lag; 50%; 2026-12-25 on stated calendar'} | ConvertTo-Json | Set-Content "$root/reopened.json"
Snapshot '06-reopened'
Write-Host "Evidence in $root. Never count capture errors as success. Inspect changed original, warnings, and every recovery copy separately. Copy external recovery evidence separately without modifying the original. A visible-window inventory alone does not prove single-process ownership. This recorder is not an automated pass verdict."

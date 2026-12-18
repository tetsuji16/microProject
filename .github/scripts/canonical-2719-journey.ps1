# Opt-in installed MSI reproduction of issue 2719. Called only on disposable Windows.
function Assert-2719Foreground {
  $h = [IntPtr]::new($WindowHandle)
  $process.Refresh()
  if ($process.HasExited -or $process.MainWindowHandle -ne $h -or
      [LegacyMpoNativeDialog]::WindowPid($h) -ne $ProcessId -or
      [LegacyMpoNativeDialog]::GetForegroundWindow() -ne $h) { throw 'Refusing input outside owned foreground main window.' }
}

function Get-2719Hash { (Get-FileHash -LiteralPath $SavedPath -Algorithm SHA256).Hash }

function Record-2719Files([string] $stage) {
  $stem = [IO.Path]::GetFileNameWithoutExtension($SavedPath)
  $dir = Split-Path -Parent $SavedPath
  $entries = @(Get-ChildItem -LiteralPath $dir -File -Force | Where-Object { $_.Name.StartsWith($stem,[StringComparison]::OrdinalIgnoreCase) } | ForEach-Object {
    $hash = try { (Get-FileHash -LiteralPath $_.FullName -ErrorAction Stop).Hash } catch { 'unreadable' }
    [ordered]@{name=$_.Name; length=$_.Length; modifiedUtc=$_.LastWriteTimeUtc.ToString('o'); sha256=$hash}
  })
  $entries | ConvertTo-Json -Depth 4 -AsArray | Set-Content -LiteralPath (Join-Path $evidence "2719-$Phase-$stage-files.json")
  return @($entries | Where-Object { $_.name -like '*.mpo' -and $_.name -ine [IO.Path]::GetFileName($SavedPath) })
}

function Save-2719Canonical([string] $stage) {
  Add-Check "$stage no file writes before Ctrl+S" $FirstSavedSha256 (Get-2719Hash)
  $prior = @(Record-2719Files "before-$stage")
  Add-Check "$stage no recovery before Ctrl+S" 0 $prior.Count
  Assert-2719Foreground
  [System.Windows.Forms.SendKeys]::SendWait('^s')
  $limit = [DateTime]::UtcNow.AddSeconds(30)
  $after = $FirstSavedSha256
  do {
    Start-Sleep -Milliseconds 200
    if (Get-ChildItem -LiteralPath (Split-Path -Parent $SavedPath) -Filter '*.conflict-*.mpo' -File) { break }
    try { $null = Read-MpoMeta $SavedPath; $after = Get-2719Hash } catch [IO.IOException] { continue }
  } while ($after -eq $FirstSavedSha256 -and [DateTime]::UtcNow -lt $limit)
  $copies = @(Record-2719Files "after-$stage")
  Add-Check "$stage no conflict/recovery copy" 0 $copies.Count
  if ($after -ceq $FirstSavedSha256) { throw 'Ordinary Ctrl+S did not update the canonical target.' }
  Assert-2719Foreground
  $script:extra.savedSha256 = $after
  Add-Fact "$stage Ctrl+S canonical hash transition" "$FirstSavedSha256 -> $after"
}

function Test-2719State([string] $stage,[string] $date,[string] $pct,[string] $link) {
  $s = Wait-Snapshot { param($v) (Get-TaskRow $v 'Implementation').startDate -ceq $date -and ((Get-TaskRow $v 'Planning').percentWorkComplete -replace '\s','') -ceq "$pct%" }
  Add-Check "$stage distinct Planning/Implementation rows" 2 @($s.rows | Where-Object { $_.name -cin @('Planning','Implementation') }).Count
  Add-Check "$stage Planning start" '2026-12-18' (Get-TaskRow $s 'Planning').startDate
  Add-Check "$stage Planning finish" '2026-12-22' (Get-TaskRow $s 'Planning').finishDate
  Add-Check "$stage Planning work complete" "$pct%" ((Get-TaskRow $s 'Planning').percentWorkComplete -replace '\s','')
  Add-Check "$stage Implementation start" $date (Get-TaskRow $s 'Implementation').startDate
  Add-Check "$stage Implementation finish" $date (Get-TaskRow $s 'Implementation').finishDate
  $d = Send-ProbeCommand @('dependencies')
  $rows = @($d.tasks | Where-Object { $_.name -ceq 'Implementation' })
  Add-Check "$stage Implementation Gantt row" 1 $rows.Count
  $deps = @($rows[0].predecessors)
  if ($link -ceq 'none') { Add-Check "$stage no dependency" 0 $deps.Count; return }
  Add-Check "$stage one dependency" 1 $deps.Count
  Add-Check "$stage predecessor" 'Planning' $deps[0].predecessor
  Add-Check "$stage link type" 'FS' $deps[0].kind
  # Encoded duration stores six unit/flags bits at positions 57..62.
  # A wrong lag by a minute can land on the same displayed day: check it numerically too.
  $rawLag = [long]$deps[0].lag
  if ($rawLag -lt 0) { throw "$stage unexpected negative lag: $rawLag" }
  $millis = $rawLag -band (([long]1 -shl 57) - 1)
  $expectedMillis = if ($link -ceq 'zero') { 0 } else { 28800000 }
  Add-Check "$stage dependency working milliseconds" $expectedMillis $millis
  Add-Fact "$stage encoded lag" $rawLag
}

function Invoke-Canonical2719 {
  if ($Phase -eq 'first') {
    if (Test-Path -LiteralPath $SavedPath) { throw '2719 target is not fresh.' }
    $null = Send-ProbeCommand @('welcome','create')
    $created = Send-ProbeCommand @('create-project','Canonical save repro','12/18/26') 120
    Add-Check 'start typed in New Project' '12/18/26' $created.typedStart
    $null = Send-ProbeCommand @('add-task','0','Planning')
    $null = Send-ProbeCommand @('add-task','1','Implementation')
    $null = Send-ProbeCommand @('edit','Planning','Field.duration','3d')
    Test-2719State 'fresh' '2026-12-18' '0' 'none'
    $null = Send-ProbeCommand @('backstage','saveAs','RibbonSaveProjectAs')
    Invoke-NativeFilePicker -Path $SavedPath -Purpose 'Initial canonical 2719 Save As'
    $meta = Wait-SavedMpo $SavedPath
    Add-Check 'writer version' $MsiProductVersion $meta.applicationVersion
    $script:extra.savedSha256 = Get-2719Hash
    return
  }
  $null = Send-ProbeCommand @('welcome','open')
  Invoke-NativeFilePicker -Path $SavedPath -Purpose "Reopen canonical 2719 $Phase"
  $null = Send-ProbeCommand @('await-rows','Planning','Implementation') 90
  if ($Phase -eq 'second') {
    Test-2719State 'reopened fresh' '2026-12-18' '0' 'none'
    Assert-2719Foreground
    $edit = Send-ProbeCommand @('edit-predecessor-2719','Implementation','1')
    Add-Fact 'first edit known lock warning' $edit.knownLockWarning
    Test-2719State 'added predecessor' '2026-12-23' '0' 'zero'
    Save-2719Canonical 'first-FS'
  } elseif ($Phase -eq 'third') {
    Test-2719State 'reopened first FS' '2026-12-23' '0' 'zero'
    Assert-2719Foreground
    $edit = Send-ProbeCommand @('edit-predecessor-2719','Implementation','1FS+1d')
    Add-Fact 'lag edit known lock warning' $edit.knownLockWarning
    Test-2719State 'lag changed' '2026-12-24' '0' 'day'
    Assert-2719Foreground
    [System.Windows.Forms.SendKeys]::SendWait('^z')
    Test-2719State 'immediate Undo' '2026-12-23' '0' 'zero'
    Assert-2719Foreground
    [System.Windows.Forms.SendKeys]::SendWait('^y')
    Test-2719State 'immediate Redo' '2026-12-24' '0' 'day'
    Assert-2719Foreground
    $null = Send-ProbeCommand @('edit','Planning','Field.percentWorkComplete','50')
    Test-2719State 'work complete before save' '2026-12-24' '50' 'day'
    Save-2719Canonical 'lag-progress'
  } else {
    Test-2719State 'final independent reopen' '2026-12-24' '50' 'day'
    Add-Check 'no rewrite on final open' $FirstSavedSha256 (Get-2719Hash)
    Add-Check 'no recovery after final open' 0 @(Record-2719Files 'reopened').Count
  }
}

# Pure checks shared by the Windows candidate runner and deterministic tests.
# WMI uses microseconds; allow only representation rounding between its
# CreationDate and the Process object's original StartTime.
function Test-CandidateProcessBirth {
  param([DateTime] $First, [DateTime] $Second)
  return [Math]::Abs(($First.ToUniversalTime() - $Second.ToUniversalTime()).Ticks) -le [TimeSpan]::TicksPerMillisecond
}

function Select-CandidateProcessRows {
  param(
    [int] $LauncherId, [DateTime] $LauncherStart, [string] $Executable, [object[]] $Rows
  )
  $launcherRows = @($Rows | Where-Object { $_.ProcessId -eq $LauncherId })
  if ($launcherRows.Count -ne 1) { return }
  $launcherRow = $launcherRows[0]
  if ($launcherRow.ExecutablePath -ine $Executable -or $launcherRow.CreationDate -isnot [DateTime] -or
      -not (Test-CandidateProcessBirth $launcherRow.CreationDate $LauncherStart)) { return }

  $launcherRow
  foreach ($row in $Rows) {
    # jpackage on Windows may create a direct second instance of the same EXE
    # for the desktop while its original instance owns only a message window.
    if ($row.ProcessId -ne $LauncherId -and $row.ParentProcessId -eq $LauncherId -and
        $row.ExecutablePath -ieq $Executable -and $row.CreationDate -is [DateTime] -and
        $row.CreationDate.ToUniversalTime() -ge $launcherRow.CreationDate.ToUniversalTime()) {
      $row
    }
  }
}

function Test-CandidateWindowEvidence {
  param(
    [object] $OwnedRow, [int] $ObservedId, [DateTime] $ObservedStart, [IntPtr] $Handle, [string] $Title
  )
  return ($OwnedRow.ProcessId -eq $ObservedId -and
          (Test-CandidateProcessBirth $OwnedRow.CreationDate $ObservedStart) -and
          $Handle -ne [IntPtr]::Zero -and $Title -ceq 'microProject')
}

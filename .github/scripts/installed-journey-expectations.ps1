# Fixed expected values for the installed-MSI save/reopen journeys. Dates are
# the days displayed by the task sheet under Windows "Tokyo Standard Time".
# They are written here, not read back from the application, so a value that
# is merely identical before and after saving can never pass on its own.

# Version expected in the newly SAVED copy of either journey, not in its input.
$ExpectedSavedMpoFormatVersion = '2.0'

$LegacyPredecessor = 'Predecessor — 8h'
$LegacySuccessor = 'Successor — partial progress'
$LegacyGanttTask = 'Gantt linked task'

# Original fixture: Predecessor Monday 2030-06-03 (8h), Successor Tuesday 2030-06-04.
$LegacyExpected = [ordered]@{
  openedPredecessorStart = '2030-06-03'
  openedSuccessorStart = '2030-06-04'
  # Sheet edit: Predecessor Duration typed as 2d (16h) -> finishes Tuesday and
  # pushes the finish-to-start Successor from Tuesday to Wednesday.
  editedDuration = '2d'
  editedDurationDisplayed = '2 days'
  editedPredecessorFinish = '2030-06-04'
  editedSuccessorStart = '2030-06-05'
  # Gantt drag Successor -> new task makes a finish-to-start link; the new
  # one-day task starts the working day after the Successor finishes.
  ganttTaskStart = '2030-06-06'
  ganttDependencyPredecessor = $LegacySuccessor
  ganttDependencyKind = 'FS'
  ganttDependencyLag = '0'
  ganttTaskPredecessorsDisplayed = '2'
  ccpmTasks = '3'
  # Two 8-hour tasks plus the linked 8-hour follow-up and an extra 8-hour day; 32h at 50% is 16h.
  ccpmBuffer = '16h'
}

$NewProjectName = 'Installed new journey'
$NewProjectStart = '6/3/30'
$NewDesign = 'Design'
$NewBuild = 'Build'
$NewDeliver = 'Deliver'
$NewExpected = [ordered]@{
  initialStart = '2030-06-03'
  # Sheet edit: Design Duration typed as 3d -> Monday 06-03 to Wednesday 06-05.
  editedDuration = '3d'
  editedDurationDisplayed = '3 days'
  editedDesignFinish = '2030-06-05'
  # Gantt drag Design -> Build: finish-to-start, Build starts Thursday.
  linkedBuildStart = '2030-06-06'
  ganttDependencyPredecessor = $NewDesign
  ganttDependencyKind = 'FS'
  ganttDependencyLag = '0'
  buildPredecessorsDisplayed = '1'
  ccpmTasks = '2'
  # Three 8-hour days for Design plus one 8-hour day for Build; 32h at 50% is 16h.
  ccpmBuffer = '16h'
}

# Backward plan of three 2-hour tasks (June 17, June 24 and July 1, 08:00-10:00, each
# "start no later than"), where the second follows the first. Scheduled from the start
# they all move to June 17; the second starts when the first finishes at 10:00 and takes
# the two working hours that are left before the lunch break at 12:00.
$BackwardForwardPlan = @(
  [ordered]@{ name = 'Backward QA T1'; constraintDate = '2030-06-17T08:00:00'; start = '2030-06-17T08:00:00'; finish = '2030-06-17T10:00:00' }
  [ordered]@{ name = 'Backward QA T2'; constraintDate = '2030-06-24T08:00:00'; start = '2030-06-17T10:00:00'; finish = '2030-06-17T12:00:00' }
  [ordered]@{ name = 'Backward QA T3'; constraintDate = '2030-07-01T08:00:00'; start = '2030-06-17T08:00:00'; finish = '2030-06-17T10:00:00' }
)
# The standard MSPDI header currently holds the finish calculated from the start, not the
# backward finish that was typed (see BackwardProjectFinishAnchorTest).
$BackwardCalculatedFinish = '2030-06-17T12:00:00'

# Only called for newly saved copies (never to impose the current format on a legacy input).
function Read-MpoMeta([string] $Path) {
  $zip = [IO.Compression.ZipFile]::OpenRead($Path)
  try {
    $docs = @{}
    foreach ($name in @('meta.xml', 'META-INF/manifest.xml')) {
      $entries = @($zip.Entries | Where-Object { $_.FullName -ceq $name })
      if ($entries.Count -ne 1) { throw "Expected exactly one $name entry in $Path." }
      $reader = [IO.StreamReader]::new($entries[0].Open(), [Text.Encoding]::UTF8)
      try { $docs[$name] = [xml]$reader.ReadToEnd() } finally { $reader.Dispose() }
    }
    $meta = $docs['meta.xml'].meta
    return [ordered]@{
      entries = @($zip.Entries | ForEach-Object { $_.FullName })
      formatVersion = $meta.formatVersion
      manifestFormatVersion = $docs['META-INF/manifest.xml'].manifest.formatVersion
      generator = $meta.generator
      applicationVersion = $meta.applicationVersion
    }
  } finally { $zip.Dispose() }
}

function Get-JourneySavedDigest([string] $Path, [string] $FirstSavedSha256) {
  if ($FirstSavedSha256 -cnotmatch '\A[0-9A-F]{64}\z') {
    throw 'Missing or invalid first-phase savedSha256; cannot confirm saved-copy identity.'
  }
  $actual = (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash
  if ($actual -cne $FirstSavedSha256) {
    throw "Saved copy differs from the first-phase savedSha256: expected '$FirstSavedSha256', observed '$actual'."
  }
  return $actual
}

function Assert-JourneyNormalExit([bool] $Requested, [int] $ExitCode) {
  if (-not $Requested -or $ExitCode -ne 0) {
    throw "Application did not exit normally: CloseMainWindow=$Requested, exitCode=$ExitCode."
  }
}

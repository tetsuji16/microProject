# Fixed expected values for the installed-MSI save/reopen journeys. Dates are
# the days displayed by the task sheet under Windows "Tokyo Standard Time".
# They are written here, not read back from the application, so a value that
# is merely identical before and after saving can never pass on its own.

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
  ganttTaskPredecessorsDisplayed = $null
  ccpmTasks = '3'
  ccpmBuffer = $null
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
  buildPredecessorsDisplayed = $null
  ccpmTasks = '2'
  ccpmBuffer = $null
}

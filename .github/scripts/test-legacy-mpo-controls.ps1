$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'legacy-mpo-controls.ps1')

$filename = [pscustomobject]@{ ClassName = 'Edit'; Id = 1148; ParentClass = 'ComboBox'; ParentId = 1148 }
$search = [pscustomobject]@{ ClassName = 'Edit'; Id = 0; ParentClass = 'Search Box'; ParentId = 0 }
$container = [pscustomobject]@{ ClassName = 'ComboBox'; Id = 1148; ParentClass = 'ComboBoxEx32'; ParentId = 1148 }
$selected = @(Select-LegacyFilenameEdit @($filename, $search, $container))
if ($selected.Count -ne 1 -or -not [object]::ReferenceEquals($selected[0], $filename)) {
  throw 'The hosted Windows filename field must be distinguished from search and its containers.'
}
$saveAs = [pscustomobject]@{ ClassName = 'Edit'; Id = 1001; ParentClass = 'ComboBox'; ParentId = 0 }
$selectedSaveAs = @(Select-LegacyFilenameEdit @($saveAs, $search, $container))
if ($selectedSaveAs.Count -ne 1 -or -not [object]::ReferenceEquals($selectedSaveAs[0], $saveAs)) {
  throw 'The hosted Windows Save As filename field must be selected.'
}
if (@(Select-LegacyFilenameEdit @($search, $container)).Count -ne 0) {
  throw 'A missing filename field must not match another control.'
}
'PASS: filename edit selected from the hosted Windows control hierarchy'

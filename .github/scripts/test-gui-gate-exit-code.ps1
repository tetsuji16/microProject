$ErrorActionPreference = 'Stop'

$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$childScript = Join-Path $PSScriptRoot 'run-gui-gate-child.ps1'
$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) "gui-gate-exit-code-$([Guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Path $testRoot | Out-Null

function Invoke-ExitCodeCase([string]$name, [string[]]$gradleArguments, [bool]$expectSuccess) {
  $caseRoot = Join-Path $testRoot $name
  New-Item -ItemType Directory -Path $caseRoot | Out-Null
  $exitCodeFile = Join-Path $caseRoot 'exit-code.txt'
  $configurationFile = Join-Path $caseRoot 'invocation.json'
  $configuration = @{
    WorkingDirectory = $repositoryRoot
    GradleWrapper = Join-Path $repositoryRoot 'gradlew.bat'
    Arguments = $gradleArguments
    ExitCodeFile = $exitCodeFile
  } | ConvertTo-Json -Depth 4
  [System.IO.File]::WriteAllText($configurationFile, $configuration,
    [System.Text.UTF8Encoding]::new($false))

  $stdout = Join-Path $caseRoot 'stdout.log'
  $stderr = Join-Path $caseRoot 'stderr.log'
  $childArguments = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}" -ConfigurationFile "{1}"' -f `
    $childScript, $configurationFile
  $windowsPowerShell = (Get-Command powershell.exe -ErrorAction Stop).Source
  $process = Start-Process -FilePath $windowsPowerShell `
    -ArgumentList $childArguments -PassThru -RedirectStandardOutput $stdout `
    -RedirectStandardError $stderr -WindowStyle Hidden
  if (-not $process.WaitForExit(180000)) {
    taskkill.exe /PID $process.Id /T /F | Out-Null
    throw "Timed out running $name Gradle exit-code test case."
  }

  if (-not (Test-Path -LiteralPath $exitCodeFile)) {
    $errorText = if (Test-Path -LiteralPath $stderr) { Get-Content -LiteralPath $stderr -Raw } else { '' }
    throw "$name did not record an exit code. Child stderr: $errorText"
  }
  $exitCodeText = (Get-Content -LiteralPath $exitCodeFile -Raw).Trim()
  $exitCode = 0
  if (-not [int]::TryParse($exitCodeText, [ref]$exitCode)) {
    throw "$name recorded an unparseable exit code: '$exitCodeText'"
  }
  if ($expectSuccess -and $exitCode -ne 0) {
    throw "$name expected exit code 0, got $exitCode. See $stderr"
  }
  if (-not $expectSuccess -and $exitCode -eq 0) {
    throw "$name expected a nonzero exit code, got 0. See $stderr"
  }
  Write-Host "$name recorded Gradle exit code $exitCode"
}

function Test-ExactGuiEvidence([string]$runnerScript, [string]$caseRoot) {
  $tokens = $null
  $parseErrors = $null
  $runnerAst = [System.Management.Automation.Language.Parser]::ParseFile($runnerScript, [ref]$tokens, [ref]$parseErrors)
  if ($parseErrors.Count -ne 0) { throw "GUI runner did not parse: $($parseErrors -join '; ')" }
  $assertions = @($runnerAst.FindAll({
    param($node)
    $node -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq 'Assert-ExactGuiTestEvidence'
  }, $false))
  if ($assertions.Count -ne 1) { throw 'Expected exactly one named-test evidence assertion in the GUI runner.' }
  # Load only the assertion so these checks do not start any GUI process.
  . ([scriptblock]::Create($assertions[0].Extent.Text))

  $class = 'com.microproject.ui.frame.GanttAnnotationWorkspaceGuiAcceptanceTest'
  $method = 'popupAndRibbonDialogsKeepOnePaintedWorkspaceChoice'
  $required = "$class.$method"
  $timestamp = [datetime]::UtcNow.ToString('O', [Globalization.CultureInfo]::InvariantCulture)
  $xml = '<testsuite name="{0}" tests="1" skipped="0" failures="0" errors="0" timestamp="{2}"><testcase name="{1}(Path)" classname="{0}" time="0.01"/></testsuite>' -f $class, $method, $timestamp
  $reportPath = Join-Path $caseRoot 'targeted-report.xml'
  Set-Content -LiteralPath $reportPath -Value $xml -Encoding utf8
  $report = Get-Item -LiteralPath $reportPath
  Assert-ExactGuiTestEvidence 'exact-test-fixture' @($report) $required

  function Confirm-EvidenceRejected([string]$name, [System.IO.FileInfo[]]$reports) {
    try {
      Assert-ExactGuiTestEvidence $name $reports $required
    } catch {
      if ($_.Exception.Message -like 'GUI gate *') { return }
      throw
    }
    throw "Exact GUI evidence unexpectedly passed: $name."
  }

  Confirm-EvidenceRejected 'missing report' @()
  Confirm-EvidenceRejected 'duplicate report' @($report, $report)
  $invalidReports = @{
    'another method' = $xml.Replace("$method(Path)", "${method}Other(Path)")
    'another class' = $xml.Replace($class, "$class.Other")
    'skipped report' = $xml.Replace('skipped="0"', 'skipped="1"')
    'failure report' = $xml.Replace('failures="0"', 'failures="1"')
    'error report' = $xml.Replace('errors="0"', 'errors="1"')
    'missing skip count' = $xml.Replace(' skipped="0"', '')
    'skipped testcase' = $xml.Replace('/></testsuite>', '><skipped message="Reference widths are defined for the Windows 100% display scale."/></testcase></testsuite>')
    'failed testcase' = $xml.Replace('/></testsuite>', '><failure/></testcase></testsuite>')
    'errored testcase' = $xml.Replace('/></testsuite>', '><error/></testcase></testsuite>')
    'nested failure' = $xml.Replace('/></testsuite>', '><diagnostic><problem:failure xmlns:problem="urn:synthetic-fixture"/></diagnostic></testcase></testsuite>')
    'namespaced nested suite' = $xml.Replace('</testsuite>', '<extra:testsuite xmlns:extra="urn:synthetic-fixture"/></testsuite>')
    'namespaced extra testcase' = $xml.Replace('</testsuite>', '<extra:testcase xmlns:extra="urn:synthetic-fixture"/></testsuite>')
    'nested suite' = $xml.Replace('</testsuite>', '<testsuite tests="0" failures="0" errors="0" skipped="0"/></testsuite>')
    'missing testcase' = '<testsuite tests="1" failures="0" errors="0" skipped="0"/>'
    'extra testcase' = $xml.Replace('</testsuite>', '<testcase classname="Other" name="outsideTarget"/></testsuite>')
  }
  foreach ($invalid in $invalidReports.GetEnumerator()) {
    Set-Content -LiteralPath $reportPath -Value $invalid.Value -Encoding utf8
    Confirm-EvidenceRejected $invalid.Key @((Get-Item -LiteralPath $reportPath))
  }
  # Three distinct suites model the XML produced by one Gradle invocation
  # with separate worker JVMs. No one matching class can mask another.
  Set-Content -LiteralPath $reportPath -Value $xml -Encoding utf8
  $otherClass = 'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest'
  $otherMethod = 'realLocalePreferencesPreserveBothEmbeddedDocumentLifetimes'
  $otherXml = $xml.Replace($class, $otherClass).Replace($method, $otherMethod)
  $otherPath = Join-Path $caseRoot 'other-report.xml'
  Set-Content -LiteralPath $otherPath -Value $otherXml -Encoding utf8
  $thirdClass = 'com.microproject.ui.dialog.PreferencesDialogGuiAcceptanceTest'
  $thirdMethod = 'formatSettingsSwitchBetweenFollowOsAndCustomAndKeepStoredValuesCompatible'
  $thirdXml = $xml.Replace($class, $thirdClass).Replace("$method(Path)", "$thirdMethod()")
  $thirdPath = Join-Path $caseRoot 'third-report.xml'
  Set-Content -LiteralPath $thirdPath -Value $thirdXml -Encoding utf8
  $batch = @("$class.$method", "$otherClass.$otherMethod", "$thirdClass.$thirdMethod")
  $reports = @((Get-Item -LiteralPath $thirdPath), (Get-Item -LiteralPath $reportPath), (Get-Item -LiteralPath $otherPath))
  $freshFloor = [datetime]::UtcNow.AddMinutes(-1)
  Assert-ExactGuiTestEvidence 'exact-test-batch' $reports $batch $freshFloor

  function Confirm-BatchRejected([string]$name, [System.IO.FileInfo[]]$candidates, [string[]]$selectors) {
    try {
      Assert-ExactGuiTestEvidence $name $candidates $selectors $freshFloor
    } catch {
      if ($_.Exception.Message -like 'GUI gate *') { return }
      throw
    }
    throw "Exact GUI batch evidence unexpectedly passed: $name."
  }
  Confirm-BatchRejected 'missing class in batch' @($reports[0], $reports[1]) $batch
  Confirm-BatchRejected 'duplicate class report in batch' @($reports[0], $reports[1], $reports[1]) $batch
  Confirm-BatchRejected 'duplicate selector' $reports @($batch[0], $batch[0], $batch[2])
  Set-Content -LiteralPath $otherPath -Value ($otherXml.Replace($otherMethod, 'otherMethod')) -Encoding utf8
  Confirm-BatchRejected 'unexpected method in batch' $reports $batch
  Set-Content -LiteralPath $otherPath -Value ($otherXml.Replace($timestamp, '2000-01-01T00:00:00Z')) -Encoding utf8
  Confirm-BatchRejected 'old XML copied to fresh report file' $reports $batch
  Set-Content -LiteralPath $otherPath -Value $otherXml -Encoding utf8
  (Get-Item -LiteralPath $otherPath).LastWriteTimeUtc = $freshFloor.AddSeconds(-1)
  Confirm-BatchRejected 'stale report in batch' $reports $batch
  Write-Host 'Exact GUI coverage evidence passed the named success and fail-closed cases.'
}

function Test-GuiProgressReport([string]$runnerScript) {
  $tokens = $null
  $parseErrors = $null
  $runnerAst = [System.Management.Automation.Language.Parser]::ParseFile($runnerScript, [ref]$tokens, [ref]$parseErrors)
  $function = $runnerAst.Find({
    param($node)
    $node -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq 'Get-GuiTestProgress'
  }, $true)
  . ([scriptblock]::Create($function.Extent.Text))
  $log = @(
    '> Task :microproject_ui:guiTest',
    'FirstTest > passes() STARTED', 'FirstTest > passes() PASSED',
    'SecondTest > cases(String, Path) > "a.json" STARTED', 'SecondTest > cases(String, Path) > "a.json" FAILED',
    'ThirdTest > hangs() STARTED', '    some output'
  )
  $cases = @{
    ($log -join "`r`n") = 'finished tests=2; running test=ThirdTest > hangs()'
    ($log[0..4] -join "`n") = 'finished tests=2; running test=none'
    '' = 'finished tests=0; running test=none'
  }
  foreach ($case in $cases.GetEnumerator()) {
    $actual = Get-GuiTestProgress $case.Key
    if ($actual -cne $case.Value) { throw "GUI progress report: expected '$($case.Value)', got '$actual'." }
  }
  Write-Host 'GUI progress report named the running test and counted the finished ones.'
}

try {
  Test-GuiProgressReport (Join-Path $PSScriptRoot 'run-gui-acceptance.ps1')
  Test-ExactGuiEvidence (Join-Path $PSScriptRoot 'run-gui-acceptance.ps1') $testRoot
  Invoke-ExitCodeCase 'success' @(':microproject_ui:tasks', '--max-workers=1', '--console=plain') $true
  Invoke-ExitCodeCase 'failure' @(':microproject_ui:no-such-gui-exit-code-test-task', '--console=plain') $false
  Write-Host 'GUI gate exit-code handoff passed success and failure cases.'
} finally {
  Remove-Item -LiteralPath $testRoot -Recurse -Force -ErrorAction SilentlyContinue
}

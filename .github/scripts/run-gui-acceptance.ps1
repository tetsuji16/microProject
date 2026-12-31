param(
  [ValidateSet('smoke', 'journeys', 'full', 'visual')]
  [string]$Suite = 'smoke',
  [string]$TestFilter,
  # Fixed source classes, intentionally separate from the ordinary GUI gate.
  [ValidateSet('keytips', 'task-form', 'ribbon-visual')]
  [string[]]$FocusedRibbonMatrix,
  [switch]$JapaneseImeOnly,
  [ValidateSet('ja', 'en', 'de')]
  [string]$Locale = 'ja',
  [ValidateSet('1.0', '1.25', '1.5')]
  [string]$Scale = '1.0',
  [switch]$StableReleaseGate,
  # The full suite can run functional, visual, and German parts on separate Windows runners.
  # 'all' runs them in order. The German part is a small named acceptance contract.
  [ValidateSet('all', 'functional', 'visual', 'german')]
  [string]$Part = 'all',
  # Step 1 of the full suite can be split by class: run part $Shard of $ShardCount.
  [int]$Shard = 0,
  [int]$ShardCount = 0
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
if (-not [string]::IsNullOrWhiteSpace($TestFilter) -and $TestFilter -notmatch '^com\.microproject(?:\.[A-Za-z_$][A-Za-z0-9_$]*){2,}$') {
  throw 'TestFilter must be a fully qualified com.microproject test class or method name containing only Java identifier segments.'
}
if ($Scale -eq '1.5' -and [string]::IsNullOrWhiteSpace($TestFilter) -and -not $FocusedRibbonMatrix) {
  throw '150% is supported only by explicit targeted GUI tests, not the ordinary acceptance gate.'
}
if ($FocusedRibbonMatrix -and ($JapaneseImeOnly -or $StableReleaseGate -or $Part -ne 'all' -or
    -not [string]::IsNullOrWhiteSpace($TestFilter))) {
  throw '-FocusedRibbonMatrix is an optional targeted lane, not a release, IME, shard or generic filter run.'
}
if ($JapaneseImeOnly -and ($StableReleaseGate -or $Part -ne 'all' -or $Locale -ne 'ja' -or $Scale -ne '1.0' -or
    -not [string]::IsNullOrWhiteSpace($TestFilter))) {
  throw '-JapaneseImeOnly runs all three Japanese IME journeys together at Japanese 100%.'
}
if ($Part -ne 'all') {
  if ($Suite -ne 'full') { throw "-Part $Part applies only to -Suite full." }
  if (-not [string]::IsNullOrWhiteSpace($TestFilter)) { throw '-Part cannot be combined with -TestFilter.' }
}
if ($Shard -ne 0 -or $ShardCount -ne 0) {
  if ($Part -ne 'functional') { throw '-Shard and -ShardCount apply only to -Part functional.' }
  if ($ShardCount -lt 2 -or $Shard -lt 1 -or $Shard -gt $ShardCount) {
    throw '-ShardCount must be at least 2 and -Shard must be between 1 and -ShardCount.'
  }
}
$gateLogs = 'modules/microproject_ui/build/reports/guiTest-artifacts'
$gateFailures = [System.Collections.Generic.List[string]]::new()
$hostedWarningWatcher = $null
$isGitHubActions = $env:GITHUB_ACTIONS -eq 'true'
. (Join-Path $PSScriptRoot 'hosted-watcher-startup.ps1')
. (Join-Path $PSScriptRoot 'hosted-runner-console.ps1')
New-Item -ItemType Directory -Force -Path $gateLogs | Out-Null

$primaryDisplay = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
Write-Host "GUI runner primary display bounds: $($primaryDisplay.Width)x$($primaryDisplay.Height)"
if (-not [string]::IsNullOrWhiteSpace($env:GITHUB_STEP_SUMMARY)) {
  Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value "`n- Observed primary display bounds: `$($primaryDisplay.Width)x$($primaryDisplay.Height)`` (unchanged).`n`n| Gate leg | Tests | Failures | Errors | Skips |`n|---|---:|---:|---:|---:|"
}

function Write-JapaneseImeSetupLog([string]$imeLog) {
  # The setup runs in a hidden Windows PowerShell process, so its progress reaches only its log file.
  # Copy that log into the job log so a stalled or failed step can be read without the artifacts.
  try {
    Write-Host '::group::Japanese IME setup log'
    if (Test-Path -LiteralPath $imeLog -PathType Leaf) {
      Get-Content -LiteralPath $imeLog -Tail 200 | ForEach-Object { Write-Host $_ }
    } else {
      Write-Host "No IME setup log was written at $imeLog."
    }
    Write-Host '::endgroup::'
  } catch {
    Write-Warning "Could not show the IME setup log: $_"
  }
}

function Initialize-JapaneseIme {
  if (-not $script:isGitHubActions) { return }
  if ($script:imeInitialized) { return }
  $script:imeInitialized = $true

  $imeScript = Join-Path $PSScriptRoot 'setup-japanese-ime.ps1'
  if (-not (Test-Path -LiteralPath $imeScript -PathType Leaf)) {
    Write-Warning "Japanese IME setup script not found at $imeScript; skipping IME initialization"
    return
  }

  $imeLog = Join-Path $script:gateLogs 'japanese-ime-setup.log'
  $windowsPowerShell = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
  if (-not (Test-Path -LiteralPath $windowsPowerShell -PathType Leaf)) {
    throw "Windows PowerShell 5.1 was not found at $windowsPowerShell."
  }
  $argumentLine = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}" -LogFile "{1}"' -f $imeScript, $imeLog
  Write-Host "Initializing Japanese IME for hosted runner..."
  $imeProcess = Start-Process -FilePath $windowsPowerShell -ArgumentList $argumentLine -WorkingDirectory $PWD.Path -PassThru -WindowStyle Hidden
  # Installing the Japanese typing capability downloads it from Windows Update. On hosted runners
  # that took 526 s and 695 s and sometimes ran past 15 minutes (#2534), so allow 30 minutes.
  if (-not $imeProcess.WaitForExit(1800000)) {
    Stop-Process -Id $imeProcess.Id -Force -ErrorAction SilentlyContinue
    Write-JapaneseImeSetupLog $imeLog
    throw 'Japanese IME setup exceeded its 30-minute timeout.'
  }
  $imeExitCode = $imeProcess.ExitCode

  if ($imeProcess.ExitCode -ne 0) {
    Write-JapaneseImeSetupLog $imeLog
    throw "Japanese IME setup failed with exit code $imeExitCode. See $imeLog."
  }

  # Read the status JSON
  $statusJsonPath = Join-Path $script:gateLogs 'ime-setup-status.json'
  $imeStatus = $null
  if (Test-Path -LiteralPath $statusJsonPath) {
    try {
      $imeStatus = Get-Content -LiteralPath $statusJsonPath -Raw | ConvertFrom-Json
    } catch {
      Write-Warning "Failed to parse IME setup status JSON: $_"
    }
  }
  if ($null -eq $imeStatus -or -not $imeStatus.Success) {
    $errorMessage = if ($imeStatus) { $imeStatus.ErrorMessage } else { 'Status file is missing or invalid.' }
    Write-JapaneseImeSetupLog $imeLog
    throw "Japanese IME setup did not verify the input profile. $errorMessage See $imeLog."
  }

  # Log the IME initialization status
  Write-Host "Japanese IME initialization: Success=$($imeStatus.Success), InputProfile=$($imeStatus.InputProfile), DefaultInputProfile=$($imeStatus.DefaultInputProfile), DurationMs=$($imeStatus.DurationMs)"
  # Keep the setup log in the job log on success too, so how long the capability install took can be compared across runs.
  Write-JapaneseImeSetupLog $imeLog
  if (-not [string]::IsNullOrWhiteSpace($env:GITHUB_STEP_SUMMARY)) {
    $imeSummary = "- Japanese IME initialized: InputProfile=$($imeStatus.InputProfile), DefaultInputProfile=$($imeStatus.DefaultInputProfile), DurationMs=$($imeStatus.DurationMs)"
    Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value $imeSummary
  }

  # Store status for later reference
  $script:imeStatus = $imeStatus
}

function Start-HostedWarningWatcher {
  if ($null -ne $script:hostedWarningWatcher -and -not $script:hostedWarningWatcher.HasExited) { return }
  $watcherScript = Join-Path $PSScriptRoot 'dismiss-hosted-windows-performance-dialogs.ps1'
  $watcherLog = Join-Path $script:gateLogs 'hosted-windows-dialog-watcher.log'
  $argumentLine = '-NoProfile -NonInteractive -File "{0}" -LogFile "{1}"' -f $watcherScript, $watcherLog
  $startup = Start-HostedWatcherProcess `
    -FilePath (Join-Path $PSHOME 'pwsh.exe') `
    -ArgumentList $argumentLine `
    -WorkingDirectory $PWD.Path `
    -LogFile $watcherLog `
    -ReadyPattern 'hosted Win\+A keyboard guard installed' `
    -StartupTimeoutSeconds 30
  $script:hostedWarningWatcher = $startup.Process
  $script:hostedWarningWatcherLog = $startup.LogFile
  Write-Host "Started hosted dialog and Win+A guard watcher (PID $($startup.Process.Id), startup=$($startup.ElapsedMilliseconds)ms); log=$watcherLog"
}

function Stop-HostedWarningWatcher {
  if ($null -eq $script:hostedWarningWatcher) { return }
  if (-not $script:hostedWarningWatcher.HasExited) {
    Stop-Process -Id $script:hostedWarningWatcher.Id -Force -ErrorAction SilentlyContinue
    [void]$script:hostedWarningWatcher.WaitForExit(5000)
  }
  $script:hostedWarningWatcher = $null
}

function Start-HostedPolicies {
  if ($script:isGitHubActions) { Start-HostedWarningWatcher }
}

function Initialize-HostedGuiHotkeyProbe {
  if ('HostedGuiHotkeyProbe' -as [type]) { return }
  Add-Type @'
using System;
using System.Runtime.InteropServices;

public static class HostedGuiHotkeyProbe {
  private const byte VkLWin = 0x5B;
  private const byte VkA = 0x41;
  private const byte VkEscape = 0x1B;
  private const uint KeyUp = 0x0002;

  [DllImport("user32.dll", CharSet = CharSet.Auto)]
  private static extern IntPtr FindWindow(string className, string windowName);

  [DllImport("user32.dll")]
  private static extern bool IsWindowVisible(IntPtr handle);

  [DllImport("user32.dll")]
  private static extern IntPtr GetForegroundWindow();

  [DllImport("user32.dll")]
  private static extern void keybd_event(byte virtualKey, byte scanCode, uint flags, UIntPtr extraInfo);

  public static bool IsQuickSettingsVisible() {
    IntPtr handle = FindWindow("ControlCenterWindow", null);
    return handle != IntPtr.Zero && IsWindowVisible(handle);
  }

  public static bool IsStartSearchVisible() {
    IntPtr handle = FindWindow("Windows.UI.Core.CoreWindow", "Search");
    return handle != IntPtr.Zero && IsWindowVisible(handle) && GetForegroundWindow() == handle;
  }

  public static bool IsTaskbarVisible() {
    IntPtr handle = FindWindow("Shell_TrayWnd", null);
    return handle != IntPtr.Zero && IsWindowVisible(handle);
  }

  public static void PressWindowsA() {
    keybd_event(VkLWin, 0, 0, UIntPtr.Zero);
    try {
      keybd_event(VkA, 0, 0, UIntPtr.Zero);
      keybd_event(VkA, 0, KeyUp, UIntPtr.Zero);
    } finally {
      keybd_event(VkLWin, 0, KeyUp, UIntPtr.Zero);
    }
  }

  public static void PressEscape() {
    keybd_event(VkEscape, 0, 0, UIntPtr.Zero);
    keybd_event(VkEscape, 0, KeyUp, UIntPtr.Zero);
  }
}
'@
}

function Test-HostedQuickSettingsDisabled {
  if (-not $script:isGitHubActions) { return }
  Initialize-HostedGuiHotkeyProbe
  if ([HostedGuiHotkeyProbe]::IsQuickSettingsVisible() -or [HostedGuiHotkeyProbe]::IsStartSearchVisible()) {
    Save-GuiFailureScreenshot 'hosted-shell-panel-preflight-started-contended'
    throw 'Hosted GUI desktop was already showing Quick Settings or Start/Search before the Windows-key guard preflight.'
  }

  [HostedGuiHotkeyProbe]::PressWindowsA()
  Start-Sleep -Milliseconds 400
  if ([HostedGuiHotkeyProbe]::IsQuickSettingsVisible() -or [HostedGuiHotkeyProbe]::IsStartSearchVisible()) {
    Save-GuiFailureScreenshot 'hosted-windows-key-guard-preflight'
    [HostedGuiHotkeyProbe]::PressEscape()
    $deadline = [DateTime]::UtcNow.AddSeconds(3)
    while (([HostedGuiHotkeyProbe]::IsQuickSettingsVisible() -or [HostedGuiHotkeyProbe]::IsStartSearchVisible()) -and [DateTime]::UtcNow -lt $deadline) {
      Start-Sleep -Milliseconds 100
    }
    throw 'Hosted Windows-key guard did not keep Quick Settings and Start/Search closed during the preflight. The GUI suite was not started.'
  }

  # The guard writes hook events from its own log thread, so give the line a short bounded wait.
  $guardLogDeadline = [DateTime]::UtcNow.AddSeconds(3)
  while ($true) {
    $guardLog = Get-Content -LiteralPath $script:hostedWarningWatcherLog -Raw
    if ($guardLog -match 'blocked Win\+A') { break }
    if ([DateTime]::UtcNow -ge $guardLogDeadline) {
      # The guard can write the line after the read above, so read the log once more before failing.
      $guardLog = Get-Content -LiteralPath $script:hostedWarningWatcherLog -Raw
      break
    }
    Start-Sleep -Milliseconds 100
  }
  if ($guardLog -notmatch 'blocked Win\+A') { throw 'Hosted Win+A guard did not record blocking the preflight shortcut.' }
  Write-Host 'Hosted Windows-key guard preflight passed: Win+A was blocked and Quick Settings and Start/Search stayed closed.'
  if (-not [string]::IsNullOrWhiteSpace($env:GITHUB_STEP_SUMMARY)) {
    Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value '- Hosted Windows-key guard preflight passed: Win+A was blocked and Quick Settings and Start/Search stayed closed.'
  }
}

function Complete-GuiAcceptanceCleanup {
  Stop-HostedWarningWatcher
}

# Process ID of the gate process the script started; the failure screenshot on a developer machine is limited to its windows (#2862).
$script:guiGateRootProcessId = 0

function Initialize-GuiWindowProbe {
  if ('MicroProject.GuiWindowProbe' -as [type]) { return }
  Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
namespace MicroProject {
  public static class GuiWindowProbe {
    [StructLayout(LayoutKind.Sequential)]
    public struct Rect { public int Left, Top, Right, Bottom; }
    private delegate bool EnumWindowsProc(IntPtr window, IntPtr parameter);
    [DllImport("user32.dll")] private static extern bool EnumWindows(EnumWindowsProc callback, IntPtr parameter);
    [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr window, out uint processId);
    [DllImport("user32.dll")] private static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll")] private static extern bool IsIconic(IntPtr window);
    [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr window, out Rect rect);
    [DllImport("user32.dll")] private static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int GetWindowText(IntPtr window, StringBuilder text, int capacity);

    // Returns "left,top,right,bottom" for each visible, non-minimized top-level window owned by one of the processes.
    public static string[] VisibleWindowRects(int[] processIds) {
      HashSet<uint> owners = new HashSet<uint>();
      foreach (int id in processIds) owners.Add((uint)id);
      List<string> result = new List<string>();
      EnumWindows(delegate(IntPtr window, IntPtr parameter) {
        uint owner;
        GetWindowThreadProcessId(window, out owner);
        Rect rect;
        if (owners.Contains(owner) && IsWindowVisible(window) && !IsIconic(window) && GetWindowRect(window, out rect)) {
          result.Add(rect.Left + "," + rect.Top + "," + rect.Right + "," + rect.Bottom);
        }
        return true;
      }, IntPtr.Zero);
      return result.ToArray();
    }

    // Returns "processId|title" of the foreground window, or null when there is none.
    public static string ForegroundWindow() {
      IntPtr window = GetForegroundWindow();
      if (window == IntPtr.Zero) return null;
      uint owner;
      GetWindowThreadProcessId(window, out owner);
      StringBuilder title = new StringBuilder(512);
      GetWindowText(window, title, title.Capacity);
      return owner + "|" + title;
    }
  }
}
'@
}

# The process tree below the gate process, limited to Java processes (java.exe / javaw.exe).
function Get-GuiGateJavaProcessIds([int]$rootProcessId) {
  if ($rootProcessId -le 0) { return @() }
  $all = @(Get-CimInstance -ClassName Win32_Process -ErrorAction Stop)
  $tree = [System.Collections.Generic.HashSet[int]]::new()
  [void]$tree.Add($rootProcessId)
  $grew = $true
  while ($grew) {
    $grew = $false
    foreach ($candidate in $all) {
      if ($tree.Contains([int]$candidate.ParentProcessId) -and $tree.Add([int]$candidate.ProcessId)) { $grew = $true }
    }
  }
  return @($all | Where-Object { $tree.Contains([int]$_.ProcessId) -and $_.Name -match '^javaw?\.exe$' } |
    ForEach-Object { [int]$_.ProcessId })
}

function Write-GuiForegroundWindowInfo {
  try {
    Initialize-GuiWindowProbe
    $info = [MicroProject.GuiWindowProbe]::ForegroundWindow()
    if (-not $info) { Write-Host 'Foreground window at failure: none'; return }
    $separator = $info.IndexOf('|')
    $foregroundPid = [int]$info.Substring(0, $separator)
    $processName = (Get-Process -Id $foregroundPid -ErrorAction SilentlyContinue).ProcessName
    # The title of another application can hold personal text, so it is logged on the hosted runner only.
    $titleText = if ($script:isGitHubActions) { " title=$($info.Substring($separator + 1))" } else { '' }
    Write-Host "Foreground window at failure: process=$processName (PID $foregroundPid)$titleText"
  } catch {
    Write-Warning "Could not read the foreground window: $_"
  }
}

function Save-GuiFailureScreenshot([string]$label) {
  try {
    Add-Type -AssemblyName System.Windows.Forms
    Add-Type -AssemblyName System.Drawing
    Write-GuiForegroundWindowInfo
    $safe = ($label -replace '[^A-Za-z0-9_.-]', '_')
    $virtual = [System.Windows.Forms.SystemInformation]::VirtualScreen
    if ($virtual.Width -le 0 -or $virtual.Height -le 0) { return }
    if ($script:isGitHubActions) {
      # Hosted runner: the whole screen shows what took the foreground.
      $regions = @(@{ Bounds = $virtual; File = "$safe.failure.png" })
    } else {
      # Developer machine: only the visible windows of the Java processes this script started, so unrelated apps
      # and the desktop are never captured.
      Initialize-GuiWindowProbe
      $javaIds = @(Get-GuiGateJavaProcessIds $script:guiGateRootProcessId)
      $regions = @()
      if ($javaIds.Count -gt 0) {
        $index = 0
        foreach ($text in [MicroProject.GuiWindowProbe]::VisibleWindowRects([int[]]$javaIds)) {
          $edges = $text.Split(',') | ForEach-Object { [int]$_ }
          $rect = [System.Drawing.Rectangle]::Intersect(
            [System.Drawing.Rectangle]::FromLTRB($edges[0], $edges[1], $edges[2], $edges[3]), $virtual)
          if ($rect.Width -le 0 -or $rect.Height -le 0) { continue }
          $index++
          $regions += @{ Bounds = $rect; File = "$safe.failure.window$index.png" }
        }
      }
      if ($regions.Count -eq 0) {
        Write-Host "No screenshot for ${label}: no visible window of the GUI test Java process (GITHUB_ACTIONS is not true)."
        return
      }
    }
    foreach ($region in $regions) {
      $bounds = $region.Bounds
      $bitmap = [Drawing.Bitmap]::new($bounds.Width, $bounds.Height)
      $graphics = [Drawing.Graphics]::FromImage($bitmap)
      try {
        $graphics.CopyFromScreen($bounds.Left, $bounds.Top, 0, 0, $bitmap.Size)
        $bitmap.Save((Join-Path $gateLogs $region.File), [Drawing.Imaging.ImageFormat]::Png)
      } finally {
        $graphics.Dispose()
        $bitmap.Dispose()
      }
    }
  } catch {
    Write-Warning "Could not capture GUI failure screenshot: $_"
  }
}

# Writes what a failed GUI gate needs for diagnosis into the job log itself: the test's own
# diagnostic lines and stderr live only in the JUnit XML, which is otherwise readable only by
# downloading the evidence artifact. Never throws, so it cannot hide the gate's own error.
function Write-GuiFailureDetails([string]$label, [System.IO.FileInfo[]]$resultFiles) {
  try {
    foreach ($resultFile in @($resultFiles)) {
      [xml]$detailXml = Get-Content -LiteralPath $resultFile.FullName -Raw
      foreach ($suiteNode in @($detailXml.SelectNodes('//testsuite'))) {
        $failedCases = @($suiteNode.SelectNodes('testcase[failure or error]'))
        if ($failedCases.Count -eq 0) { continue }
        Write-Host "::group::GUI failure details: $label $($suiteNode.name)"
        foreach ($case in $failedCases) { Write-Host "failed: $($case.name)" }
        $outNode = $suiteNode.SelectSingleNode('system-out')
        $outText = if ($outNode) { [string]$outNode.InnerText } else { '' }
        $markers = @($outText -split "`r?`n" | Where-Object { $_ -match '^\[[A-Z][A-Z0-9_]+\]' } |
          Select-Object -Last 60 | ForEach-Object {
            if ($_.Length -gt 2000) { $_.Substring(0, 2000) + ' … (truncated)' } else { $_ } })
        foreach ($line in $markers) { Write-Host $line }
        $errNode = $suiteNode.SelectSingleNode('system-err')
        $errText = if ($errNode) { ([string]$errNode.InnerText).Trim() } else { '' }
        if ($errText.Length -gt 4000) { $errText = $errText.Substring(0, 4000) + ' … (truncated)' }
        if ($errText.Length -gt 0) { Write-Host "system-err:`n$errText" }
        Write-Host '::endgroup::'
      }
    }
  } catch {
    Write-Warning "Could not write GUI failure details: $_"
  }
}

# Writes how often a title-bar click had to wait for FlatLaf to update the native hit area (#2507),
# from passing and failing runs alike, so the job log shows whether that wait is doing its work.
# Never throws, so it cannot hide the gate's own result.
# Prints each test class's time from the JUnit XML into the job log, slowest first, so
# the cost of the GUI suite can be read without the artifacts (#2561). The XML time
# excludes the start of the JVM that each class gets.
function Write-GuiClassDurations([string]$label, [object[]]$classDurations) {
  try {
    $sorted = @($classDurations | Sort-Object -Property @{ Expression = 'Seconds'; Descending = $true }, Name)
    $total = ($sorted | Measure-Object -Property Seconds -Sum).Sum
    if ($null -eq $total) { $total = 0 }
    Write-Host "::group::GUI class durations: $label ($($sorted.Count) classes, $([math]::Round($total)) s in test classes)"
    foreach ($entry in $sorted) {
      Write-Host ('{0,8:N1} s {1,4} tests  {2}' -f $entry.Seconds, $entry.Tests, $entry.Name)
    }
    Write-Host '::endgroup::'
    $csv = Join-Path $script:gateLogs (($label -replace '[^A-Za-z0-9_.-]', '_') + '-class-durations.csv')
    $sorted | Select-Object Name, Tests, Seconds | Export-Csv -LiteralPath $csv -NoTypeInformation -Encoding utf8
  } catch {
    Write-Warning "Could not write GUI class durations: $_"
  }
}

function Write-NativeHitSpotSummary([string]$label, [System.IO.FileInfo[]]$resultFiles) {
  try {
    $spotLines = @()
    foreach ($resultFile in @($resultFiles)) {
      [xml]$spotXml = Get-Content -LiteralPath $resultFile.FullName -Raw
      foreach ($outNode in @($spotXml.SelectNodes('//testsuite/system-out'))) {
        $spotLines += @(([string]$outNode.InnerText) -split "`r?`n" | Where-Object { $_ -match '^\[GUI_NATIVE_HIT_SPOT\]' })
      }
    }
    if ($spotLines.Count -eq 0) { return }
    $staleAtFirst = @($spotLines | Where-Object { $_ -match 'initial=\{[^}]*matches=false' })
    Write-Host "Native title-bar clicks: $label clicks=$($spotLines.Count) staleAtFirst=$($staleAtFirst.Count)"
    foreach ($line in @($staleAtFirst | Select-Object -First 10)) { Write-Host $line }
  } catch {
    Write-Warning "Could not summarize native title-bar clicks: $_"
  }
}

function Assert-ExactGuiTestEvidence([string]$label, [System.IO.FileInfo[]]$resultFiles,
    [string[]]$requiredTests, [datetime]$notBeforeUtc = [datetime]::MinValue) {
  $remaining = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
  foreach ($selector in $requiredTests) {
    if ($selector -cnotmatch '\A(?:[A-Za-z_$][A-Za-z0-9_$]*\.){2,}[A-Za-z_$][A-Za-z0-9_$]*\z' -or
        -not $remaining.Add($selector)) {
      throw "GUI gate received an invalid or repeated named test '$selector' in $label."
    }
  }
  if ($remaining.Count -eq 0) {
    throw "GUI gate expected at least one named test in $label."
  }
  $seenClasses = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
  $freshnessFloor = $notBeforeUtc.ToUniversalTime()
  foreach ($resultFile in $resultFiles) {
    $resultFile.Refresh()
    if ($resultFile.LastWriteTimeUtc -lt $freshnessFloor) {
      throw "GUI gate found a stale JUnit report in ${label}: $($resultFile.Name)."
    }
    [xml]$report = Get-Content -LiteralPath $resultFile.FullName -Raw
    $suite = $report.DocumentElement
    $cases = @($report.SelectNodes("//*[local-name()='testcase']"))
    if ($suite.PSBase.Name -cne 'testsuite' -or $suite.PSBase.NamespaceURI -cne '' -or
        @($report.SelectNodes("//*[local-name()='testsuite']")).Count -ne 1 -or
        $cases.Count -lt 1 -or $suite.GetAttribute('tests') -cne ([string]$cases.Count) -or
        $suite.GetAttribute('failures') -cne '0' -or $suite.GetAttribute('errors') -cne '0' -or
        $suite.GetAttribute('skipped') -cne '0' -or
        $null -ne $report.SelectSingleNode("//*[local-name()='skipped' or local-name()='failure' or local-name()='error']")) {
      throw "GUI gate did not report passing tests without failures, errors or skips in ${label}: $($resultFile.Name)."
    }
    if ($notBeforeUtc -ne [datetime]::MinValue) {
      # An old result copied to a new file has a fresh modification time but
      # still carries the previous Gradle JVM start timestamp in its XML.
      $stamp = [datetimeoffset]::MinValue
      $stampText = $suite.GetAttribute('timestamp')
      if ($stampText -cnotmatch 'Z\z' -or
          -not [datetimeoffset]::TryParse($stampText, [Globalization.CultureInfo]::InvariantCulture,
            [Globalization.DateTimeStyles]::AssumeUniversal, [ref]$stamp) -or
          $stamp.UtcDateTime -lt $freshnessFloor) {
        throw "GUI gate found a missing or stale JUnit suite timestamp in ${label}: $($resultFile.Name)."
      }
    }
    # Gradle writes one suite per class. Each named class and its test methods
    # must be accounted for exactly once, regardless of filesystem result order.
    $testClass = $suite.GetAttribute('name')
    if (-not $seenClasses.Add($testClass)) {
      throw "GUI gate found more than one report for class $testClass in $label."
    }
    foreach ($testCase in $cases) {
      $caseName = $testCase.GetAttribute('name')
      # Gradle/JUnit can include the source parameter signature in the testcase name.
      $methodMatch = [regex]::Match($caseName, '\A([A-Za-z_$][A-Za-z0-9_$]*)(?:\([^()]*\))?\z')
      if ($testCase.PSBase.Name -cne 'testcase' -or $testCase.PSBase.NamespaceURI -cne '' -or
          $testCase.PSBase.ParentNode -ne $suite -or $testCase.GetAttribute('classname') -cne $testClass -or
          -not $methodMatch.Success) {
        throw "GUI gate found malformed JUnit testcase evidence in ${label}: $testClass.$caseName."
      }
      $observed = "$testClass.$($methodMatch.Groups[1].Value)"
      if (-not $remaining.Remove($observed)) {
        throw "GUI gate found an unexpected or repeated testcase in ${label}: $observed."
      }
    }
  }
  if ($remaining.Count -ne 0) {
    throw "GUI gate is missing the following passing test(s) in ${label}: $(@($remaining) -join ', ')."
  }
}

# Says how far a stopped run got: the tests that started and never ended, and the finished count.
function Get-GuiTestProgress([string]$logText) {
  $running = [System.Collections.Generic.List[string]]::new()
  $finished = 0
  foreach ($match in [regex]::Matches($logText, '(?m)^(?<test>\S.* > .+) (?<state>STARTED|PASSED|FAILED|SKIPPED)\r?$')) {
    $test = $match.Groups['test'].Value
    if ($match.Groups['state'].Value -ceq 'STARTED') { $running.Add($test); continue }
    [void]$running.Remove($test)
    $finished++
  }
  $names = if ($running.Count -eq 0) { 'none' } else { $running -join '; ' }
  return "finished tests=$finished; running test=$names"
}

# Transport exact named selectors without expanding a long list through cmd.exe.
function New-GuiTestSelectorFile([string]$artifactDirectory, [string[]]$requiredTests) {
  if (-not $requiredTests -or @($requiredTests | Where-Object { $_ -cnotmatch '^com\.microproject(?:\.[a-z0-9_]+)+\.[A-Z][A-Za-z0-9_$]*\.[a-z_$][A-Za-z0-9_$]*$' }).Count -ne 0) {
    throw 'GUI selector file requires fully qualified named test methods.'
  }
  if (@($requiredTests | Sort-Object -Unique -CaseSensitive).Count -ne $requiredTests.Count) {
    throw 'GUI selector file contains duplicate named test methods.'
  }
  $selectorFile = Join-Path $artifactDirectory 'gui-test-selectors.txt'
  [System.IO.File]::WriteAllLines($selectorFile, $requiredTests, [System.Text.UTF8Encoding]::new($false))
  return $selectorFile
}

# Only called after the fresh, exact named JUnit receipts have passed.
function Assert-GermanLocaleEvidence([System.IO.FileInfo[]]$resultFiles) {
  if (@($resultFiles).Count -eq 0) { throw 'GUI gate lacks exact German startup locale evidence: no reports.' }
  $marker = '[GUI_REQUIRED_GERMAN_LOCALE] language=de country=DE default=de-DE display=de-DE format=de-DE'
  foreach ($resultFile in $resultFiles) {
    [xml]$report = Get-Content -LiteralPath $resultFile.FullName -Raw
    $lines = @($report.SelectNodes("//*[local-name()='system-out']") |
      ForEach-Object { ([string]$_.InnerText) -split "`r?`n" })
    $observed = @($lines | Where-Object { $_.StartsWith('[GUI_REQUIRED_GERMAN_LOCALE]', [StringComparison]::Ordinal) })
    if ($observed.Count -ne 1 -or $observed[0] -cne $marker) {
      throw "GUI gate lacks exact German startup locale evidence in $($resultFile.Name)."
    }
  }
}

function Invoke-GermanGuiGate {
  $required = @(
    'com.microproject.ui.frame.GermanCoreLocalizationGuiAcceptanceTest.germanCoreViewsAndDialogsDisplayTranslatedLabels',
    'com.microproject.ui.frame.GermanInvalidInputGuiAcceptanceTest.germanDateAndDurationValidationDialogsShowAcceptedExamples',
    'com.microproject.ui.frame.UsabilityLocaleRebuildGuiAcceptanceTest.savedColdLanguageAndTwoRealRebuildsTranslateFreshPreferencesAndLevelingLabels'
  )
  $argsForGerman = @(
    ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
    '-PguiTestLocale=de', '-PguiTestUiScale=1.0', '-PguiTestSuite=full', '-PguiTestGermanLane=true'
  )
  Write-Host 'German release coverage: de-DE 100%, core views, task input, and saved-language rebuild.'
  Invoke-GuiGate 'german-de-100' $argsForGerman 1200 -requiredTests $required -FileSelectors -RequireGermanLocale
}

function Invoke-GuiGate([string]$label, [string[]]$arguments, [int]$timeoutSeconds, [string[]]$requiredTests, [switch]$FileSelectors, [switch]$RequireGermanLocale) {
  if ($RequireGermanLocale -and -not $requiredTests) { throw 'The German lane requires exact named test evidence.' }
  if ($script:isGitHubActions) {
    Start-HostedWarningWatcher
    Minimize-HostedRunnerConsole
  }
  $safe = ($label -replace '[^A-Za-z0-9_.-]', '_')
  $attempt = [Guid]::NewGuid().ToString('N')
  $guiArtifacts = Join-Path $PWD "modules/microproject_ui/build/reports/guiTest-artifacts/$safe-$attempt"
  New-Item -ItemType Directory -Force -Path $guiArtifacts | Out-Null
  $contentionMarker = Join-Path $guiArtifacts 'environment-contended.marker'
  $gradleExitCodeFile = Join-Path $guiArtifacts 'gradle-exit-code.txt'
  $gradleInvocationFile = Join-Path $guiArtifacts 'gradle-invocation.json'
  $stdout = Join-Path $gateLogs "$safe.stdout.log"
  $stderr = Join-Path $gateLogs "$safe.stderr.log"
  $testResults = Join-Path $PWD 'modules/microproject_ui/build/test-results/guiTest'
  New-Item -ItemType Directory -Force -Path $testResults | Out-Null
  Get-ChildItem -LiteralPath $testResults -Filter '*.xml' -File -ErrorAction SilentlyContinue |
    Remove-Item -Force
  # A fresh invocation and artifact directory are already required by Gradle.
  # The named evidence check additionally rejects pre-invocation XML receipts.
  $invocationStartedUtc = [datetime]::UtcNow
  $gradleArguments = @($arguments + "-PguiTestArtifactsDir=$guiArtifacts" + "-PguiTestContentionMarker=$contentionMarker")
  if ($FileSelectors) {
    if (@($arguments | Where-Object { $_ -ceq '--tests' -or $_ -clike '--tests=*' }).Count -ne 0) { throw 'File selectors must not be combined with command-line selectors.' }
    $selectorFile = New-GuiTestSelectorFile $guiArtifacts $requiredTests
    $gradleArguments += "-PguiTestSelectorsFile=$selectorFile"
  }
  $gradleInvocation = @{
    WorkingDirectory = $PWD.Path
    GradleWrapper = Join-Path $PWD 'gradlew.bat'
    Arguments = $gradleArguments
    ExitCodeFile = $gradleExitCodeFile
  } | ConvertTo-Json -Depth 4
  [System.IO.File]::WriteAllText($gradleInvocationFile, $gradleInvocation,
    [System.Text.UTF8Encoding]::new($false))
  $childScript = Join-Path $PSScriptRoot 'run-gui-gate-child.ps1'
  $childArguments = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}" -ConfigurationFile "{1}"' -f `
    $childScript, $gradleInvocationFile
  $windowsPowerShell = (Get-Command powershell.exe -ErrorAction Stop).Source
  $process = Start-Process -FilePath $windowsPowerShell `
    -ArgumentList $childArguments `
    -PassThru -RedirectStandardOutput $stdout `
    -RedirectStandardError $stderr -WindowStyle Hidden
  $script:guiGateRootProcessId = $process.Id
  $timer = [System.Diagnostics.Stopwatch]::StartNew()
  if (-not $process.WaitForExit($timeoutSeconds * 1000)) {
    $timer.Stop()
    Save-GuiFailureScreenshot $label
    taskkill.exe /PID $process.Id /T /F | Out-Null
    $progress = Get-GuiTestProgress ([string](Get-Content -LiteralPath $stdout -Raw))
    Write-Host "GUI gate progress at the time limit: $label $progress"
    if (Test-Path -LiteralPath $contentionMarker) {
      $markerText = Get-Content -LiteralPath $contentionMarker -Raw
      throw "GUI_ENVIRONMENT_CONTENDED: desktop interference was recorded and the GUI gate also timed out: $label marker=$markerText"
    }
    throw "GUI gate watchdog timed out: $label after $($timer.Elapsed.ToString('hh\:mm\:ss')) (limit $([TimeSpan]::FromSeconds($timeoutSeconds).ToString('hh\:mm\:ss'))); this is a gate timeout, not an assertion result; $progress."
  }
  $timer.Stop()
  Write-Host "GUI gate elapsed: $label $($timer.Elapsed.ToString('hh\:mm\:ss')) (limit $([TimeSpan]::FromSeconds($timeoutSeconds).ToString('hh\:mm\:ss')))"
  $stdoutText = Get-Content -LiteralPath $stdout -Raw
  $stderrText = Get-Content -LiteralPath $stderr -Raw
  $stdoutText
  $stderrText
  $evidenceDirectory = Join-Path $gateLogs "$safe-junit"
  New-Item -ItemType Directory -Force -Path $evidenceDirectory | Out-Null
  $resultFiles = @(Get-ChildItem -LiteralPath $testResults -Filter '*.xml' -File -ErrorAction SilentlyContinue)
  $testCount = 0
  $failureCount = 0
  $errorCount = 0
  $skipCount = 0
  $classDurations = [System.Collections.Generic.List[object]]::new()
  foreach ($resultFile in $resultFiles) {
    Copy-Item -LiteralPath $resultFile.FullName -Destination $evidenceDirectory -Force
    [xml]$countsXml = Get-Content -LiteralPath $resultFile.FullName -Raw
    foreach ($suiteNode in @($countsXml.SelectNodes('//testsuite'))) {
      $testCount += [int]$suiteNode.tests
      $failureCount += [int]$suiteNode.failures
      $errorCount += [int]$suiteNode.errors
      $skipCount += [int]$suiteNode.skipped
      $suiteSeconds = 0.0
      [void][double]::TryParse([string]$suiteNode.time, [Globalization.NumberStyles]::Float,
        [Globalization.CultureInfo]::InvariantCulture, [ref]$suiteSeconds)
      $classDurations.Add([pscustomobject]@{ Name = [string]$suiteNode.name; Tests = [int]$suiteNode.tests; Seconds = $suiteSeconds })
    }
  }
  Write-Host "GUI gate results: $label tests=$testCount failures=$failureCount errors=$errorCount skipped=$skipCount"
  Write-GuiClassDurations $label $classDurations.ToArray()
  Write-NativeHitSpotSummary $label $resultFiles
  if (-not [string]::IsNullOrWhiteSpace($env:GITHUB_STEP_SUMMARY)) {
    Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value "| `$label` | $testCount | $failureCount | $errorCount | $skipCount |"
  }
  # Alert.error/Alert.warn intentionally logs expected validation cases. Detect
  # uncaught failures in process logs and deferred EDT exceptions in test XML.
  $unexpectedError = '(?im)Exception in thread|(?:^|\s)(?:java\.)?lang\.NullPointerException(?:$|\s)|(?:^|\s)(?:java\.)?lang\.ClassCastException(?:$|\s)|(?:^|\s)(?:java\.)?lang\.ArrayIndexOutOfBoundsException(?:$|\s)'
  if (($stdoutText + "`n" + $stderrText) -match $unexpectedError) {
    Save-GuiFailureScreenshot $label
    Write-GuiFailureDetails $label $resultFiles
    throw "GUI gate emitted an unexpected exception/error diagnostic: $label"
  }
  $contentionEvidence = @(Get-ChildItem -LiteralPath $guiArtifacts -Filter '*.foreground-overlap.txt' -File -ErrorAction SilentlyContinue |
    Where-Object { Select-String -LiteralPath $_.FullName -SimpleMatch 'GUI_ENVIRONMENT_CONTENDED_CANDIDATE' -Quiet })
  if ((Test-Path -LiteralPath $contentionMarker) -or $contentionEvidence.Count -gt 0) {
    Save-GuiFailureScreenshot $label
    $files = ($contentionEvidence | ForEach-Object FullName) -join ', '
    $markerText = if (Test-Path -LiteralPath $contentionMarker) { Get-Content -LiteralPath $contentionMarker -Raw } else { '' }
    throw "GUI_ENVIRONMENT_CONTENDED: desktop interference stopped $label. The original JUnit results remain failed and were not retried or suppressed. Marker=$markerText Evidence=$files"
  }
  $gradleExitCodeText = '(status file missing)'
  if (Test-Path -LiteralPath $gradleExitCodeFile) {
    $gradleExitCodeText = (Get-Content -LiteralPath $gradleExitCodeFile -Raw -ErrorAction Stop).Trim()
  }
  $gradleExitCode = 0
  if (-not [int]::TryParse($gradleExitCodeText, [ref]$gradleExitCode)) {
    Save-GuiFailureScreenshot $label
    throw "GUI gate did not produce a valid Gradle exit status: $label file=$gradleExitCodeFile value=$gradleExitCodeText"
  }
  if ($gradleExitCode -ne 0) {
    Save-GuiFailureScreenshot $label
    Write-GuiFailureDetails $label $resultFiles
    throw "GUI gate failed: $label exit=$gradleExitCode"
  }
  # The same structural and minimum-pass contract applies to unit and GUI receipts.
  # Named-target requirements and the GUI allowlist below remain stricter.
  $receiptChecker = Join-Path $PSScriptRoot '../../scripts/verify_gradle_unit_test_reports.py'
  & python $receiptChecker --gui-reports $testResults
  if ($LASTEXITCODE -ne 0) {
    Save-GuiFailureScreenshot $label
    Write-GuiFailureDetails $label $resultFiles
    throw "GUI gate did not produce passing Gradle test evidence: $label"
  }
  if ($requiredTests) {
    try {
      Assert-ExactGuiTestEvidence $label $resultFiles $requiredTests $invocationStartedUtc
      if ($RequireGermanLocale) { Assert-GermanLocaleEvidence $resultFiles }
    } catch {
      Save-GuiFailureScreenshot $label
      throw
    }
  }
  if ($JapaneseImeOnly) {
    $reconversion = Join-Path $guiArtifacts 'ime-reconversion.txt'
    $newInput = Join-Path $guiArtifacts 'ime-new-input.txt'
    if (-not (Test-Path -LiteralPath $reconversion -PathType Leaf) -or
        (Get-Content -LiteralPath $reconversion -Raw) -cnotmatch '\Areconverted: \S' -or
        -not (Test-Path -LiteralPath $newInput -PathType Leaf) -or
        [string]::IsNullOrWhiteSpace((Get-Content -LiteralPath $newInput -Raw))) {
      Save-GuiFailureScreenshot $label
      throw 'The stable Japanese IME gate requires physical input and successful reconversion evidence.'
    }
    $dialogInput = Join-Path $guiArtifacts 'ime-task-information.txt'
    if (-not (Test-Path -LiteralPath $dialogInput -PathType Leaf)) {
      Save-GuiFailureScreenshot $label
      throw 'The stable Japanese IME gate requires native Task Information input evidence.'
    }
    $dialogEvidence = Get-Content -LiteralPath $dialogInput -Raw
    $observationsFile = Join-Path $guiArtifacts 'ime-task-information-observations.txt'
    if (-not (Test-Path -LiteralPath $observationsFile -PathType Leaf)) {
      Save-GuiFailureScreenshot $label
      throw 'The native Task Information gate requires live before/after observations.'
    }
    $observations = Get-Content -LiteralPath $observationsFile -Raw
    $dialogLines = @($dialogEvidence -split '\r?\n' | Where-Object { $_ -cmatch '^PASS ' })
    if ($dialogLines.Count -ne 6) {
      Save-GuiFailureScreenshot $label
      throw 'The stable Japanese IME gate requires exactly six unique native Task Information route receipts.'
    }
    foreach ($route in @('tab', 'mouse', 'ok', 'cancel', 'escape', 'commit')) {
      $routeLines = @($dialogLines | Where-Object { $_ -cmatch "^PASS $route native-preedit=[1-9][0-9]* native-committed=[0-9]+ " })
      if ($routeLines.Count -ne 1 -or $routeLines[0] -cnotmatch ' first=settled:' -or $routeLines[0] -cnotmatch ' after-repeat=settled:') {
        Save-GuiFailureScreenshot $label
        throw "The native Task Information IME route '$route' did not produce a unique physical preedit and gesture receipt."
      }
      foreach ($phase in @('before', 'first', 'final')) {
        if ($observations -cnotmatch "(?m)^OBS $route $phase ") {
          Save-GuiFailureScreenshot $label
          throw "The native Task Information IME route '$route' lacks its live '$phase' observation."
        }
      }
      if ($route -eq 'tab' -and $routeLines[0] -cmatch ' first=settled:0,tab:0,' -and
          $routeLines[0] -cnotmatch ' native-tab-held=1 native-tab-owned-pending=1 ') {
        Save-GuiFailureScreenshot $label
        throw 'A Tab without Java delivery or native settlement needs the observed physical key in the same owned pending context.'
      }
      if ($route -in @('tab', 'mouse', 'escape') -and $routeLines[0] -cnotmatch ' traversed=1 ') {
        Save-GuiFailureScreenshot $label
        throw "The native Task Information IME route '$route' did not prove the focus destination."
      }
      if ($route -in @('ok', 'commit') -and $routeLines[0] -cnotmatch ' ok-actions=[1-9][0-9]* ') {
        Save-GuiFailureScreenshot $label
        throw "The native Task Information IME route '$route' did not deliver an OK action."
      }
      if ($route -eq 'cancel' -and $routeLines[0] -cnotmatch ' cancel-actions=[1-9][0-9]* ') {
        Save-GuiFailureScreenshot $label
        throw 'The native Task Information IME Cancel journey did not deliver an actual Cancel action.'
      }
      if ($route -eq 'escape' -and $routeLines[0] -cnotmatch ' native-committed=0 ') {
        Save-GuiFailureScreenshot $label
        throw 'Native Escape delivered unexpected committed characters.'
      }
    }
    if ($dialogEvidence -cnotmatch '(?m)^PASS commit native-preedit=[1-9][0-9]* native-committed=[1-9][0-9]* ') {
      Save-GuiFailureScreenshot $label
      throw 'The native Task Information IME confirmation did not produce committed-character evidence.'
    }
  }
  $deferredExceptions = @()
  foreach ($resultFile in $resultFiles) {
    [xml]$resultXml = Get-Content -LiteralPath $resultFile.FullName -Raw
    foreach ($systemError in @($resultXml.SelectNodes('//system-err'))) {
      if ([string]$systemError.InnerText -match $unexpectedError) {
        $detail = ([string]$systemError.InnerText).Trim()
        if ($detail.Length -gt 4000) { $detail = $detail.Substring(0, 4000) + ' … (truncated)' }
        $deferredExceptions += "$($resultFile.FullName): $detail"
      }
    }
  }
  if ($deferredExceptions.Count -gt 0) {
    Save-GuiFailureScreenshot $label
    $details = ($deferredExceptions | Select-Object -Unique) -join [Environment]::NewLine
    # The thrown message is shortened by PowerShell's error view; keep the whole text in the log.
    Write-Host "::group::Deferred GUI exception details: $label"
    Write-Host $details
    Write-Host '::endgroup::'
    throw "GUI gate found an unexpected deferred GUI exception in test XML: $label`n$details"
  }
  $allowedSkipReasons = @(
    'Direct command sweep requires a full-width desktop; high-DPI layout is covered by the dedicated visual matrix.',
    'This visual-matrix case is the high-DPI counterpart of the 100% command sweep.',
    'Reference widths are defined for the Windows 100% display scale.',
    'Direct ribbon color gallery requires full-width desktop; overflow coverage is provided by taskColorGalleriesApplySelectedTasksWithUndoRedoAndMpoReload'
  )
  $unexpectedSkips = @()
  foreach ($resultFile in $resultFiles) {
    [xml]$resultXml = Get-Content -LiteralPath $resultFile.FullName -Raw
    foreach ($testCase in @($resultXml.testsuite.testcase)) {
      if ($null -ne $testCase.skipped) {
        $reason = [string]$testCase.skipped.message
        $isAllowedSkip = $false
        foreach ($allowedReason in $allowedSkipReasons) {
          if ($reason.EndsWith($allowedReason, [StringComparison]::Ordinal)) {
            $isAllowedSkip = $true
            break
          }
        }
        if (-not $isAllowedSkip) {
          $unexpectedSkips += "$($testCase.classname).$($testCase.name): $reason"
        }
      }
    }
  }
  if ($unexpectedSkips.Count -gt 0) {
    Save-GuiFailureScreenshot $label
    throw "GUI gate found unexplained skipped test(s): $label ($($unexpectedSkips -join '; '))"
  }
}

# Stable-candidate releases use these visual acceptance selectors at 100%.
# Full ja/100% remains the complete functional suite.
$visualClasses = @(
  'com.microproject.ui.dialog.ProjectDialogGuiAcceptanceTest',
  'com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogGuiAcceptanceTest',
  'com.microproject.ui.dialog.ProjectInformationDialogGuiAcceptanceTest',
  'com.microproject.ui.dialog.BaselineDialogGuiAcceptanceTest',
  'com.microproject.ui.dialog.ResourceMappingDialogGuiAcceptanceTest',
  'com.microproject.ui.view.spreadsheet.TaskInformationGuiAcceptanceTest',
  'com.microproject.ui.frame.workspace.DefaultFrameManagerGuiAcceptanceTest',
  'com.microproject.ui.shell.WindowShellNativeDecorationGuiAcceptanceTest',
  'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest',
  'com.microproject.ui.frame.JapaneseSheetFontGuiAcceptanceTest',
  'com.microproject.ui.dialog.FlatLafLegacyDialogRefreshGuiAcceptanceTest',
  'com.microproject.ui.frame.RibbonExternalCommandGuiAcceptanceTest',
  'com.microproject.ui.dialog.PreferencesCustomizeGuiAcceptanceTest'
)
$taskInformationTestClass = 'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest'
# Keep scale-sensitive report/view surfaces, viewport and dialog-fit checks,
# and physical routes whose coordinates or available screen area are asserted.
# The remaining functional/mutation and route-variant cases still run in full ja/100%.
$taskInformationVisualMethods = @(
  'physicalReportPrintPreviewShowsEveryPageThroughTheSharedGraphPageableRoute',
  'physicalProjectDetailsReportShowsProjectWorkAndCostAndExportsTheSameValues',
  'physicalWhoDoesWhatReportShowsResourceGroupsTasksAndWorkTotalsWithoutMutatingProject',
  'robotOpensIssue590DialogsWithoutClippedText',
  'robotClickOnTaskPropertiesInformationOpensTaskInformation',
  'usageDetailViewRouteConstructsWithoutRuntimeFailure',
  'physicalSelectedTasksZoomFitsBothSeparatedGanttTasksWithoutChangingModelOrUndo',
  'robotBottomViewSelectionRemainsVisibleUntilExplicitNoSubWindow',
  'robotCalendarOptionsRibbonRouteOpensUsableDialog',
  'robotChangeWorkingTimeProjectRibbonRouteOpensAndCancels',
  'robotIssue592StatusDateAndUpdateProjectDialogsFitVisualMatrix',
  'robotCalendarCommandSwitchesTheTopViewToCalendar',
  'robotNetworkAndWbsRibbonRoutesRenderTheirDedicatedViews',
  'calendarDependencyMarkerOpensTheLinkDialogAndCanRemoveTheLink',
  'timesheetRouteConstructsItsDedicatedSpreadsheet',
  'statusDateRibbonRouteUsesSharedMutationFixture',
  'physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors',
  'physicalIncompleteTaskFilterPreservesDomainAndSelectsVisibleTaskByStableId',
  'physicalTaskSortSupportsAscendingStartAndDescendingFinishForViewAndOutline',
  'physicalTaskRowHeaderDragReordersStableTasksAndSurvivesUndoAndReload',
  'secondaryDocumentWindowUsesTheSameRibbonShell'
)
$visualTests = @($visualClasses + @($taskInformationVisualMethods | ForEach-Object { "$taskInformationTestClass.$_" }))

$guiTestSourceRoot = Join-Path $PWD 'modules/microproject_ui/src/guiTest/java'
foreach ($testSelector in $visualTests) {
  $testClass = $testSelector
  $methodName = $null
  $methodPrefix = "$taskInformationTestClass."
  if ($testSelector.StartsWith($methodPrefix, [StringComparison]::Ordinal)) {
    $testClass = $taskInformationTestClass
    $methodName = $testSelector.Substring($methodPrefix.Length)
  }
  $sourcePath = Join-Path $guiTestSourceRoot (($testClass.Replace('.', '\')) + '.java')
  if (-not (Test-Path -LiteralPath $sourcePath -PathType Leaf)) {
    throw "Visual GUI test selector does not map to a source file: $testSelector ($sourcePath)"
  }
  if ($null -ne $methodName) {
    $methodPattern = '(?m)^\s*@Test\s*(?:\r?\n\s*@[^\r\n]+\s*)*(?:\r?\n\s*)+void\s+' + [regex]::Escape($methodName) + '\s*\('
    $methodMatches = [regex]::Matches([System.IO.File]::ReadAllText($sourcePath), $methodPattern)
    if ($methodMatches.Count -ne 1) {
      throw "Visual GUI test method must map to exactly one @Test source method: $testSelector ($sourcePath)"
    }
  }
}

try {
  Start-HostedPolicies
  Test-HostedQuickSettingsDisabled
  $japaneseImeTests = @(
    'com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotTypesANewJapaneseTaskNameAndSurvivesMpoReload',
    'com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes',
    'com.microproject.ui.frame.CellInputGuiAcceptanceTest.nativeJapaneseImeTaskInformationCommitsOnlyConfirmedInput'
  )
  if ($FocusedRibbonMatrix) {
    $selectorScript = Join-Path $PSScriptRoot '../../scripts/focused_ribbon_gui_tests.py'
    $required = @(& python $selectorScript --scale $Scale @FocusedRibbonMatrix)
    if ($LASTEXITCODE -ne 0 -or $required.Count -eq 0) { throw 'No valid focused ribbon GUI test methods.' }
    $safeScale = $Scale.Replace('.', '-')
    Write-Host "Run focused ribbon GUI evidence: $($FocusedRibbonMatrix -join ', ') (locale=$Locale, scale=$Scale); not the ordinary GUI gate."
    $focusedArgs = @(':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
      "-PguiTestLocale=$Locale", "-PguiTestUiScale=$Scale", '-PguiTestSuite=full', '-PguiTestFocusedRibbonMatrix=true')
    foreach ($selector in $required) { $focusedArgs += @('--tests', $selector) }
    Invoke-GuiGate "focused-ribbon-$Locale-$safeScale" $focusedArgs 1200 -requiredTests $required
    return
  }
  $requiresJapaneseIme = $JapaneseImeOnly -or
    ($Suite -eq 'full' -and $Part -ne 'visual' -and -not $StableReleaseGate -and [string]::IsNullOrWhiteSpace($TestFilter)) -or
    (($japaneseImeTests + 'com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest' + 'com.microproject.ui.frame.CellInputGuiAcceptanceTest') -contains $TestFilter -and $Locale -eq 'ja')
  if ($requiresJapaneseIme) {
    $imeTestScript = Join-Path $PSScriptRoot 'test-japanese-ime-setup.ps1'
    $windowsPowerShell = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
    $testArguments = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}"' -f $imeTestScript
    $testProcess = Start-Process -FilePath $windowsPowerShell -ArgumentList $testArguments -WorkingDirectory $PWD.Path -PassThru -WindowStyle Hidden
    if (-not $testProcess.WaitForExit(60000)) {
      Stop-Process -Id $testProcess.Id -Force -ErrorAction SilentlyContinue
      throw 'Japanese IME setup tests exceeded their 60-second timeout.'
    }
    if ($testProcess.ExitCode -ne 0) {
      throw "Japanese IME setup tests failed with exit code $($testProcess.ExitCode)."
    }
    Initialize-JapaneseIme
  }
  if ($JapaneseImeOnly) {
    $imeArgs = @(':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
      '-PguiTestLocale=ja', '-PguiTestUiScale=1.0', '-PguiTestSuite=full')
    foreach ($required in $japaneseImeTests) { $imeArgs += @('--tests', $required) }
    Invoke-GuiGate 'japanese-ime-ja-100' $imeArgs 1200 -requiredTests $japaneseImeTests
    return
  }
  if (-not [string]::IsNullOrWhiteSpace($TestFilter)) {
    $safeFilter = ($TestFilter -replace '[^A-Za-z0-9_.-]', '_')
    $safeScale = $Scale.Replace('.', '-')
    Write-Host "Run targeted GUI test filter: $TestFilter (locale=$Locale, scale=$Scale). This run is not full GUI acceptance coverage."
    $focusedArgs = @(
      ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
      "-PguiTestLocale=$Locale", "-PguiTestUiScale=$Scale", '-PguiTestSuite=full',
      '--tests', $TestFilter
    )
    Invoke-GuiGate "focused-$safeFilter-$Locale-$safeScale" $focusedArgs 1200
    return
  }

  if ($Part -eq 'german') {
    Invoke-GermanGuiGate
    return
  }

  if ($Part -ne 'visual') {
    Write-Host "GUI acceptance Step 1/2: run the '$Suite' suite at 100% (ja)."
    try {
      $functionalTimeoutSeconds = if ($Suite -eq 'full') { 4200 } else { 1200 }
      $functionalArgs = @(
        ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
        '-PguiTestLocale=ja', '-PguiTestUiScale=1.0'
      )
      if ($Suite -eq 'visual') {
        foreach ($testClass in $visualTests) { $functionalArgs += @('--tests', $testClass) }
      } else {
        $functionalArgs += "-PguiTestSuite=$Suite"
      }
      if ($StableReleaseGate) {
        $functionalArgs += @('-PguiTestExcludeResponsivenessSoak=true', '-PguiTestExcludeJapaneseIme=true')
      }
      $functionalLabel = "functional-$Suite-ja-100"
      if ($ShardCount -gt 0) {
        Write-Host "GUI acceptance Step 1/2 runs class shard $Shard of $ShardCount; the other shards run on their own Windows runners."
        $functionalArgs += "-PguiTestShard=$Shard/$ShardCount"
        $functionalLabel += "-shard-$Shard-of-$ShardCount"
      }
      Invoke-GuiGate $functionalLabel $functionalArgs $functionalTimeoutSeconds
    } catch {
      $gateFailures.Add($_.Exception.Message)
      if ($Part -eq 'functional') { throw "GUI acceptance Step 1/2 failed at 100%: $($_.Exception.Message)" }
      throw "GUI acceptance Step 1/2 failed at 100%; Step 2 (locale/scale matrix) was not run: $($_.Exception.Message)"
    }
  }

  if ($Suite -eq 'smoke') {
    # Full discovery includes these journeys already. Keep the curated smoke
    # as-is and select these methods once on the same Windows desktop.
    $supplementalTests = @(
      'com.microproject.ui.report.NamedTableReportGuiAcceptanceTest.savedNamedTablesOpenInReportViewAndExportTheSelectedRows',
      'com.microproject.ui.report.NamedTableReportGuiAcceptanceTest.physicalNamedTableSelectionBandedRowsUndoAndMpoRoundTrip',
      'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.physicalReportGanttOutputUsesTheDocumentGanttWithoutLeavingReport',
      'com.microproject.ui.frame.TaskFormFormatGuiAcceptanceTest.physicalLowerFormFocusExposesItsFormatContext',
      'com.microproject.ui.frame.TaskFormFormatGuiAcceptanceTest.refusingToDiscardKeepsTheFormOpenOnEveryClosingRoute',
      'com.microproject.ui.frame.InformationPaneGuiAcceptanceTest.clickingAnotherDocumentAsksAboutTheUnappliedName',
      'com.microproject.ui.frame.InformationPaneGuiAcceptanceTest.theSmallestWindowKeepsEveryControlWithinReach',
      'com.microproject.ui.frame.InformationPaneGuiAcceptanceTest.openingBesideTheTaskInspectorLeavesRoomForThePane',
      'com.microproject.ui.frame.TaskFormDocumentCloseGuiAcceptanceTest.fileCloseAndQuitKeepTheDraftOnNoAndFileCloseDropsItOnYes',
      'com.microproject.ui.frame.TaskFormDocumentCloseGuiAcceptanceTest.theCloseButtonOfOneOfTwoWindowsAsksForItsOwnDocument',
      'com.microproject.ui.frame.DocumentReplacementGuiAcceptanceTest.cancellingTheSavePromptOpensNeitherADroppedFileNorANewProject',
      'com.microproject.ui.frame.DocumentReplacementGuiAcceptanceTest.inputTypedWhileTheReplacedDocumentIsSavedKeepsItOpen',
      'com.microproject.ui.frame.TaskFormDocumentCloseGuiAcceptanceTest.refusingTheFormQuestionAlsoKeepsThePaneInput',
      'com.microproject.ui.frame.TaskFormDocumentCloseGuiAcceptanceTest.refusingToQuitForAnotherDocumentKeepsThePaneInputWithoutAskingAgain',
      'com.microproject.ui.dialog.CriticalChainStatusDialogGuiAcceptanceTest.keyboardFocusOnReopenedBufferHistoryHasAVisibleCueBeforeSelection',
      'com.microproject.ui.dialog.NewProjectCcpmGuiAcceptanceTest.blankFileNewCannotCreateAppliedCcpmPlanAndNetworkKeepsGuidance',
      'com.microproject.ui.frame.NewProjectCalendarDefaultsGuiAcceptanceTest.physicalFileNewAndNoDialogUseTheSessionSnapshotInsteadOfTheActiveDocument',
      'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.ribbonCommandsReturnTheFocusToTheTable',
      'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.physicalTaskInspectorDiagnosticsAreAvailableWithoutATask',
      'com.microproject.ui.dialog.TaskInformationCrossProjectGuiAcceptanceTest.sameNamedDocumentsOfferBothPredecessorAndSuccessorChoices',
      'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.fontMenusPreserveTaskSelectionThroughCancelAndUndo',
      'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.taskSheetSortsTheVisibleGanttProjection',
      'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.directRecentReportsDismissAndReopenWithMouseAndKeyboard',
      'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.splitAndCommandDisclosuresDoNotDispatchOnDismissal',
      'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.largeGanttCaptionSurvivesArrowRolloverAndOpenMenu',
      'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.narrowRibbonExposesCollapsedCommandsThroughMousePopup',
      'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher',
      'com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.narrowTabStripKeepsFileAndSelectedTabVisibleAndExposesHiddenTabs',
      'com.microproject.ui.ribbon.RibbonKeyTipGuiAcceptanceTest.customTaskGroupKeyTipDoesNotStealTheCopyKey',
      'com.microproject.ui.view.spreadsheet.TaskTextInputGuiAcceptanceTest.firstHalfTimeResourcePreservesFixedWork',
      'com.microproject.ui.view.views.GanttBarDateDragGuiAcceptanceTest.robotBlankTaskInsertionKeepsNameSelectionWithoutAChartBand',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.savingDuringACellEditWritesTheShownEntry',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.theSaveButtonWritesConfirmedInputMethodTextAndWaitsForUnconfirmedText',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.taskInformationKeepsUnconfirmedInputMethodTextOutOfTheTask',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.escapeWhileComposingKeepsTheDialogOpen',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.assignmentNotesAreNotWrittenWhileComposing',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.savingKeepsAnInvalidEntryInItsEditorAndWritesNothing',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.savingDuringAResourceCellEditWritesTheShownEntry',
      'com.microproject.ui.frame.CellInputGuiAcceptanceTest.saveAsCloseAndQuitTreatTheOpenEntryAsSaveDoes',
      'com.microproject.ui.view.views.MasterSubprojectMpoGuiAcceptanceTest.saveActionPersistsDirtyLinkedChildWhenMasterIsClean',
      'com.microproject.ui.frame.StartupLauncherConfigurationGuiAcceptanceTest.actualJavaEntryOpensQuotedAndLegacyMixedFormatsInArgumentOrder',
      'com.microproject.ui.frame.StartupLauncherConfigurationGuiAcceptanceTest.actualLauncherRestoresLocaleAndDateFormatAcrossTwoProcesses',
      'com.microproject.ui.view.gantt.GanttCompactBarAffordanceGuiAcceptanceTest.physicalRibbonEscapeAndTimelineToggleRetireTheExactVisibleSplit',
      'com.microproject.ui.view.gantt.GanttCompactBarAffordanceGuiAcceptanceTest.robotCanSeeAndUseAnUpperLinkEdgeWithoutChangingProgress',
      'com.microproject.ui.frame.GanttAnnotationWorkspaceGuiAcceptanceTest.popupAndRibbonDialogsKeepOnePaintedWorkspaceChoice',
      'com.microproject.ui.frame.GanttAnnotationWorkspaceGuiAcceptanceTest.trackingLayoutReopensAndPaintsItsSavedProfile',
      'com.microproject.ui.frame.ReportChartRibbonGuiAcceptanceTest.chartLegendAndHistogramUseDifferentVisibleData',
      'com.microproject.ui.frame.ReportChartRibbonGuiAcceptanceTest.chartNamedFilterDismissalAndClearOnlyAffectTheFocusedDocumentPane',
      'com.microproject.ui.frame.ReportChartRibbonGuiAcceptanceTest.ordinaryTaskFiltersAreOwnedByTheirDocumentAcrossWindowSwitches',
      'com.microproject.ui.frame.ReportChartRibbonGuiAcceptanceTest.reportLowerGanttSearchAndAssignmentFollowTheSelectedDocument',
      'com.microproject.ui.frame.RibbonCtrlF1GuiAcceptanceTest.physicalCtrlF1FromTaskCellDoesNotOpenContextHelp',
      'com.microproject.ui.frame.RibbonExternalCommandGuiAcceptanceTest.robotOpensHelpAndAboutWithCurrentArtwork',
      'com.microproject.ui.frame.TaskPercentProgressGuiAcceptanceTest.quickAccessHistoryDistinguishesMenuFromSingleStep',
      'com.microproject.ui.frame.TaskPercentProgressGuiAcceptanceTest.quickAccessHistoryRejectsQueuedSelectionsAfterHistoryOrDocumentChanges',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.realLocalePreferencesPreserveBothEmbeddedDocumentLifetimes',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.tablesKeepTheirColumnsFromEnglishWithGanttVisible',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.tablesKeepTheirColumnsFromEnglishWithResourceSheetVisible',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.tablesKeepTheirColumnsFromJapaneseWithGanttVisible',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.tablesKeepTheirColumnsFromJapaneseWithResourceSheetVisible',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.unconfirmedFormInputSurvivesARealLanguageChange',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.theFrontDocumentStaysInFrontWithItsPaneInputAfterALanguageChange',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.aNameBeingTypedIntoACellReachesItsTaskBeforeALanguageChange',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.visitingFieldsAndCancelledInputAskNothing',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.cancelButtonWarnsWhenLaterEditKeepsInput',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.escapeWarnsWhenLaterEditKeepsInput',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.windowCloseWarnsWhenLaterEditKeepsInput',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.cancelButtonRollsBackWithoutLaterEdit',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.escapeRollsBackWithoutLaterEdit',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.windowCloseRollsBackWithoutLaterEdit',
      'com.microproject.ui.frame.MpoLocaleRebuildGuiAcceptanceTest.okKeepsEarlierDialogAndLaterEditWithoutWarning',
      'com.microproject.ui.frame.UsabilityLocaleRebuildGuiAcceptanceTest.savedColdLanguageAndTwoRealRebuildsTranslateFreshPreferencesAndLevelingLabels',
      'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.nextOverallocationUsesDatedCutoverAndSkipsTheVisibleUnderCapacityTask',
      'com.microproject.ui.dialog.PreferencesDialogGuiAcceptanceTest.formatSettingsSwitchBetweenFollowOsAndCustomAndKeepStoredValuesCompatible',
      'com.microproject.ui.frame.RibbonExternalCommandGuiAcceptanceTest.fileOpenInspectsIncompleteArchiveWithoutOpeningOrSavingIt',
      'com.microproject.ui.frame.RibbonExternalCommandGuiAcceptanceTest.robotOpensPodEmbeddedAndPlainXmlRecoveryFromTheFileRibbon',
      'com.microproject.ui.frame.SaveAsOpenDocumentTargetGuiAcceptanceTest.secondDocumentOwnsBothSettingsDialogs',
      'com.microproject.ui.frame.SaveAsOpenDocumentTargetGuiAcceptanceTest.secondDocumentOwnsFirstSaveThroughItsWindowShortcut',
      'com.microproject.ui.frame.SaveAsOpenDocumentTargetGuiAcceptanceTest.secondDocumentOwnsNativeFirstSaveThroughItsWindowShortcut',
      'com.microproject.ui.frame.SaveAsOpenDocumentTargetGuiAcceptanceTest.saveAsOntoAnotherOpenDocumentsFileStopsBeforeWritingAndLaterSavesStillWork',
      'com.microproject.ui.frame.SaveAsOpenDocumentTargetGuiAcceptanceTest.realNativeChooserSaveAsOntoAnotherOpenDocumentsFileStopsBeforeWriting',
      'com.microproject.ui.dialog.assignment.ReplacementAssignmentLifecycleGuiAcceptanceTest.replaceAcceptCancelAndWindowCloseReleaseTheOneShotPane',
      'com.microproject.ui.frame.RibbonExternalCommandGuiAcceptanceTest.nativeSaveAsUsesTheSelectedCurrentAndRecentFolders',
      'com.microproject.ui.frame.TimelineTeamPlannerRibbonGuiAcceptanceTest.timelinePaneKeepsDocumentSelectionAndEditingOwnership',
      'com.microproject.ui.frame.TimelineTeamPlannerRibbonGuiAcceptanceTest.backgroundWorkspaceRestoreKeepsForegroundRibbonAndSelection',
      'com.microproject.ui.dialog.TeamPlannerDialogGuiAcceptanceTest.embeddedPlannerRefreshMasksSidePanesAndSharedProjectBars',
      'com.microproject.ui.dialog.TeamPlannerDialogGuiAcceptanceTest.ordinaryUnassignedTaskMovesInAndOutOfTheLiveSideList',
      'com.microproject.ui.shell.OfficeChromeRibbonDisplayGuiAcceptanceTest.titleBarDisplayOptionsPhysicallySwitchBetweenAllRibbonModes',
      'com.microproject.ui.dialog.PreferencesCustomizeGuiAcceptanceTest.resetSelectedTabAndResetAllRestoreOnlyTheirOwnScope',
      'com.microproject.ui.dialog.PreferencesCustomizeGuiAcceptanceTest.exportResetImportAndApplyRestoreTheCustomization',
      'com.microproject.ui.frame.workspace.DefaultFrameManagerGuiAcceptanceTest.robotSwitchesBetweenTwoOpenProjectsWithoutMixingFrames',
      'com.microproject.ui.frame.NetworkCalendarRibbonGuiAcceptanceTest.networkAndCalendarFormatTabsActOnTheirViews',
      'com.microproject.ui.testsupport.GuiFailureCaptureGuiAcceptanceTest.nativeKeyboardGuardAcceptsOwnedInputAndRejectsNonOverlappingForeground',
      'com.microproject.ui.testsupport.GuiFailureCaptureGuiAcceptanceTest.windowActivationUsesCaptionClickWithoutSendingKeys',
      'com.microproject.ui.dialog.DateFieldDialogsGuiAcceptanceTest.calendarOpensMovesAndChoosesWithTheKeyboard',
      'com.microproject.ui.dialog.WelcomeDialogButtonsGuiAcceptanceTest.createIsTheDefaultButtonAndEveryChoiceReachesTheForm',
      'com.microproject.ui.dialog.DependencyDialogsGuiAcceptanceTest.licenseHasOnlyCloseAndEscapeClosesIt'
    )
    Write-Host 'GUI acceptance additional smoke coverage: Gantt Escape / Timeline, Gantt annotation, task-table Ctrl+F1 / Help, locale/format, legacy POD, document-owned dialogs / Save As, and native keyboard foreground ownership / caption activation (Japanese 100%).'
    $supplementalArgs = @(
      ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
      '-PguiTestLocale=ja', '-PguiTestUiScale=1.0', '-PguiTestSuite=full'
    )
    # Use the exact same full selectors for the file and the receipt check.
    Invoke-GuiGate 'supplemental-ja-100' $supplementalArgs 1200 -requiredTests $supplementalTests -FileSelectors

    if ($env:GUI_FONT_REFERENCE_3593 -eq 'true') {
      # The English Windows Japanese-name font regression does not occur in the
      # Japanese smoke locale. Exercise its affected reference once, without running
      # the full manual visual matrix on each pull request.
      $sheetFontReferenceTest = 'com.microproject.ui.frame.JapaneseSheetFontGuiAcceptanceTest.physicalTaskAndResourceNameFontsAndGeometryMatchUiLocale'
      $sheetFontReferenceArgs = @(
        ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
        '-PguiTestLocale=en', '-PguiTestUiScale=1.0', '-PguiTestSuite=full',
        '--tests', $sheetFontReferenceTest
      )
      Invoke-GuiGate 'supplemental-sheet-font-en-100' $sheetFontReferenceArgs 1200 -requiredTests @($sheetFontReferenceTest)
    }
  }

  if ($Suite -in @('full', 'visual') -and $Part -ne 'functional') {
    if ($StableReleaseGate) {
      if ($Part -eq 'visual') {
        Write-Host 'GUI acceptance Step 2/2: run the English 100% visual leg; the Japanese 100% suite runs on other Windows runners.'
      } else {
        Write-Host 'GUI acceptance Step 2/2: run the English 100% visual leg after the Japanese 100% suite passed.'
      }
      $locale = 'en'
      $scale = '1.0'
      Write-Host "GUI visual gate: locale=$locale scale=$scale"
      $gradleArgs = @(
        ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
        "-PguiTestLocale=$locale", "-PguiTestUiScale=$scale"
      )
      foreach ($testClass in $visualTests) { $gradleArgs += @('--tests', $testClass) }
      Invoke-GuiGate "visual-$locale-$scale" $gradleArgs 1200
    } else {
      if ($Part -eq 'visual') {
        Write-Host 'GUI acceptance Step 2/2: run the broader visual matrix; the Japanese 100% suite runs on other Windows runners.'
      } else {
        Write-Host 'GUI acceptance Step 2/2: run the broader visual matrix after the 100% suite passed.'
      }
      foreach ($locale in @('ja', 'en')) {
        # Step 1 already ran the Japanese 100% baseline. Run the remaining
        # visual legs without repeating that baseline. 150% is not run: on the
        # 1024x768 hosted display it leaves 683x512, which cannot hold every
        # scaled control on screen (#1629).
        $scales = if ($locale -eq 'ja') { @('1.25') } else { @('1.0', '1.25') }
        foreach ($scale in $scales) {
          Write-Host "GUI visual gate: locale=$locale scale=$scale"
          $gradleArgs = @(
            ':microproject_ui:guiTest', '--max-workers=1', '--console=plain',
            "-PguiTestLocale=$locale", "-PguiTestUiScale=$scale"
          )
          foreach ($testClass in $visualTests) { $gradleArgs += @('--tests', $testClass) }
          try {
            Invoke-GuiGate "visual-$locale-$scale" $gradleArgs 1200
          } catch {
            if ($_.Exception.Message -match 'GUI_ENVIRONMENT_CONTENDED|GUI_ENVIRONMENT_MONITOR_UNAVAILABLE') {
              throw "Full GUI audit stopped at $locale/$scale because the desktop session became unusable: $($_.Exception.Message)"
            }
            $gateFailures.Add($_.Exception.Message)
            Write-Warning "Continuing GUI audit after visual gate failure: $($_.Exception.Message)"
          }
        }
      }
    }
  }
  if ($Suite -eq 'full' -and $Part -eq 'all') { Invoke-GermanGuiGate }
} finally {
  Complete-GuiAcceptanceCleanup
}

if ($gateFailures.Count -gt 0) {
  throw "GUI acceptance Step 2/2 completed with $($gateFailures.Count) failure(s): $($gateFailures -join ' | ')"
}

# Dedicated diagnostic only: run on an isolated Windows CI desktop, not a personal machine.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-f]{40}$')][string]$CandidateHead,
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-f]{40}$')][string]$CandidateTree,
    [Parameter(Mandatory)][ValidateSet('compact','wide')][string]$Leg,
    [string]$EvidenceDirectory = 'diagnostic-evidence/issue3811',
    [switch]$AllowTemporaryModeChange
)
$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw 'This diagnostic requires an isolated real Windows desktop.' }
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_OS -ne 'Windows' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') { throw 'This diagnostic is restricted to dedicated GitHub-hosted Windows Actions jobs.' }
$actualHead = (& git rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or $actualHead -ne $CandidateHead) { throw 'Candidate HEAD mismatch.' }
$actualTree = (& git rev-parse 'HEAD^{tree}').Trim()
if ($LASTEXITCODE -ne 0 -or $actualTree -ne $CandidateTree) { throw 'Candidate tree mismatch.' }
$root = (Get-Location).Path
$evidence = Join-Path $root $EvidenceDirectory
if (Test-Path -LiteralPath $evidence) { throw 'Evidence directory already exists; use a new isolated evidence path.' }
New-Item -ItemType Directory -Path $evidence -ErrorAction Stop | Out-Null
$record = [ordered]@{ candidateHead=$actualHead; candidateTree=$actualTree; leg=$Leg; runnerOs=$env:RUNNER_OS; runnerEnvironment=$env:RUNNER_ENVIRONMENT; callerCommit=$env:GITHUB_SHA; temporaryModeChangeAllowed=[bool]$AllowTemporaryModeChange; availableModes=@(); result='pending' }
function Write-Receipt { $record | ConvertTo-Json -Depth 8 | Set-Content -Encoding utf8 (Join-Path $evidence 'display-receipt.json') }
# Win32 returns driver-supported physical modes. No registry persistence, no guessed DEVMODE.
Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class Issue3811Display {
    [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
    public struct Mode {
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=32)] public string DeviceName;
        public ushort SpecVersion, DriverVersion, Size, DriverExtra;
        public uint Fields;
        public int PositionX, PositionY;
        public uint Orientation, FixedOutput;
        public short Color, Duplex, YResolution, TTOption, Collate;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=32)] public string FormName;
        public ushort LogPixels;
        public uint BitsPerPel, Width, Height, DisplayFlags, Frequency, ICMMethod, ICMIntent,
            MediaType, DitherType, Reserved1, Reserved2, PanningWidth, PanningHeight;
    }
    [DllImport("user32.dll", EntryPoint="EnumDisplaySettingsW", ExactSpelling=true, CharSet=CharSet.Unicode)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool EnumDisplaySettings(string device, int index, ref Mode mode);
    [DllImport("user32.dll", EntryPoint="ChangeDisplaySettingsW", ExactSpelling=true)]
    private static extern int ChangeDisplaySettings(ref Mode mode, uint flags);
    [DllImport("user32.dll", ExactSpelling=true)]
    public static extern int GetSystemMetrics(int index);
    private static Mode Empty() {
        Mode value = new Mode();
        value.Size = (ushort)Marshal.SizeOf(typeof(Mode));
        if (value.Size != 220) throw new InvalidOperationException("Unexpected DEVMODEW size: " + value.Size);
        return value;
    }
    public static Mode Current() {
        Mode current = Empty();
        if (!EnumDisplaySettings(null, -1, ref current)) throw new InvalidOperationException("Cannot read active display mode");
        return current;
    }
    public static Mode[] Available() {
        var result = new List<Mode>();
        for (int i=0; i<4096; i++) {
            Mode candidate = Empty();
            if (!EnumDisplaySettings(null, i, ref candidate)) return result.ToArray();
            result.Add(candidate);
        }
        throw new InvalidOperationException("Display mode enumeration did not terminate");
    }
    public static int Test(Mode mode) { return ChangeDisplaySettings(ref mode, 2); }
    public static int ApplyTemporary(Mode mode) { return ChangeDisplaySettings(ref mode, 0); }
}
'@
function Mode-Facts($mode) {
    [ordered]@{ width=$mode.Width; height=$mode.Height; bitsPerPel=$mode.BitsPerPel; frequency=$mode.Frequency; orientation=$mode.Orientation; fields=$mode.Fields }
}
function Display-Facts {
    $current = [Issue3811Display]::Current()
    [ordered]@{ mode=(Mode-Facts $current); systemMetricsWidth=[Issue3811Display]::GetSystemMetrics(0); systemMetricsHeight=[Issue3811Display]::GetSystemMetrics(1) }
}
function Assert-TestReceipt([string]$method) {
    $class = 'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest'
    $xmlPath = Join-Path $root "modules/microproject_ui/build/test-results/guiTest/TEST-$class.xml"
    if (-not (Test-Path $xmlPath)) { throw "Missing actual XML: $xmlPath" }
    Copy-Item -LiteralPath $xmlPath -Destination (Join-Path $evidence 'actual.xml')
    [xml]$xml = Get-Content -Raw -LiteralPath $xmlPath
    $tests = @($xml.testsuite.testcase)
    if ($tests.Count -ne 1 -or [int]$xml.testsuite.tests -ne 1 -or $tests[0].classname -ne $class -or $tests[0].name -notmatch ('^' + [regex]::Escape($method) + '(\(\))?$')) {
        throw "Unexpected test receipt for $class.$method"
    }
    $record.xml = [ordered]@{ method=$tests[0].name; tests=[int]$xml.testsuite.tests; failures=[int]$xml.testsuite.failures; errors=[int]$xml.testsuite.errors; skipped=[int]$xml.testsuite.skipped }
    Write-Receipt
    if ($record.xml.failures -ne 0 -or $record.xml.errors -ne 0 -or $record.xml.skipped -ne 0 -or $null -ne $tests[0].SelectSingleNode('skipped|failure|error')) { throw 'The selected physical route was not executed successfully.' }
}
$previousStrict = $env:MICROPROJECT_GUI_REQUIRE_WIDE_COLOR_GALLERY
$previousCompact = $env:MICROPROJECT_GUI_REQUIRE_COMPACT_COLOR_GALLERY
$original = $null
$attemptedModeChange = $false
try {
    $original = [Issue3811Display]::Current()
    $record.before = Display-Facts
    $modes = @([Issue3811Display]::Available())
    $record.availableModes = @($modes | ForEach-Object { Mode-Facts $_ })
    Write-Receipt
    if ($Leg -eq 'wide') {
        $env:MICROPROJECT_GUI_REQUIRE_WIDE_COLOR_GALLERY = 'true'
        $env:MICROPROJECT_GUI_REQUIRE_COMPACT_COLOR_GALLERY = 'false'
        $method = 'taskColorGalleryEscapeFromDirectRibbonButton'
        if ($original.Width -lt 1600 -or $original.Height -lt 900) {
            if (-not $AllowTemporaryModeChange) { throw 'Current desktop is too small. No temporary display-mode change was authorized for this isolated runner.' }
            $eligible = @($modes | Where-Object { $_.Width -ge 1600 -and $_.Height -ge 900 -and $_.BitsPerPel -ge 32 -and $_.Orientation -eq $original.Orientation } | Sort-Object @{Expression={ [Math]::Abs([long]$_.Width-1920) + [Math]::Abs([long]$_.Height-1080) }}, @{Expression={ [Math]::Abs([long]$_.Frequency-[long]$original.Frequency) }})
            $record.modeTests = @()
            $chosen = $null
            foreach ($mode in $eligible) {
                $status = [Issue3811Display]::Test($mode)
                $record.modeTests += [ordered]@{ mode=(Mode-Facts $mode); result=$status }
                if ($status -eq 0) { $chosen = $mode; break }
            }
            Write-Receipt
            if ($null -eq $chosen) { throw 'No driver-supported wide mode passed CDS_TEST; the direct leg remains unverified.' }
            $attemptedModeChange = $true
            $record.modeApplyResult = [Issue3811Display]::ApplyTemporary($chosen)
            Write-Receipt
            if ($record.modeApplyResult -ne 0) { throw 'Temporary mode change was refused.' }
            $deadline = [DateTime]::UtcNow.AddSeconds(20)
            do {
                Start-Sleep -Milliseconds 250
                $active = [Issue3811Display]::Current()
            } while (($active.Width -ne $chosen.Width -or $active.Height -ne $chosen.Height) -and [DateTime]::UtcNow -lt $deadline)
            if ($active.Width -ne $chosen.Width -or $active.Height -ne $chosen.Height) { throw 'Actual active mode did not reach the driver-approved dimensions.' }
        }
    } else {
        # Existing physical color test itself asserts JMenu keyboard submenu host. Do not manufacture a pass.
        $env:MICROPROJECT_GUI_REQUIRE_WIDE_COLOR_GALLERY = 'false'
        $env:MICROPROJECT_GUI_REQUIRE_COMPACT_COLOR_GALLERY = 'true'
        $method = 'taskColorGalleriesApplySelectedTasksWithUndoRedoAndMpoReload'
    }
    $record.testDisplay = Display-Facts
    Write-Receipt
    $class = 'com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest'
    $artifacts = Join-Path $evidence 'gui-artifacts'
    $expectedXml = Join-Path $root "modules/microproject_ui/build/test-results/guiTest/TEST-$class.xml"
    if (Test-Path -LiteralPath $expectedXml) { throw 'Selected GUI XML already exists before the test invocation.' }
    $arguments = @(':microproject_ui:guiTest','--max-workers=1','--console=plain','--rerun-tasks','--no-build-cache','--no-configuration-cache','-PguiTestLocale=ja','-PguiTestUiScale=1.0','-PguiTestFocusedRibbonMatrix=true',"-PguiTestArtifactsDir=$artifacts",'--tests',"$class.$method")
    $record.gradleArguments = $arguments
    Write-Receipt
    # Native Gradle failure is itself a diagnostic result, not a missing-XML failure.
    # Do not let PowerShell's optional native-command preference throw before recording the exit.
    $previousNativePreference = $PSNativeCommandUseErrorActionPreference
    try {
        $PSNativeCommandUseErrorActionPreference = $false
        & .\gradlew.bat @arguments 2>&1 | Tee-Object -FilePath (Join-Path $evidence 'gradle.log')
        $record.gradleExit = $LASTEXITCODE
    } finally {
        $PSNativeCommandUseErrorActionPreference = $previousNativePreference
    }
    Write-Receipt
    if ($record.gradleExit -ne 0) {
        if (Test-Path -LiteralPath $expectedXml -PathType Leaf) {
            Copy-Item -LiteralPath $expectedXml -Destination (Join-Path $evidence 'actual.xml')
        }
        throw "Native GUI Gradle invocation failed with exit code $($record.gradleExit); see gradle.log."
    }
    Assert-TestReceipt $method
    if ($Leg -eq 'wide') {
        $summaries = @(Get-ChildItem -Path $artifacts -Filter events.jsonl -Recurse | Where-Object { $_.DirectoryName -match 'taskColorGalleryEscapeFromDirectRibbonButton' })
        if ($summaries.Count -ne 1) { throw 'Missing exact direct-route recorder witness.' }
        $events = @(Get-Content -LiteralPath $summaries[0].FullName | ForEach-Object { $_ | ConvertFrom-Json })
        # Actual recorder schema: type=step, name, attributes. Require one of each, not log text.
        $witnesses = @{}
        foreach ($marker in @('direct-color-gallery-display','direct-color-gallery-button','direct-color-gallery-escape')) {
            $matching = @($events | Where-Object { $_.type -eq 'step' -and $_.name -eq $marker })
            if ($matching.Count -ne 1) { throw "Missing or duplicated physical witness $marker" }
            $witnesses[$marker] = $matching[0].attributes
        }
        $display = $witnesses['direct-color-gallery-display']
        $button = $witnesses['direct-color-gallery-button']
        $escape = $witnesses['direct-color-gallery-escape']
        $record.directWitnesses = $witnesses
        Write-Receipt
        if (-not $display.strictWide -or [Math]::Abs([double]$display.scaleX - 1.0) -gt 0.001 -or [Math]::Abs([double]$display.scaleY - 1.0) -gt 0.001 -or $display.screenWidth -ne $record.testDisplay.mode.width -or $display.screenHeight -ne $record.testDisplay.mode.height -or $display.windowWidth -le 0 -or $display.windowHeight -le 0) {
            throw 'Measured Java display/scale does not agree with the active Windows mode.'
        }
        if ($button.command -ne 'RibbonFillColor' -or $button.overflow -ne $false -or $button.width -le 0 -or $button.height -le 0 -or $escape.popupShowing -ne $false -or $escape.ownerWindowRestored -ne $true) {
            throw 'Direct button or Escape ownership witness is invalid.'
        }
        foreach ($label in @('before','open','after')) {
            if (@(Get-ChildItem -Path $artifacts -Filter "issue3811-direct-$label-*.png" -File).Count -ne 1) { throw "Missing actual $label screenshot" }
        }
    } else {
        $summaries = @(Get-ChildItem -Path $artifacts -Filter events.jsonl -Recurse | Where-Object { $_.DirectoryName -match 'taskColorGalleriesApplySelectedTasksWithUndoRedoAndMpoReload' })
        if ($summaries.Count -ne 1) { throw 'Missing exact compact-route recorder witness.' }
        $events = @(Get-Content -LiteralPath $summaries[0].FullName | ForEach-Object { $_ | ConvertFrom-Json })
        $initial = @($events | Where-Object { $_.type -eq 'step' -and $_.name -eq 'compact-color-gallery-initial' })
        $direct = @($events | Where-Object { $_.type -eq 'step' -and $_.name -eq 'compact-color-gallery-direct-keyboard' })
        $layout = @($events | Where-Object { $_.type -eq 'step' -and $_.name -eq 'compact-color-gallery-layout' })
        $menu = @($events | Where-Object { $_.type -eq 'step' -and $_.name -eq 'compact-color-gallery-menu' })
        $record.compactWitnesses = [ordered]@{initial=$initial;directKeyboard=$direct;layout=$layout;menu=$menu}
        Write-Receipt
        if ($initial.Count -ne 2 -or $direct.Count -ne 2 -or $layout.Count -ne 1 -or $menu.Count -ne 1) { throw 'Missing or duplicate compact-route witness.' }
        foreach ($command in @('RibbonFillColor','RibbonFontColor')) {
            $before = @($initial | Where-Object { $_.attributes.command -eq $command })
            $keyboard = @($direct | Where-Object { $_.attributes.command -eq $command })
            if ($before.Count -ne 1 -or $keyboard.Count -ne 1) { throw "Missing direct keyboard witness for $command" }
            $b = $before[0].attributes
            $k = $keyboard[0].attributes
            if ($b.direct -ne $true -or $b.strictCompact -ne $true -or $b.windowWidth -ne $layout[0].attributes.initialWidth -or $k.width -le 0 -or $k.height -le 0 -or $k.popupShowing -ne $false -or $k.ownerRestored -ne $true) { throw "Invalid direct keyboard route witness for $command" }
        }
        $l = $layout[0].attributes
        $m = $menu[0].attributes
        if ($l.collapsedMenus -ne $true -or $l.windowWidth -lt $l.minimumWidth -or $l.windowWidth -ge $l.initialWidth -or $l.windowHeight -le 0 -or $m.command -ne 'RibbonFillColor' -or $m.parentShowing -ne $true -or $m.width -le 0 -or $m.height -le 0) { throw 'Invalid actual collapsed submenu geometry or host witness.' }
    }
    $record.result = 'passed'
} catch {
    $record.result = 'failed'
    $record.failure = $_.Exception.Message
    throw
} finally {
    $env:MICROPROJECT_GUI_REQUIRE_WIDE_COLOR_GALLERY = $previousStrict
    $env:MICROPROJECT_GUI_REQUIRE_COMPACT_COLOR_GALLERY = $previousCompact
    if ($attemptedModeChange -and $null -ne $original) {
        $record.restoreResult = [Issue3811Display]::ApplyTemporary($original)
        $restoreDeadline = [DateTime]::UtcNow.AddSeconds(20)
        do {
            $record.afterRestore = Display-Facts
            $restored = $record.afterRestore.mode.width -eq $original.Width -and $record.afterRestore.mode.height -eq $original.Height -and $record.afterRestore.mode.bitsPerPel -eq $original.BitsPerPel -and $record.afterRestore.mode.frequency -eq $original.Frequency -and $record.afterRestore.mode.orientation -eq $original.Orientation
            if (-not $restored) { Start-Sleep -Milliseconds 250 }
        } while (-not $restored -and [DateTime]::UtcNow -lt $restoreDeadline)
        if ($record.restoreResult -ne 0 -or -not $restored) {
            $record.result = 'failed'
            $record.restoreFailure = 'Original display mode not restored.'
            Write-Receipt
            throw $record.restoreFailure
        }
    }
    Write-Receipt
}

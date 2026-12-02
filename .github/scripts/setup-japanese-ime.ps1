<#PSScriptInfo
.VERSION 1.0
.GUID 5a3c9f2e-7b1d-4f8a-9c2e-1f4b6d8e0a3c
.AUTHOR microProject
.COMPANYNAME microProject
.COPYRIGHT (c) 2026 microProject
.TAGS Japanese IME, GitHub Actions, Windows
.LICENSEURI https://opensource.org/licenses/MIT
.PROJECTURI https://github.com/tetsuji16/microProject
#>

<#
.SYNOPSIS
Installs and configures the Japanese IME on a Windows hosted runner for GUI acceptance testing.

.DESCRIPTION
This script installs the Japanese language pack and Microsoft IME, sets it as the default
input method, and verifies that it is available for the current user session. It logs
the initialization status, available input profiles, and any failures.

The script is designed to be idempotent and safe to run multiple times. It does not
modify the host machine's permanent settings outside of the current user session.

.OUTPUTS
Writes a JSON status object to the pipeline with the following properties:
- Success: Boolean indicating whether the IME was successfully activated
- InputProfiles: Array of available input method identifiers
- ActiveProfile: The currently active input method identifier
- ErrorMessage: Error details if initialization failed
- DurationMs: Time taken for initialization in milliseconds

.EXAMPLE
.\setup-japanese-ime.ps1 -LogFile "C:\logs\ime-setup.log"
#>

param(
    [Parameter(Mandatory = $false)]
    [string]$LogFile = (Join-Path $env:TEMP "microproject-ime-setup.log"),

    [Parameter(Mandatory = $false)]
    [int]$TimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'

# Helper function to write timestamped log entries
function Write-ImeLog {
    param(
        [Parameter(Mandatory = $true)][string]$Message,
        [ValidateSet('Info', 'Warning', 'Error')][string]$Level = 'Info'
    )
    $timestamp = (Get-Date).ToString('o')
    $entry = "$timestamp [$Level] $Message"
    Write-Host $entry
    if ($LogFile) {
        try {
            Add-Content -LiteralPath $LogFile -Value $entry -Encoding UTF8
        } catch {
            Write-Warning "Failed to write to log file: $_"
        }
    }
}

# Initialize log
$timer = [System.Diagnostics.Stopwatch]::StartNew()
$script:imeSetupStatus = @{
    Success = $false
    InputProfiles = @()
    ActiveProfile = $null
    ErrorMessage = $null
    DurationMs = 0
}

try {
    Write-ImeLog "Starting Japanese IME setup on Windows hosted runner"

    # Check if we're on Windows
    if (-not $IsWindows) {
        throw "This script only runs on Windows"
    }

    # Get current input method list before changes
    Write-ImeLog "Enumerating current input methods..."
    $currentInputMethods = Get-WinUserLanguageList
    Write-ImeLog "Current user language list: $($currentInputMethods | ForEach-Object { $_.LanguageTag })"

    $inputProfilesBefore = @()
    try {
        $inputProfilesBefore = Get-WinLanguageBarOption | Select-Object -ExpandProperty InputMethodTips
    } catch {
        Write-ImeLog "Could not enumerate input method tips (may not be available): $_" -Level 'Warning'
    }
    Write-ImeLog "Input method tips before: $($inputProfilesBefore.Count)"

    # Check if Japanese is already in the language list
    $japaneseLang = $currentInputMethods | Where-Object { $_.LanguageTag -eq 'ja-JP' }

    if (-not $japaneseLang) {
        Write-ImeLog "Japanese (ja-JP) not found in user language list. Installing language pack..."

        # Install the Japanese language pack
        # Note: On GitHub Actions windows-latest, the language pack may already be available
        # but not added to the user's language list.
        try {
            # Add Japanese to the user's language list
            $japaneseLang = New-WinUserLanguageList -Language ja-JP
            $currentInputMethods.Add($japaneseLang)
            Set-WinUserLanguageList -LanguageList $currentInputMethods -Force
            Write-ImeLog "Added Japanese (ja-JP) to user language list"
        } catch {
            Write-ImeLog "Failed to add Japanese language: $_" -Level 'Error'
            throw
        }
    } else {
        Write-ImeLog "Japanese (ja-JP) already present in user language list"
    }

    # Ensure Microsoft IME is installed for Japanese
    # The language pack should include it, but we verify
    Write-ImeLog "Verifying Japanese IME availability..."

    # Get the input method tips for Japanese
    $japaneseImeTips = @()
    try {
        $allTips = Get-WinLanguageBarOption | Select-Object -ExpandProperty InputMethodTips
        $japaneseImeTips = $allTips | Where-Object { $_.LanguageTag -eq 'ja-JP' }
        Write-ImeLog "Found $($japaneseImeTips.Count) Japanese IME tip(s)"
        foreach ($tip in $japaneseImeTips) {
            Write-ImeLog "  IME Tip: $($tip.InputMethodTip) - $($tip.Description)"
        }
    } catch {
        Write-ImeLog "Could not enumerate IME tips: $_" -Level 'Warning'
    }

    # Set the default input method to Japanese Microsoft IME
    # The IME identifier for Microsoft IME is typically {03B5835F-F03C-411B-9CE2-AA234E906A8A}
    # or similar. We'll try to find and set it.
    Write-ImeLog "Setting Japanese Microsoft IME as default input method..."

    $imeSet = $false
    try {
        # Try to set the default input method override to Japanese Microsoft IME
        # The CLSID for Microsoft IME (Japanese) is typically:
        # {03B5835F-F03C-411B-9CE2-AA234E906A8A} or {81D4E9C9-1D3B-41BC-9E6C-4B40BF79E35E}
        # We use the language tag approach which is more reliable
        Set-WinDefaultInputMethodOverride -InputTip "0411:00000411"  # Japanese IME
        $imeSet = $true
        Write-ImeLog "Set default input method to Japanese IME via InputTip"
    } catch {
        Write-ImeLog "Set-WinDefaultInputMethodOverride with InputTip failed: $_" -Level 'Warning'

        # Alternative: try setting via language list order
        try {
            # Move Japanese to the top of the language list
            $langList = Get-WinUserLanguageList
            $jaIndex = $null
            for ($i = 0; $i -lt $langList.Count; $i++) {
                if ($langList[$i].LanguageTag -eq 'ja-JP') {
                    $jaIndex = $i
                    break
                }
            }
            if ($null -ne $jaIndex -and $jaIndex -gt 0) {
                $jaLang = $langList[$jaIndex]
                $langList.RemoveAt($jaIndex)
                $langList.Insert(0, $jaLang)
                Set-WinUserLanguageList -LanguageList $langList -Force
                Write-ImeLog "Moved Japanese to top of language list"
                $imeSet = $true
            }
        } catch {
            Write-ImeLog "Failed to reorder language list: $_" -Level 'Warning'
        }
    }

    # Wait a moment for the input method to be activated
    Start-Sleep -Seconds 3

    # Verify the active input method
    Write-ImeLog "Verifying active input method..."
    $activeProfile = $null
    $inputProfilesAfter = @()

    try {
        $inputProfilesAfter = Get-WinLanguageBarOption | Select-Object -ExpandProperty InputMethodTips
        Write-ImeLog "Input method tips after: $($inputProfilesAfter.Count)"
        foreach ($tip in $inputProfilesAfter) {
            Write-ImeLog "  IME Tip: $($tip.InputMethodTip) - $($tip.Description)"
        }

        # Check current input language
        $currentInputLang = (Get-WinLanguageBarOption).CurrentInputMethodTip
        if ($currentInputLang) {
            $activeProfile = $currentInputLang.InputMethodTip
            Write-ImeLog "Active input method tip: $activeProfile"
        }
    } catch {
        Write-ImeLog "Could not verify active input method: $_" -Level 'Warning'
    }

    # Also check via the InputMethod API (for the current thread)
    try {
        Add-Type -AssemblyName System.Windows.Forms
        $currentKL = [System.Windows.Forms.InputLanguage]::CurrentInputLanguage
        Write-ImeLog "Current InputLanguage (WinForms): $($currentKL.Culture.Name) - $($currentKL.LayoutName)"
        if ($currentKL.Culture.Name -eq 'ja-JP') {
            $activeProfile = $currentKL.LayoutName
            $imeSet = $true
        }
    } catch {
        Write-ImeLog "Could not check WinForms InputLanguage: $_" -Level 'Warning'
    }

    # Final status
    $script:imeSetupStatus.Success = $imeSet
    $script:imeSetupStatus.InputProfiles = $inputProfilesAfter | ForEach-Object { $_.InputMethodTip }
    $script:imeSetupStatus.ActiveProfile = $activeProfile

    if ($imeSet) {
        Write-ImeLog "Japanese IME setup completed successfully"
    } else {
        $script:imeSetupStatus.ErrorMessage = "Japanese IME could not be activated"
        Write-ImeLog "Japanese IME setup completed with warnings - IME may not be active" -Level 'Warning'
    }

} catch {
    $script:imeSetupStatus.Success = $false
    $script:imeSetupStatus.ErrorMessage = $_.Exception.Message
    Write-ImeLog "Japanese IME setup failed: $($_.Exception.Message)" -Level 'Error'
} finally {
    $timer.Stop()
    $script:imeSetupStatus.DurationMs = $timer.ElapsedMilliseconds

    # Output status as JSON for consumption by other scripts
    $json = $script:imeSetupStatus | ConvertTo-Json -Depth 5 -Compress
    Write-Host "IME_SETUP_STATUS_JSON:$json"

    if ($LogFile) {
        try {
            $json | Out-File -LiteralPath (Join-Path (Split-Path $LogFile) 'ime-setup-status.json') -Encoding UTF8
        } catch {
            Write-Warning "Failed to write status JSON: $_"
        }
    }
}

# Exit with appropriate code
if (-not $script:imeSetupStatus.Success) {
    exit 1
}

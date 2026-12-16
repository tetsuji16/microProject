<#
.SYNOPSIS
Configures the current hosted Windows runner for Japanese IME GUI acceptance.
#>
param(
	[Parameter(Mandatory = $true)]
	[string]$LogFile
)

$ErrorActionPreference = 'Stop'
$statusPath = Join-Path (Split-Path -Parent $LogFile) 'ime-setup-status.json'
$timer = [System.Diagnostics.Stopwatch]::StartNew()
$status = [ordered]@{
	Success = $false
	Language = 'ja-JP'
	InputProfile = $null
	DefaultInputProfile = $null
	Capability = 'Language.Basic~~~ja-JP~0.0.1.0'
	DurationMs = 0
	ErrorMessage = $null
}

function Write-ImeLog([string]$message) {
	$entry = '{0} {1}' -f (Get-Date -Format o), $message
	Write-Host $entry
	Add-Content -LiteralPath $LogFile -Value $entry -Encoding utf8
}

try {
	if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
		throw 'Japanese IME setup is supported only on Windows.'
	}
	if (-not $env:GITHUB_ACTIONS) {
		throw 'Japanese IME setup is restricted to hosted GitHub Actions.'
	}

	Write-ImeLog ('OS: {0}; identity: {1}; session: {2}' -f
		[Environment]::OSVersion.VersionString, [Security.Principal.WindowsIdentity]::GetCurrent().Name,
		[Diagnostics.Process]::GetCurrentProcess().SessionId)

	$capabilityName = $status.Capability
	$capability = Get-WindowsCapability -Online -Name $capabilityName
	if ($null -eq $capability) {
		throw "Windows capability was not found: $capabilityName"
	}
	Write-ImeLog ("Japanese typing capability state: {0}" -f $capability.State)
	if ($capability.State -ne 'Installed') {
		Write-ImeLog 'Installing the Japanese typing capability from Windows Update.'
		$installStarted = [Diagnostics.Stopwatch]::StartNew()
		$installation = Add-WindowsCapability -Online -Name $capabilityName
		Write-ImeLog ("Capability installation state: {0}; restart required: {1}; seconds: {2:N0}" -f
			$installation.State, $installation.RestartNeeded, $installStarted.Elapsed.TotalSeconds)
		if ($installation.RestartNeeded) {
			throw 'Installing Japanese typing support requires a Windows restart.'
		}
		$capability = Get-WindowsCapability -Online -Name $capabilityName
		if ($capability.State -ne 'Installed') {
			throw ("Japanese typing capability installation ended in state {0}." -f $capability.State)
		}
	}

	$languageList = Get-WinUserLanguageList
	Write-ImeLog ('Current user language list after capability check: {0}' -f
		(@($languageList | ForEach-Object { [string]$_.LanguageTag }) -join ', '))
	$japaneseDefault = (New-WinUserLanguageList -Language 'ja-JP')[0]
	$inputProfile = @($japaneseDefault.InputMethodTips |
		ForEach-Object { [string]$_ } |
		Where-Object { $_ -like '0411:{03B5835F-F03C-411B-9CE2-AA23E1171E36}*' }) |
		Select-Object -First 1
	if ([string]::IsNullOrWhiteSpace($inputProfile)) {
		throw ('New-WinUserLanguageList did not provide Microsoft Japanese IME. Profiles: {0}' -f
			(@($japaneseDefault.InputMethodTips) -join ', '))
	}

	$language = @($languageList | Where-Object { @('ja', 'ja-JP') -contains [string]$_.LanguageTag }) | Select-Object -First 1
	$languageListChanged = $false
	if ($null -eq $language) {
		[void]$languageList.Add($japaneseDefault)
		$languageListChanged = $true
		$language = $japaneseDefault
	} elseif ($language.InputMethodTips -notcontains $inputProfile) {
		[void]$language.InputMethodTips.Add($inputProfile)
		$languageListChanged = $true
	}
	if ($languageListChanged) {
		Set-WinUserLanguageList -LanguageList $languageList -Force
		$languageList = Get-WinUserLanguageList
		$language = @($languageList | Where-Object { @('ja', 'ja-JP') -contains [string]$_.LanguageTag }) | Select-Object -First 1
		Write-ImeLog ('Persisted user language list: {0}' -f
			(@($languageList | ForEach-Object { [string]$_.LanguageTag }) -join ', '))
	}
	if ($null -eq $language) {
		throw 'Japanese was not added to the current user language list.'
	}

	$inputProfiles = @($language.InputMethodTips | ForEach-Object { [string]$_ })
	Write-ImeLog ('Japanese language profiles: {0}' -f ($inputProfiles -join ', '))
	if ($inputProfiles -notcontains $inputProfile) {
		throw ("Japanese IME profile was not persisted to the user language list: {0}" -f $inputProfile)
	}
	Set-WinDefaultInputMethodOverride -InputTip $inputProfile
	$defaultProfile = [string](Get-WinDefaultInputMethodOverride).InputMethodTip
	if ($defaultProfile -ne $inputProfile) {
		throw ("Default input profile verification failed. Requested '{0}', received '{1}'." -f
			$inputProfile, $defaultProfile)
	}
	Write-ImeLog ("Configured Japanese default input profile: {0}" -f $defaultProfile)
	$status.InputProfile = $inputProfile
	$status.DefaultInputProfile = $defaultProfile
	$status.Success = $true
} catch {
	$status.ErrorMessage = $_.Exception.Message
	Write-ImeLog ('Setup failed: {0}' -f $status.ErrorMessage)
} finally {
	$timer.Stop()
	$status.DurationMs = $timer.ElapsedMilliseconds
	$status | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $statusPath -Encoding utf8
	Write-Host ('Japanese IME setup result: {0}' -f ($status | ConvertTo-Json -Compress))
}

if (-not $status.Success) {
	exit 1
}

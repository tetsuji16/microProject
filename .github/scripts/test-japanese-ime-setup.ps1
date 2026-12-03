<#
.SYNOPSIS
Verifies hosted Japanese IME setup without changing Windows settings.
#>
$ErrorActionPreference = 'Stop'
$previousActionsFlag = $env:GITHUB_ACTIONS
$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) ('ime-setup-test-' + [guid]::NewGuid().ToString('N'))
$global:JapaneseImeSetupTestLanguages = $null
$global:JapaneseImeSetupTestInputTip = $null
$global:JapaneseImeSetupTestCapabilityState = 'NotPresent'
$global:JapaneseImeSetupTestNormalizeTag = $false
New-Item -ItemType Directory -Path $testRoot | Out-Null
$env:GITHUB_ACTIONS = 'true'

function Get-WindowsCapability {
	return [pscustomobject]@{
		Name = 'Language.Basic~~~ja-JP~0.0.1.0'
		State = $global:JapaneseImeSetupTestCapabilityState
	}
}

function Add-WindowsCapability {
	$global:JapaneseImeSetupTestCapabilityState = 'Installed'
	return [pscustomobject]@{ State = 'Installed'; RestartNeeded = $false }
}

function Get-WinUserLanguageList { return ,$global:JapaneseImeSetupTestLanguages }

function Set-WinUserLanguageList {
	param($LanguageList, [switch]$Force)
	$persistedLanguages = New-Object 'System.Collections.Generic.List[Microsoft.InternationalSettings.Commands.WinUserLanguage]'
	foreach ($language in $LanguageList) {
		$persistedLanguageTag = [string]$language.LanguageTag
		if ($global:JapaneseImeSetupTestNormalizeTag -and $persistedLanguageTag -eq 'ja-JP') {
			$persistedLanguageTag = 'ja'
		}
		$persistedLanguage = (New-WinUserLanguageList -Language $persistedLanguageTag)[0]
		$persistedLanguage.InputMethodTips.Clear()
		foreach ($inputMethodTip in $language.InputMethodTips) {
			[void]$persistedLanguage.InputMethodTips.Add([string]$inputMethodTip)
		}
		[void]$persistedLanguages.Add($persistedLanguage)
	}
	$global:JapaneseImeSetupTestLanguages = $persistedLanguages
}

function Set-WinDefaultInputMethodOverride {
	param([string]$InputTip)
	$global:JapaneseImeSetupTestInputTip = $InputTip
}

function Get-WinDefaultInputMethodOverride {
	return [pscustomobject]@{ InputMethodTip = $global:JapaneseImeSetupTestInputTip }
}

function Assert-JapaneseImeSetup([string]$caseName) {
	$logFile = Join-Path $testRoot "$caseName.log"
	& (Join-Path $PSScriptRoot 'setup-japanese-ime.ps1') -LogFile $logFile
	$status = Get-Content -LiteralPath (Join-Path $testRoot 'ime-setup-status.json') -Raw | ConvertFrom-Json
	if (-not $status.Success) {
		throw "$caseName setup failed: $($status.ErrorMessage)"
	}
	if ($global:JapaneseImeSetupTestInputTip -ne $status.DefaultInputProfile) {
		throw "$caseName did not set the verified default input profile."
	}
}

try {
	$expectedTip = '0411:{03B5835F-F03C-411B-9CE2-AA23E1171E36}{A76C93D9-5523-4E90-AAFA-4DB112F9AC76}'

	$global:JapaneseImeSetupTestCapabilityState = 'NotPresent'
	$global:JapaneseImeSetupTestLanguages = New-WinUserLanguageList -Language 'en-US'
	Assert-JapaneseImeSetup 'adds-japanese'
	if ($global:JapaneseImeSetupTestCapabilityState -ne 'Installed') {
		throw 'The missing Japanese typing capability was not installed.'
	}
	if ($global:JapaneseImeSetupTestLanguages.Count -ne 2 -or
		$global:JapaneseImeSetupTestLanguages[1].LanguageTag -ne 'ja-JP' -or
		$global:JapaneseImeSetupTestInputTip -ne $expectedTip) {
		throw 'The English-only language list did not gain the Japanese Microsoft IME profile.'
	}
	Write-Host 'PASS: adds the Japanese Microsoft IME profile to an English-only list.'

	$global:JapaneseImeSetupTestLanguages = New-WinUserLanguageList -Language 'en-US'
	$global:JapaneseImeSetupTestNormalizeTag = $true
	Assert-JapaneseImeSetup 'accepts-normalized-japanese-tag'
	$normalizedJapaneseLanguage = @($global:JapaneseImeSetupTestLanguages | Where-Object LanguageTag -eq 'ja') | Select-Object -First 1
	if ($null -eq $normalizedJapaneseLanguage -or
		$normalizedJapaneseLanguage.InputMethodTips -notcontains $expectedTip) {
		throw 'The persisted ja language tag did not retain the Japanese Microsoft IME profile.'
	}
	Write-Host 'PASS: accepts Windows normalization from ja-JP to ja while verifying the Japanese IME profile.'
	$global:JapaneseImeSetupTestNormalizeTag = $false

	$global:JapaneseImeSetupTestLanguages = New-WinUserLanguageList -Language 'en-US'
	$japaneseLanguage = (New-WinUserLanguageList -Language 'ja-JP')[0]
	$japaneseLanguage.InputMethodTips.Clear()
	[void]$global:JapaneseImeSetupTestLanguages.Add($japaneseLanguage)
	Assert-JapaneseImeSetup 'repairs-japanese'
	if ($japaneseLanguage.InputMethodTips -notcontains $expectedTip) {
		throw 'An existing Japanese language entry did not gain the Microsoft IME profile.'
	}
	Write-Host 'PASS: repairs an existing Japanese entry that has no input profile.'
} finally {
	if ($null -eq $previousActionsFlag) {
		Remove-Item Env:GITHUB_ACTIONS -ErrorAction SilentlyContinue
	} else {
		$env:GITHUB_ACTIONS = $previousActionsFlag
	}
	Remove-Variable JapaneseImeSetupTestLanguages -Scope Global -ErrorAction SilentlyContinue
	Remove-Variable JapaneseImeSetupTestInputTip -Scope Global -ErrorAction SilentlyContinue
	Remove-Variable JapaneseImeSetupTestCapabilityState -Scope Global -ErrorAction SilentlyContinue
	Remove-Variable JapaneseImeSetupTestNormalizeTag -Scope Global -ErrorAction SilentlyContinue
	Remove-Item -LiteralPath $testRoot -Recurse -Force
}

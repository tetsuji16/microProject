Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'windows-candidate-window-ownership.ps1')

function Assert-Condition {
  param([bool] $Condition, [string] $Description)
  if (-not $Condition) { throw "Candidate ownership test: $Description" }
  Write-Host "PASS: $Description"
}

function New-ProcessRow {
  param([int] $Id, [int] $ParentId, [object] $Birth, [string] $Path)
  return [pscustomobject]@{ ProcessId = $Id; ParentProcessId = $ParentId; CreationDate = $Birth; ExecutablePath = $Path }
}

$exe = 'C:\isolated\candidate\microProject.exe'
$started = [DateTime]::new(2026, 12, 9, 4, 0, 0, [DateTimeKind]::Utc)
$launcher = New-ProcessRow 101 10 $started $exe
$child = New-ProcessRow 102 101 ($started.AddMilliseconds(100)) $exe
$foreign = New-ProcessRow 103 88 ($started.AddMilliseconds(100)) $exe
$wrongExe = New-ProcessRow 104 101 ($started.AddMilliseconds(100)) 'C:\other\microProject.exe'
$staleChild = New-ProcessRow 105 101 ($started.AddMilliseconds(-100)) $exe
$grandchild = New-ProcessRow 106 102 ($started.AddMilliseconds(200)) $exe
$reusedLauncher = New-ProcessRow 101 10 ($started.AddSeconds(40)) $exe
$hidden = [IntPtr]::Zero
$visible = [IntPtr]::new(501)

$owned = @(Select-CandidateProcessRows 101 $started $exe @($launcher, $child, $foreign, $wrongExe, $staleChild, $grandchild))
Assert-Condition ((($owned | ForEach-Object ProcessId) -join ',') -eq '101,102') 'only the exact launcher and live same-executable direct child are eligible'
Assert-Condition (Test-CandidateWindowEvidence $owned[0] 101 $started $visible 'microProject') 'the original launcher may own the actual window'
Assert-Condition (Test-CandidateWindowEvidence $owned[1] 102 ($child.CreationDate.AddTicks(1)) $visible 'microProject') 'the jpackage direct child can prove a real window despite timestamp rounding'
Assert-Condition (-not (Test-CandidateWindowEvidence $owned[0] 101 $started $hidden 'microProject')) 'the hidden launcher alone cannot prove a real window'
Assert-Condition (-not (Test-CandidateWindowEvidence $owned[1] 102 $child.CreationDate $visible 'Other')) 'a differently titled native window cannot pass'
Assert-Condition (-not (Test-CandidateWindowEvidence $owned[1] 103 $child.CreationDate $visible 'microProject')) 'a foreign observed PID with otherwise similar window is rejected'
Assert-Condition (-not (Test-CandidateWindowEvidence $owned[1] 102 ($child.CreationDate.AddSeconds(20)) $visible 'microProject')) 'an observed PID reused after enumeration cannot prove a window'
Assert-Condition (@(Select-CandidateProcessRows 101 $started $exe @($reusedLauncher, $child)).Count -eq 0) 'a reused original PID invalidates the entire lineage'
Assert-Condition (@(Select-CandidateProcessRows 101 $started $exe @($child)).Count -eq 0) 'a child with no current validated launcher cannot pass'
Assert-Condition (@(Select-CandidateProcessRows 101 $started $exe @()).Count -eq 0) 'absence of process evidence yields no owner'

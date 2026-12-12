param(
  [Parameter(Mandatory)][string] $OutputJar
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$source = Join-Path $PSScriptRoot 'legacy-mpo-probe\LegacyMpoProbe.java'
$output = [IO.Path]::GetFullPath($OutputJar)
$scratchRoot = if ($env:RUNNER_TEMP) { [IO.Path]::GetFullPath($env:RUNNER_TEMP) } else { [IO.Path]::GetFullPath($env:TEMP) }
$classes = [IO.Path]::GetFullPath((Join-Path $scratchRoot ('legacy-mpo-probe-' + [Guid]::NewGuid().ToString('N'))))
if (-not $classes.StartsWith($scratchRoot.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
  throw 'Probe build directory must be a child of runner temporary storage.'
}
New-Item -ItemType Directory -Path $classes | Out-Null
try {
  & javac --release 25 -d $classes $source
  if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE." }
  & javac --release 25 -cp $classes -d $classes (Join-Path $PSScriptRoot 'legacy-mpo-probe\LegacyMpoProbeTest.java')
  if ($LASTEXITCODE -ne 0) { throw "Probe test compilation failed with exit code $LASTEXITCODE." }
  & java '-Djava.awt.headless=true' -cp $classes LegacyMpoProbeTest
  if ($LASTEXITCODE -ne 0) { throw "Probe view-column regression failed with exit code $LASTEXITCODE." }
  $services = Join-Path $classes 'META-INF\services'
  New-Item -ItemType Directory -Path $services | Out-Null
  'LegacyMpoProbe' | Set-Content -LiteralPath (Join-Path $services 'javax.accessibility.AccessibilityProvider') -Encoding ascii
  $parent = Split-Path -Parent $output
  New-Item -ItemType Directory -Force -Path $parent | Out-Null
  & jar --create --file $output -C $classes .
  if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE." }
  Write-Output $output
} finally {
  $resolvedClasses = [IO.Path]::GetFullPath($classes)
  if (-not $resolvedClasses.StartsWith($scratchRoot.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Refusing to remove a probe build directory outside runner temporary storage.'
  }
  Remove-Item -LiteralPath $resolvedClasses -Recurse -Force
}

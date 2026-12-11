@echo off
setlocal EnableExtensions

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..") do set "PROJECT_ROOT=%%~fI"
set "GRADLEW=%PROJECT_ROOT%\gradlew.bat"
set "LAUNCHER=%PROJECT_ROOT%\modules\microproject_ui\build\install\microproject_ui\bin\microproject_ui.bat"

if not exist "%GRADLEW%" (
  echo ERROR: Gradle wrapper not found at "%GRADLEW%".
  exit /b 1
)

call :StopMicroProjectProcesses

pushd "%PROJECT_ROOT%"
call "%GRADLEW%" clean build installDist --console=plain
set "GRADLE_EXIT=%ERRORLEVEL%"
popd
if not "%GRADLE_EXIT%"=="0" exit /b %GRADLE_EXIT%

if not exist "%LAUNCHER%" (
  echo ERROR: Generated launcher not found at "%LAUNCHER%".
  exit /b 1
)

"%LAUNCHER%" %*
exit /b %ERRORLEVEL%

:StopMicroProjectProcesses
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$procs = Get-CimInstance Win32_Process -Filter \"Name = 'java.exe' OR Name = 'javaw.exe'\" | Where-Object { $_.CommandLine -match '(?i)microproject|projectlibre' };" ^
  "foreach ($proc in $procs) { Stop-Process -Id $proc.ProcessId -Force -ErrorAction SilentlyContinue }"
exit /b 0

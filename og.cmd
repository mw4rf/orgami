@echo off
rem Project commands on Windows, for what a build needs. The others are in og, a POSIX script: run it
rem with the shell of Git for Windows.
setlocal
set "root=%~dp0."
set "command=%~1"
if "%command%"=="check" goto check
if "%command%"=="test" goto test
if "%command%"=="format" goto format
if "%command%"=="run" goto run
if "%command%"=="package" goto package
echo Usage: og check ^| test [:module] ^| format ^| run [options without quotation marks]
echo        og package [link]
echo For the other commands, in Git Bash: ./og help
if "%command%"=="help" exit /b 0
if "%command%"=="" exit /b 0
exit /b 2

:check
call "%root%\gradlew.bat" -p "%root%" check
exit /b %errorlevel%

:test
if "%~2"=="" (set "task=test") else (set "task=%~2:test")
call "%root%\gradlew.bat" -p "%root%" "%task%"
exit /b %errorlevel%

:format
call "%root%\gradlew.bat" -p "%root%" spotlessApply
exit /b %errorlevel%

:package
if "%~2"=="" (set "task=packageArchive") else (set "task=packageLink")
if not "%~2"=="" if not "%~2"=="link" (
  echo og: expected: package or package link
  exit /b 2
)
call "%root%\gradlew.bat" -p "%root%" ":app:%task%"
exit /b %errorlevel%

:run
rem Not %%2 and the rest: cmd would divide an option at its sign of equality.
set "rest="
for /f "tokens=1,*" %%a in ("%*") do set "rest=%%b"
if "%rest%"=="" (
  call "%root%\gradlew.bat" -p "%root%" --quiet --console=plain :app:run
) else (
  call "%root%\gradlew.bat" -p "%root%" --quiet --console=plain :app:run "--args=%rest%"
)
exit /b %errorlevel%

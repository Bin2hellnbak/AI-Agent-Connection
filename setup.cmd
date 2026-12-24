@echo off
setlocal EnableExtensions DisableDelayedExpansion
rem Prefer standalone installations. Never store an AI app's versioned Node path.
set "NODE="
for %%F in ("%ProgramFiles%\nodejs\node.exe" "%LOCALAPPDATA%\Programs\nodejs\node.exe" "%LOCALAPPDATA%\Programs\MinecraftBuilderNode\node.exe") do (
  if not defined NODE if exist "%%~fF" (
    "%%~fF" -e "process.exit(Number(process.versions.node.split('.')[0])>=22?0:1)"
    if not errorlevel 1 set "NODE=%%~fF"
  )
)
if defined NODE goto run
set "ARCH=%PROCESSOR_ARCHITECTURE%"
if defined PROCESSOR_ARCHITEW6432 set "ARCH=%PROCESSOR_ARCHITEW6432%"
set "PLATFORM="
if /i "%ARCH%"=="AMD64" (
  set "PLATFORM=x64"
  set "DIGEST=48d1892809ac34d21aed7b21b3fbf6d6a4273b34a6637215e02f2d8fcefcb38e"
)
if /i "%ARCH%"=="ARM64" (
  set "PLATFORM=arm64"
  set "DIGEST=d195496fd982b3eb399836039a4e94a110c887aa500d33ac3e4c0a4f347de096"
)
if not defined PLATFORM (
  echo Requires a 64-bit installation of Node.js 22 or newer. 1>&2
  exit /b 1
)
set "BASE=%LOCALAPPDATA%\AI Agent Connection"
set "NODE=%BASE%\node-v24.24.0.exe"
if exist "%NODE%" goto verify
if not exist "%BASE%" mkdir "%BASE%"
if not exist "%BASE%" exit /b 1
set "TMPFILE=%BASE%\node-%RANDOM%-%RANDOM%.part"
echo Downloading a private copy of Node.js 24.24.0 from nodejs.org. 1>&2
"%SystemRoot%\System32\curl.exe" -q -fsS --max-time 180 --retry 2 "https://nodejs.org/dist/v24.24.0/win-%PLATFORM%/node.exe" -o "%TMPFILE%"
if errorlevel 1 goto failed
"%SystemRoot%\System32\certutil.exe" -hashfile "%TMPFILE%" SHA256 | "%SystemRoot%\System32\findstr.exe" /i /x "%DIGEST%" >nul
if errorlevel 1 goto failed
move /y "%TMPFILE%" "%NODE%" >nul
if errorlevel 1 goto failed
:verify
"%SystemRoot%\System32\certutil.exe" -hashfile "%NODE%" SHA256 | "%SystemRoot%\System32\findstr.exe" /i /x "%DIGEST%" >nul
if errorlevel 1 goto failed
:run
"%NODE%" "%~dp0setup.mjs" %*
exit /b %errorlevel%
:failed
echo Private Node download or verification failed. No unverified executable was launched. 1>&2
exit /b 1

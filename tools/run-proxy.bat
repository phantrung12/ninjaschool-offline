@echo off
setlocal
set ROOT=%~dp0..
set JAVA="C:\Program Files\Java\jdk-25.0.5.0.3\bin\java.exe"
if not exist %JAVA% set JAVA=java

if "%~2"=="" (
  echo Usage: run-proxy.bat ^<upstreamHost^> ^<upstreamPort^> [listenPort]
  echo Example: run-proxy.bat nj1.teamobi.com 14444 14444
  exit /b 1
)

set LISTEN_PORT=14444
if not "%~3"=="" set LISTEN_PORT=%~3

%JAVA% -cp "%ROOT%\build\classes" nso.proxy.RecordingProxy "%~1" "%~2" %LISTEN_PORT% "%ROOT%"

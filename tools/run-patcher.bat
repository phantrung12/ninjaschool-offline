@echo off
setlocal
set ROOT=%~dp0..
set JAVA="C:\Program Files\Java\jdk-25.0.5.0.3\bin\java.exe"
if not exist %JAVA% set JAVA=java

if "%~2"=="" (
  echo Usage: run-patcher.bat ^<input.jar^> ^<output.jar^> [host] [port] [serverName]
  exit /b 1
)

%JAVA% -cp "%ROOT%\build\classes" ClientPatcher %*

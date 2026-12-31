@echo off
setlocal
set ROOT=%~dp0..
set JAVA="C:\Program Files\Java\jdk-25.0.5.0.3\bin\java.exe"
if not exist %JAVA% set JAVA=java

set PORT=14444
if not "%~1"=="" set PORT=%~1

%JAVA% -cp "%ROOT%\build\classes" nso.server.OfflineServer %PORT% "%ROOT%"

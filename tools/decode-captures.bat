@echo off
setlocal
set ROOT=%~dp0..
set JAVA="C:\Program Files\Java\jdk-25.0.5.0.3\bin\java.exe"
if not exist %JAVA% set JAVA=java

%JAVA% -cp "%ROOT%\build\classes" nso.proxy.CatalogAndZoneDecoder "%ROOT%"

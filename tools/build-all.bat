@echo off
setlocal
set ROOT=%~dp0..
set JAVAC="C:\Program Files\Java\jdk-25.0.5.0.3\bin\javac.exe"
if not exist %JAVAC% set JAVAC=javac

if not exist "%ROOT%\build\classes" mkdir "%ROOT%\build\classes"
%JAVAC% -encoding UTF-8 -d "%ROOT%\build\classes" ^
  "%ROOT%\tools\client-patcher\src\ClientPatcher.java" ^
  "%ROOT%\shared\src\nso\protocol\Packet.java" ^
  "%ROOT%\shared\src\nso\protocol\XorCodec.java" ^
  "%ROOT%\shared\src\nso\protocol\JsonUtil.java" ^
  "%ROOT%\tools\recording-proxy\src\RecordingProxy.java" ^
  "%ROOT%\tools\recording-proxy\src\CatalogAndZoneDecoder.java" ^
  "%ROOT%\server\src\nso\server\ProgressionConfig.java" ^
  "%ROOT%\server\src\nso\server\ItemCatalog.java" ^
  "%ROOT%\server\src\nso\server\SkillCatalog.java" ^
  "%ROOT%\server\src\nso\server\QuestCatalog.java" ^
  "%ROOT%\server\src\nso\server\DropCatalog.java" ^
  "%ROOT%\server\src\nso\server\MapGenerator.java" ^
  "%ROOT%\server\src\nso\server\OfflineProfile.java" ^
  "%ROOT%\server\src\nso\server\ProfileRepository.java" ^
  "%ROOT%\server\src\nso\server\CatalogStore.java" ^
  "%ROOT%\server\src\nso\server\SpriteStore.java" ^
  "%ROOT%\server\src\nso\server\ZoneInstance.java" ^
  "%ROOT%\server\src\nso\server\GmCommandHandler.java" ^
  "%ROOT%\server\src\nso\server\ClientSession.java" ^
  "%ROOT%\server\src\nso\server\OfflineServer.java"
if errorlevel 1 exit /b 1
echo Build succeeded: %ROOT%\build\classes

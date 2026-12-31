@echo off
setlocal
cd /d "%~dp0"
if exist "%~dp0runtime\bin\javaw.exe" (
    start "" "%~dp0runtime\bin\javaw.exe" -jar "%~dp0NearDrop.jar"
) else (
    where javaw.exe >nul 2>nul
    if errorlevel 1 (
        echo NearDrop needs Java 17+ installed, or the portable Windows runtime.
        pause
        exit /b 1
    )
    start "" javaw.exe -jar "%~dp0NearDrop.jar"
)

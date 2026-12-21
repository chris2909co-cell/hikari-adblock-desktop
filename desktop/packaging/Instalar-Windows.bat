@echo off
setlocal enabledelayedexpansion
title Instalador de Hikari AdBlock Desktop (Windows)

echo ========================================================
echo      Hikari AdBlock Desktop v1.1.0 - Instalador
echo ========================================================
echo.

where java >nul 2>nul
if %errorlevel% neq 0 (
    echo [!] No se encontro Java instalado en tu laptop.
    echo     Descarga e instala Temurin JDK 21 desde:
    echo     https://adoptium.net/temurin/releases/?version=21
    echo.
    start "" "https://adoptium.net/temurin/releases/?version=21"
    pause
    exit /b 1
)

set "INSTALL_DIR=%LOCALAPPDATA%\HikariAdBlock"
if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%"

echo Copiando archivos a "%INSTALL_DIR%"...
copy /Y "%~dp0Hikari-AdBlock-Desktop-1.1.0.jar" "%INSTALL_DIR%\Hikari-AdBlock-Desktop.jar" >nul

> "%INSTALL_DIR%\HikariAdBlock.vbs" (
    echo Set WshShell = CreateObject^("WScript.Shell"^)
    echo WshShell.Run "javaw -jar """ ^& "%INSTALL_DIR%\Hikari-AdBlock-Desktop.jar" ^& """", 0, False
)

> "%INSTALL_DIR%\Ejecutar-Admin.bat" (
    echo @echo off
    echo powershell -Command "Start-Process javaw -ArgumentList '-jar','%INSTALL_DIR%\Hikari-AdBlock-Desktop.jar' -Verb RunAs"
)

echo Creando acceso directo en el Escritorio...
powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%USERPROFILE%\Desktop\Hikari AdBlock.lnk'); $s.TargetPath='wscript.exe'; $s.Arguments='\"%INSTALL_DIR%\HikariAdBlock.vbs\"'; $s.WorkingDirectory='%INSTALL_DIR%'; $s.Description='Hikari AdBlock Desktop'; $s.Save()"

echo Creando acceso directo en el Menu Inicio...
set "START_MENU=%APPDATA%\Microsoft\Windows\Start Menu\Programs"
powershell -NoProfile -Command "$s=(New-Object -COM WScript.Shell).CreateShortcut('%START_MENU%\Hikari AdBlock.lnk'); $s.TargetPath='wscript.exe'; $s.Arguments='\"%INSTALL_DIR%\HikariAdBlock.vbs\"'; $s.WorkingDirectory='%INSTALL_DIR%'; $s.Description='Hikari AdBlock Desktop'; $s.Save()"

echo.
echo [OK] Hikari AdBlock Desktop instalado correctamente.
echo     - Acceso directo creado en tu Escritorio y Menu Inicio.
echo     - Para activar el puerto DNS 53 automatico, ejecuta como Administrador:
echo       "%INSTALL_DIR%\Ejecutar-Admin.bat"
echo.
set /p LAUNCH="Deseas abrir Hikari AdBlock ahora? (S/N): "
if /I "%LAUNCH%"=="S" (
    start "" "%INSTALL_DIR%\Ejecutar-Admin.bat"
)
endlocal

@echo off
setlocal
cd /d "%~dp0"
if not defined MSYS2_ROOT set "MSYS2_ROOT=C:\msys64"
if not exist "%MSYS2_ROOT%\usr\bin\bash.exe" (
    echo Install MSYS2 or set MSYS2_ROOT to its installation directory. >&2
    exit /b 1
)
set "PATH=%MSYS2_ROOT%\usr\bin;%PATH%"
set "MSYS=winsymlinks:nativestrict"
"%MSYS2_ROOT%\usr\bin\bash.exe" scripts/windows.sh %*
exit /b %errorlevel%

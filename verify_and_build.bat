@echo off
setlocal EnableDelayedExpansion
cd /d "%~dp0"

:: ==============================================================================
:: verify_and_build.bat
:: Universal Safety Auditor, LF Converter, Syntax Checker & KernelSU ZIP Builder
:: Target: Poco X7 Pro (HyperOS DirtyFrag Temp-Root + KernelSU)
::
:: Usage:
::   1. Single module : verify_and_build.bat modules\poco-x7pro-optimizer
::   2. All modules   : verify_and_build.bat (or double-click in Explorer)
:: ==============================================================================

if not exist "modules" (
    mkdir "modules"
    echo [INFO] Created empty .\modules\ directory.
    echo Place your module folders inside .\modules\<module-name>\ and run again.
    exit /b 0
)

set "TOTAL_COUNT=0"
set "FAIL_COUNT=0"

if "%~1"=="" (
    echo ======================================================================
    echo  Scanning all KernelSU modules inside .\modules\ ...
    echo ======================================================================
    for /d %%D in ("modules\*") do (
        set /a TOTAL_COUNT+=1
        call :verify_and_package "%%~fD" "%%~nxD"
        if errorlevel 1 set /a FAIL_COUNT+=1
    )
    if !TOTAL_COUNT! equ 0 (
        echo [WARN] No module folders found inside .\modules\ yet.
        exit /b 0
    )
) else (
    if not exist "%~f1" (
        echo [ERROR] Specified module folder does not exist: "%~1"
        exit /b 1
    )
    set /a TOTAL_COUNT=1
    call :verify_and_package "%~f1" "%~nx1"
    if errorlevel 1 set /a FAIL_COUNT+=1
)

echo ======================================================================
if !FAIL_COUNT! gtr 0 (
    echo  BUILD FAILED: !FAIL_COUNT! of !TOTAL_COUNT! module^(s^) failed audit!
    echo ======================================================================
    exit /b 1
) else (
    echo  ALL PASSED: !TOTAL_COUNT! module^(s^) verified and packaged in .\dist\
    echo ======================================================================
    exit /b 0
)

:: ==============================================================================
:: SUBROUTINE: :verify_and_package "<FullModulePath>" "<ModuleFolderName>"
:: ==============================================================================
:verify_and_package
set "MOD_PATH=%~1"
set "MOD_NAME=%~2"

echo.
echo ----------------------------------------------------------------------
echo  [*] Auditing Module: %MOD_NAME%
echo      Path: %MOD_PATH%
echo ----------------------------------------------------------------------

:: STEP 1: Detect module mode (RAM-only vs NoMount systemless-mount)
set "HAS_MOUNTS=0"
set "MOUNT_DIRS="
for %%P in (system vendor product system_ext odm) do (
    if exist "%MOD_PATH%\%%P" (
        set "HAS_MOUNTS=1"
        set "MOUNT_DIRS=!MOUNT_DIRS! %%P"
    )
)

:: STEP 2: Check required KernelSU files dynamically
if not exist "%MOD_PATH%\module.prop" (
    echo   [FAIL] Missing mandatory file: module.prop
    exit /b 1
)
if "!HAS_MOUNTS!"=="0" (
    if not exist "%MOD_PATH%\system.prop" (
        for %%R in (service.sh action.sh) do (
            if not exist "%MOD_PATH%\%%R" (
                echo   [FAIL] Missing mandatory file for RAM-only module: %%R
                exit /b 1
            )
        )
    )
)

:: STEP 3: Enforce skip_mount for RAM-only modules, or clear it for NoMount modules
if "!HAS_MOUNTS!"=="1" (
    echo   [INFO] Systemless mount tree detected ^(NoMount mode^):!MOUNT_DIRS!
    if exist "%MOD_PATH%\skip_mount" (
        del /f /q "%MOD_PATH%\skip_mount" >nul 2>&1
        echo   [INFO] Removed skip_mount so NoMount can redirect mount tree
    ) else (
        echo   [OK] NoMount mode active ^(skip_mount absent^)
    )
) else (
    type nul > "%MOD_PATH%\skip_mount"
    echo   [OK] Enforced 0-byte skip_mount marker ^(RAM-only mode^)
)

:: STEP 4: PowerShell Deep Audit (Safety Patterns + Bashisms + UTF8-No-BOM + LF) + Android ZIP
if not exist "%~dp0dist" mkdir "%~dp0dist"
set "OUT_ZIP=%~dp0dist\%MOD_NAME%.zip"

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build_module.ps1" -modPath "%MOD_PATH%" -outZip "%OUT_ZIP%"
if errorlevel 1 exit /b 1

:: STEP 5: Run POSIX 'sh -n' syntax check recursively if Git Bash / BusyBox / WSL sh is available
where sh >nul 2>&1
if %errorlevel% neq 0 (
    if exist "%ProgramFiles%\Git\bin\sh.exe" set "PATH=%ProgramFiles%\Git\bin;!PATH!"
    if exist "%ProgramFiles(x86)%\Git\bin\sh.exe" set "PATH=%ProgramFiles(x86)%\Git\bin;!PATH!"
    if exist "%LOCALAPPDATA%\Programs\Git\bin\sh.exe" set "PATH=%LOCALAPPDATA%\Programs\Git\bin;!PATH!"
)
where sh >nul 2>&1
if %errorlevel% equ 0 (
    for /r "%MOD_PATH%" %%S in (*.sh) do (
        if exist "%%~fS" (
            sh -n "%%~fS" 2>nul
            if errorlevel 1 (
                echo   [FAIL - SYNTAX] POSIX 'sh -n' check failed in %%~nxS
                sh -n "%%~fS"
                exit /b 1
            ) else (
                echo   [OK] POSIX sh -n syntax verified: %%~nxS
            )
        )
    )
) else (
    echo   [INFO] 'sh' not in Windows PATH ^(skipped sh -n check; PowerShell audit passed^).
)

echo   [SUCCESS] Module "%MOD_NAME%" is 100%% verified and ready in .\dist\%MOD_NAME%.zip
exit /b 0

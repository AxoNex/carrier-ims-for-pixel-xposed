@echo off
chcp 65001 >nul
setlocal DisableDelayedExpansion

rem ---------------------------------------------------------------------------
rem Carrier IMS for Pixel (xposed) - local signing key bootstrap for Windows.
rem
rem Generates the four GitHub Actions secrets and writes them to secrets.txt.
rem The passphrase is asked twice, hidden, and is never printed. The keystore
rem content is only written to secrets.txt, never to the console.
rem
rem Usage:
rem   scripts\init-signing-keys.cmd [--alias NAME] [--validity DAYS] [--out DIR]
rem
rem CARRIER_STORE_PASS can be pre-set in the environment to skip the prompts.
rem Allowed passphrase characters: A-Z a-z 0-9 ! @ # $ ^ & * _ - + = ? . / ~
rem ---------------------------------------------------------------------------

set "ALIAS=axonex"
set "VALIDITY=10000"
set "OUTDIR=%~dp0..\.work\signing"

goto parse_args

:parse_args
if "%~1"=="" goto check_env
if /i "%~1"=="--alias" goto arg_alias
if /i "%~1"=="--validity" goto arg_validity
if /i "%~1"=="--out" goto arg_out
if /i "%~1"=="-h" goto usage
if /i "%~1"=="--help" goto usage
echo [error] unknown argument: %~1
goto usage

:arg_alias
shift
set "ALIAS=%~1"
shift
goto parse_args

:arg_validity
shift
set "VALIDITY=%~1"
shift
goto parse_args

:arg_out
shift
set "OUTDIR=%~1"
shift
goto parse_args

:usage
echo usage: %~nx0 [--alias NAME] [--validity DAYS] [--out DIR]
exit /b 2

:check_env
where keytool >nul 2>nul
if errorlevel 1 (
    echo [error] keytool not found. Install a JDK 17+ and put JAVA_HOME\bin on PATH.
    exit /b 1
)
where powershell >nul 2>nul
if errorlevel 1 (
    echo [error] Windows PowerShell is required.
    exit /b 1
)

if not exist "%OUTDIR%" mkdir "%OUTDIR%" >nul 2>nul
if not exist "%OUTDIR%" (
    echo [error] cannot create "%OUTDIR%"
    exit /b 1
)

if not defined CARRIER_STORE_PASS goto ask_pass
powershell -NoProfile -ExecutionPolicy Bypass -Command "if ($env:CARRIER_STORE_PASS -notmatch '^[A-Za-z0-9!@#$^&*_\-+=?./~]{6,64}$') { Write-Error 'CARRIER_STORE_PASS does not match the allowed charset'; exit 3 }"
if errorlevel 1 exit /b 1
goto have_pass

:ask_pass
echo.
echo The passphrase is asked twice and never shown.
powershell -NoProfile -ExecutionPolicy Bypass -Command "Write-Host 'Allowed characters: A-Z a-z 0-9 ! @ # $ ^ & * _ - + = ? . / ~ (6 to 64).'"
echo.
call :read_pass
if errorlevel 1 exit /b 1
set "CARRIER_CONFIRM_VALUE=%CARRIER_STORE_PASS%"
call :read_confirm
if errorlevel 1 exit /b 1
if not "%CARRIER_CONFIRM_VALUE%"=="%CARRIER_STORE_PASS%" (
    echo [error] the two passphrases do not match
    exit /b 1
)

:have_pass
set "CARRIER_KEY_PASS=%CARRIER_STORE_PASS%"
set "KEYSTORE=%OUTDIR%\release.keystore"

if exist "%KEYSTORE%" (
    echo [error] "%KEYSTORE%" already exists; move it away or pass --out DIR
    exit /b 1
)

echo.
echo Generating a 4096-bit RSA key in "%KEYSTORE%" ...
keytool -J-Duser.language=en -J-Duser.country=US -genkeypair -noprompt -keystore "%KEYSTORE%" -storetype PKCS12 -alias "%ALIAS%" -keyalg RSA -keysize 4096 -validity "%VALIDITY%" -dname "CN=AxoNex, OU=Carrier IMS for Pixel, O=AxoNex, L=Unknown, ST=Unknown, C=CN" -storepass:env CARRIER_STORE_PASS -keypass:env CARRIER_KEY_PASS
if errorlevel 1 (
    echo [error] keytool failed
    exit /b 1
)

set "SECRETS_FILE=%OUTDIR%\secrets.txt"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$b64=[Convert]::ToBase64String([IO.File]::ReadAllBytes($env:KEYSTORE)); $lines=@('# Carrier IMS for Pixel (xposed) - GitHub Actions secrets','# Paste each value into Settings - Secrets and variables - Actions.','# Delete this file as soon as the secrets are stored.','',('ANDROID_KEYSTORE_BASE64=' + $b64),('ANDROID_KEYSTORE_PASSWORD=' + $env:CARRIER_STORE_PASS),('ANDROID_KEY_PASSWORD=' + $env:CARRIER_KEY_PASS),('ANDROID_KEY_ALIAS=' + $env:ALIAS)); [IO.File]::WriteAllLines($env:SECRETS_FILE, $lines, (New-Object Text.UTF8Encoding($false)))"
if errorlevel 1 (
    echo [error] could not write "%SECRETS_FILE%"
    exit /b 1
)

echo.
echo Certificate fingerprint:
keytool -J-Duser.language=en -J-Duser.country=US -list -v -keystore "%KEYSTORE%" -storepass:env CARRIER_STORE_PASS -alias "%ALIAS%" 2>nul | findstr /c:"SHA256:"

echo.
echo [ok] keystore: %KEYSTORE%
echo [ok] secrets : %SECRETS_FILE%
echo.
echo Next steps:
echo   1. store the four values from secrets.txt as GitHub Actions secrets
echo   2. back up release.keystore to a password manager
echo   3. delete secrets.txt
exit /b 0

rem ---------------------------------------------------------------------------
rem :read_pass    hidden prompt, validates the charset, sets CARRIER_STORE_PASS
rem :read_confirm hidden prompt, compares the value with CARRIER_CONFIRM_VALUE
rem ---------------------------------------------------------------------------
:read_pass
powershell -NoProfile -ExecutionPolicy Bypass -Command "$s=Read-Host -AsSecureString 'Enter the keystore passphrase';$b=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($s);try{$p=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($b)}finally{[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b)};if($p -notmatch '^[A-Za-z0-9!@#$^&*_\-+=?./~]{6,64}$'){Write-Error 'passphrase must be 6-64 characters from the allowed set';exit 3};[IO.File]::WriteAllText((Join-Path $env:TEMP 'carrier_ims_pass.tmp'),$p,(New-Object Text.UTF8Encoding($false)))"
if errorlevel 1 exit /b 1
set "CARRIER_STORE_PASS="
set /p CARRIER_STORE_PASS=<"%TEMP%\carrier_ims_pass.tmp"
del /q "%TEMP%\carrier_ims_pass.tmp" >nul 2>nul
exit /b 0

:read_confirm
powershell -NoProfile -ExecutionPolicy Bypass -Command "$s=Read-Host -AsSecureString 'Repeat the keystore passphrase';$b=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($s);try{$p=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($b)}finally{[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b)};[IO.File]::WriteAllText((Join-Path $env:TEMP 'carrier_ims_confirm.tmp'),$p,(New-Object Text.UTF8Encoding($false)))"
if errorlevel 1 exit /b 1
set "CARRIER_CONFIRM_TMP="
set /p CARRIER_CONFIRM_TMP=<"%TEMP%\carrier_ims_confirm.tmp"
del /q "%TEMP%\carrier_ims_confirm.tmp" >nul 2>nul
if not "%CARRIER_CONFIRM_TMP%"=="%CARRIER_CONFIRM_VALUE%" (
    echo [error] the two passphrases do not match
    exit /b 1
)
exit /b 0

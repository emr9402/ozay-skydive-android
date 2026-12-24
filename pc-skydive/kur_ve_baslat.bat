@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion
cd /d "%~dp0"

title Ozay Skydive - Windows PC

echo ==================================================
echo   Ozay Skydive Windows PC Baslatici
echo ==================================================
echo.

set "PYTHON_CMD="
where python >nul 2>nul
if %errorlevel%==0 (
    set "PYTHON_CMD=python"
) else (
    where py >nul 2>nul
    if %errorlevel%==0 (
        set "PYTHON_CMD=py -3"
    )
)

if "%PYTHON_CMD%"=="" (
    echo [HATA] Python 3 bulunamadi!
    echo Lutfen https://www.python.org/downloads/ adresinden Python 3.10+ indirip
    echo kurulum sirasinda "Add Python to PATH" secenegini isaretleyin.
    echo.
    pause
    exit /b 1
)

if not exist ".venv\Scripts\python.exe" (
    echo [1/3] Sanal ortam ^(.venv^) olusturuluyor...
    %PYTHON_CMD% -m venv .venv
    if errorlevel 1 (
        echo [HATA] Sanal ortam olusturulamadi.
        pause
        exit /b 1
    )
)

echo [2/3] Gerekli paketler kontrol ediliyor / kuruluyor...
".venv\Scripts\python.exe" -m pip install --disable-pip-version-check -r requirements.txt
if errorlevel 1 (
    echo.
    echo [HATA] Paket kurulumu sirasinda bir sorun olustu.
    echo Internet baglantinizi kontrol edip bu dosyayi yeniden calistirin.
    pause
    exit /b 1
)

echo [3/3] Ozay Skydive baslatiliyor...
echo   Kisayollar: Ctrl+Space ^(Ac/Gizle^) ^| Ctrl+D ^(Ses/Yazi^) ^| Cift Esc ^(Acil Durdur^)
echo.
".venv\Scripts\python.exe" ozay_skydive_pc.py %*
set "EXIT_CODE=%errorlevel%"

if not "%EXIT_CODE%"=="0" (
    echo.
    echo [UYARI] Ozay Skydive hata kodu ile kapandi: %EXIT_CODE%
    pause
)

exit /b %EXIT_CODE%

@echo off
rem Opens Docker Desktop if needed, starts the database, then runs the app.
rem "start.cmd demo" opens made-up clients and invoices instead. Your own data stays as it is.
setlocal
cd /d "%~dp0"

set "BUSY="
for /f "tokens=5" %%p in ('netstat -ano -p TCP ^| findstr /r /c:":8080 .*LISTENING"') do set "BUSY=%%p"
if defined BUSY (
    echo Something already uses port 8080. Most likely this app still runs in another window.
    echo Press Ctrl+C in that window, or stop it with: taskkill /pid %BUSY% /f
    echo It is this program:
    tasklist /fi "PID eq %BUSY%"
    echo Then run this again.
    exit /b 1
)

set "DOCKER_HOME=%LOCALAPPDATA%\Programs\DockerDesktop"
if not exist "%DOCKER_HOME%\Docker Desktop.exe" set "DOCKER_HOME=%ProgramFiles%\Docker\Docker"
where docker >nul 2>nul || set "PATH=%DOCKER_HOME%\resources\bin;%PATH%"

docker info >nul 2>nul && goto ready
if not exist "%DOCKER_HOME%\Docker Desktop.exe" (
    echo Docker Desktop was not found. Open it yourself, then run this again.
    exit /b 1
)
echo Opening Docker Desktop. This can take a minute or two...
start "" "%DOCKER_HOME%\Docker Desktop.exe"
for /l %%i in (1,1,60) do (
    timeout /t 5 /nobreak >nul
    docker info >nul 2>nul && goto ready
)
echo Docker did not start within 5 minutes. Check the Docker Desktop window.
exit /b 1

:ready
echo Docker is running. Starting the database...
docker compose up -d --wait
if errorlevel 1 (
    echo The database did not start. The message above says why.
    exit /b 1
)
if /i not "%~1"=="demo" goto run

echo Loading the made-up data...
docker compose exec -T postgres psql -q -U invoices -d postgres -c "DROP DATABASE IF EXISTS invoices_demo WITH (FORCE)" -c "CREATE DATABASE invoices_demo"
if errorlevel 1 exit /b 1
docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U invoices -d invoices_demo < samples\demo\demo.sql >nul
if errorlevel 1 (
    echo The made-up data could not be loaded. The message above says why.
    exit /b 1
)
robocopy samples\demo\files data\demo-files /mir >nul
if errorlevel 8 (
    echo The made-up PDFs could not be copied.
    exit /b 1
)
set "DB_URL=jdbc:postgresql://localhost:5433/invoices_demo"
set "STORAGE_DIR=data/demo-files"

:run
echo Starting the app. Open http://localhost:8080 when you see "Started InvoiceProcessorApplication".
call mvnw.cmd spring-boot:run

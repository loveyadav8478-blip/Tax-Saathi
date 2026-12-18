@echo off
rem Compares the models on your labelled invoices. Ollama must be running.
rem Usage: benchmark FOLDER [--models phi4-mini,granite4.2:3b] [--prompts v1,v2]
setlocal
call "%~dp0mvnw.cmd" -q -f "%~dp0pom.xml" -DskipTests package
if errorlevel 1 exit /b 1
set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Dloader.main=com.localinvoice.evaluation.Benchmark -cp "%~dp0target\invoice-processor-0.1.0-SNAPSHOT.jar" org.springframework.boot.loader.launch.PropertiesLauncher %*
exit /b %errorlevel%

@echo off
rem Opens each PDF without a finished label and asks for its values. Usage: fill-labels FOLDER [NAME]
setlocal
call "%~dp0mvnw.cmd" -q -f "%~dp0pom.xml" -DskipTests package
if errorlevel 1 exit /b 1
set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Dloader.main=com.localinvoice.evaluation.LabelForm -cp "%~dp0target\invoice-processor-0.1.0-SNAPSHOT.jar" org.springframework.boot.loader.launch.PropertiesLauncher %*
exit /b %errorlevel%

@echo off
cd /d "%~dp0"
if exist ".runtime\jdk\bin\java.exe" set "JAVA_HOME=%CD%\.runtime\jdk"
"%JAVA_HOME%\bin\java.exe" -Djava.io.tmpdir="%CD%\.runtime" -cp target\classes book.Main %*
exit /b %errorlevel%

@echo off
setlocal

set APP_HOME=%~dp0
if defined JAVA_HOME (
  set JAVACMD=%JAVA_HOME%\bin\java.exe
) else (
  set JAVACMD=java.exe
)

if not exist "%JAVACMD%" (
  echo ERROR: Java executable not found: %JAVACMD% 1>&2
  exit /b 1
)

"%JAVACMD%" -classpath "%APP_HOME%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
endlocal

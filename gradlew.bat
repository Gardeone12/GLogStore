@echo off
setlocal

rem The Windows Java launcher can lose characters outside the system code page.
rem Keep the classpath relative at the project root without changing the caller's directory.
set "APP_HOME=%~dp0"
if /i "%CD%\"=="%APP_HOME%" set "APP_HOME=.\"
set "CLASSPATH=%APP_HOME%gradle\wrapper\gradle-wrapper.jar"

java -Dorg.gradle.appname=gradlew -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*
set GLOG_GRADLE_EXIT_CODE=%ERRORLEVEL%

endlocal & exit /b %GLOG_GRADLE_EXIT_CODE%

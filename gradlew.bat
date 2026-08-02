@echo off
setlocal

set APP_HOME=%~dp0
set CLASSPATH=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar

java -Dorg.gradle.appname=gradlew -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*
set GARDE_GRADLE_EXIT_CODE=%ERRORLEVEL%

endlocal & exit /b %GARDE_GRADLE_EXIT_CODE%

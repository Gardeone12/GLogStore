@echo off
setlocal

set APP_HOME=%~dp0
set CLASSPATH=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar

java -Dorg.gradle.appname=gradlew -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*
set GLOG_GRADLE_EXIT_CODE=%ERRORLEVEL%

endlocal & exit /b %GLOG_GRADLE_EXIT_CODE%

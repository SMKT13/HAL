@echo off
rem Compatibility entry point. The only Android Gradle project is android/.
setlocal
pushd "%~dp0android" || exit /b 1
call gradlew.bat %*
set "HAL_EXIT=%ERRORLEVEL%"
popd
exit /b %HAL_EXIT%

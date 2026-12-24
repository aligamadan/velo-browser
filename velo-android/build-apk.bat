@echo off
title Build Velo Browser Android APK
echo Building Velo Browser APK (Android 7.0+ / API 24+)...
if defined JAVA_HOME (echo JAVA_HOME=%JAVA_HOME%) else (echo ERROR: JAVA_HOME not set! & pause & exit /b 1)
if defined ANDROID_HOME (echo ANDROID_HOME=%ANDROID_HOME%) else (echo ERROR: ANDROID_HOME not set! & pause & exit /b 1)
call gradle assembleRelease --no-daemon
if %ERRORLEVEL% NEQ 0 (
    echo Build failed!
    pause
    exit /b 1
)
echo.
echo Done! APK is at:
echo   %~dp0app\build\outputs\apk\release\app-release.apk
pause

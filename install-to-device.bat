@echo off
setlocal
rem set ANDROID_SERIAL=<device-serial>
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
set APK=%~dp0dist\wjbili-0.2.0-release.apk
set PKG=com.RobinNotBad.BiliClient
set ACT=%PKG%/com.RobinNotBad.BiliClient.activity.SplashActivity

echo ==========================================================
echo  wjbili 0.2.0 - install and verify on Android 设备
echo  Plug in the USB cable and allow USB debugging, then wait.
echo ==========================================================
"%ADB%" wait-for-device
"%ADB%" devices -l

echo.
echo === Installing ===
"%ADB%" install -r "%APK%"
echo.
echo === Installed version ===
"%ADB%" shell dumpsys package %PKG% | findstr /C:"versionName" /C:"versionCode"

"%ADB%" logcat -c
echo.
echo === Launching ===
"%ADB%" shell am start -W -n %ACT%

echo.
echo === API channel (expect: app-api android_hd / dfca71928277209b) ===
"%ADB%" logcat -d -s wjbili-api

echo.
echo === Memory (TOTAL PSS) ===
"%ADB%" shell dumpsys meminfo %PKG% | findstr /C:"TOTAL"

echo.
echo === Screenshot ===
"%ADB%" shell screencap -p /sdcard/wjbili_v2_main.png
"%ADB%" pull /sdcard/wjbili_v2_main.png "%~dp0dist\wjbili_v2_main.png"

echo.
echo Done. Screenshot saved to dist\wjbili_v2_main.png
pause

@echo off
setlocal
rem set ANDROID_SERIAL=<device-serial>
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
set APK=%~dp0dist\wjbili-0.4.0-release.apk
set PKG=com.RobinNotBad.BiliClient
set ACT=%PKG%/com.RobinNotBad.BiliClient.activity.SplashActivity
set LOTTERY=%PKG%/com.RobinNotBad.BiliClient.activity.LotteryActivity

echo ==========================================================
echo  wjbili 0.4.0 - install and verify on Android 设备
echo  Plug in the USB cable and allow USB debugging, then wait.
echo ==========================================================
"%ADB%" wait-for-device
"%ADB%" devices -l

echo.
echo === Installing ===
"%ADB%" install -r "%APK%"
"%ADB%" shell dumpsys package %PKG% | findstr /C:"versionName" /C:"versionCode"

"%ADB%" logcat -c
echo.
echo === Cold start (1st launch) ===
"%ADB%" shell am force-stop %PKG%
"%ADB%" shell am start -W -n %ACT%
timeout /t 4 /nobreak >nul
"%ADB%" shell dumpsys window | findstr /C:"mCurrentFocus"

echo.
echo === REGRESSION: re-launch from desktop WITHOUT killing process ===
echo     (0.3.0 got stuck on the welcome screen here)
"%ADB%" shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n %ACT%
timeout /t 4 /nobreak >nul
"%ADB%" shell dumpsys window | findstr /C:"mCurrentFocus"
echo     ^>^> EXPECTED: RecommendActivity or MenuActivity, NOT SplashActivity

echo.
echo === NEW: lottery dynamic feed ===
"%ADB%" shell am start -W -n %LOTTERY%
timeout /t 8 /nobreak >nul
"%ADB%" shell dumpsys window | findstr /C:"mCurrentFocus"
echo     ^>^> EXPECTED: LotteryActivity
"%ADB%" logcat -d -s wjbili-lottery
"%ADB%" shell screencap -p /sdcard/wjbili_v40_lottery.png
"%ADB%" pull /sdcard/wjbili_v40_lottery.png "%~dp0dist\wjbili_v40_lottery.png"

echo.
echo === bilimiao android_hd channel ===
"%ADB%" logcat -d -s wjbili-api

echo.
echo === Background task failures / HTML responses ===
"%ADB%" logcat -d -s wjbili-pool
"%ADB%" logcat -d -v brief | findstr /C:"HTML" /C:"No value for durl" /C:"FATAL EXCEPTION" /C:"OutOfMemoryError" /C:"ANR in"

echo.
echo === Memory (TOTAL PSS) ===
"%ADB%" shell dumpsys meminfo %PKG% | findstr /C:"TOTAL"

echo.
echo === Screenshot (main) ===
"%ADB%" shell screencap -p /sdcard/wjbili_v40_main.png
"%ADB%" pull /sdcard/wjbili_v40_main.png "%~dp0dist\wjbili_v40_main.png"

echo.
echo Done. Screenshots: dist\wjbili_v40_main.png / wjbili_v40_lottery.png
pause

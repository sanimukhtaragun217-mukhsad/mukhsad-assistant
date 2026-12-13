#!/bin/bash
# Installs the APK on an emulator, starts it, and fails if it cannot run
APK=apk/app-debug.apk
BT=$(ls -d $ANDROID_HOME/build-tools/* | tail -1)
$BT/apksigner verify --verbose --min-sdk-version 26 $APK || exit 1
$BT/zipalign -c -v 4 $APK > /dev/null && echo "ALIGN ok" || echo "ALIGN bad"
adb install -g $APK || exit 1
adb logcat -c
adb shell am start -W -n com.mukhsad.assistant/.MainActivity
sleep 40
echo "---- APP LOG ----"
adb logcat -d | grep -E "FATAL|AndroidRuntime|VoskAPI|mukhsad" | head -60
if adb logcat -d | grep -q "FATAL EXCEPTION"; then echo "APP CRASHED"; exit 1; fi
adb shell pidof com.mukhsad.assistant && echo "APP IS RUNNING"

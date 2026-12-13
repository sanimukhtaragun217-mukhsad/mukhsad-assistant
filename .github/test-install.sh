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
echo "---- CRASH LOG ----"
adb logcat -d -b crash | head -60
adb logcat -d | grep -E "Fatal signal|has died|Force finishing|lowmemorykiller|UnsatisfiedLink|>>> com.mukhsad|Model is loaded|Process com.mukhsad" | head -30
if adb shell pidof com.mukhsad.assistant; then echo "APP IS RUNNING"; else echo "APP NOT RUNNING"; exit 1; fi

P=vn.truongsinh.baohanh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb root; sleep 5
adb shell pm grant $P android.permission.CAMERA
adb logcat -c
adb shell am start -W -n $P/com.journeyapps.barcodescanner.CaptureActivity > start.txt 2>&1
sleep 15
adb logcat -d > log.txt
{ cat start.txt; echo "PID=$(adb shell pidof $P)"; grep -A25 "FATAL EXCEPTION" log.txt | cut -c32- | head -30; adb shell dumpsys activity activities | grep -m3 -i resumed; } > out.txt
echo "::notice title=scan::$(sed 's/%/%25/g' out.txt | awk '{printf "%s%%0A",$0}')"

P=vn.truongsinh.baohanh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n $P/.MainActivity >/dev/null
sleep 25
adb logcat -d > log.txt
{ echo start; grep -E "CONSOLE.*(T |Uncaught)" log.txt | cut -c32-300; adb shell ls -l /sdcard/Download/; echo "CONTENT=$(adb shell 'cat /sdcard/Download/S-BaoHanh*')"; grep -A12 "FATAL EXCEPTION" log.txt | cut -c32- | head -15; } > out.txt
echo "::notice title=scan::$(sed 's/%/%25/g' out.txt | awk '{printf "%s%%0A",$0}')"

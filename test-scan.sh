P=vn.truongsinh.baohanh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb root; sleep 5
adb shell pm grant $P android.permission.CAMERA
adb logcat -c
adb shell am start -W -n $P/.MainActivity >/dev/null
sleep 25
top() { adb shell dumpsys activity activities | grep -m1 topResumedActivity | sed 's/.*u0 //'; }
{ echo "AFTER_PDF $(top)"; } > out.txt
adb shell input keyevent 4; sleep 3
echo "BACK $(top)" >> out.txt
adb shell am start -W -n $P/.PortraitScanActivity >/dev/null
sleep 12
echo "SCAN $(top)" >> out.txt
adb shell dumpsys input | grep -m2 -i -E "SurfaceOrientation|orientation=" >> out.txt
adb shell dumpsys window displays | grep -m2 -E "cur=|mCurrentRotation|mRotation" >> out.txt
adb logcat -d > log.txt
grep -E "CONSOLE.*T " log.txt | cut -c32-200 >> out.txt
grep -E "Uncaught" log.txt | cut -c32-300 | head -5 >> out.txt
grep -A15 "FATAL EXCEPTION" log.txt | cut -c32- | head -20 >> out.txt
echo "::notice title=scan::$(sed 's/%/%25/g' out.txt | awk '{printf "%s%%0A",$0}')"

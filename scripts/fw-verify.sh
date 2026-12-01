#!/usr/bin/env bash
# Unattended widget/theme verification: wait for the shared tree to compile, then build, install,
# restart and capture. Idempotent via a marker; safe to re-run.
set -u
cd "$(dirname "$0")/.."
[ -f .superpowers/fw_done ] && { echo done; exit 0; }
for i in 1 2 3; do
  bash .agents/gradle opencode :app:compileReleaseKotlin --console=plain > .superpowers/fw_compile.log 2>&1
  grep -q "BUILD SUCCESSFUL" .superpowers/fw_compile.log && break
  [ "$i" -lt 3 ] && sleep 90
done
grep -q "BUILD SUCCESSFUL" .superpowers/fw_compile.log || { echo "tree still broken:"; grep "e: file" .superpowers/fw_compile.log | head -4; exit 1; }
bash .agents/gradle opencode :app:assembleDebug --console=plain > .superpowers/fw_assemble.log 2>&1
grep -q "BUILD SUCCESSFUL" .superpowers/fw_assemble.log || { echo "assemble failed:"; tail -4 .superpowers/fw_assemble.log; exit 1; }
ADB=".android-sdk/platform-tools/adb.exe"
"$ADB" -s 192.168.8.242:5555 install -r app/build/outputs/apk/debug/CartelTV-debug.apk > .superpowers/fw_install.log 2>&1
grep -q "Success" .superpowers/fw_install.log || { echo "install failed:"; tail -2 .superpowers/fw_install.log; exit 1; }
"$ADB" -s 192.168.8.242:5555 shell am force-stop com.carteltv.tv
sleep 2
"$ADB" -s 192.168.8.242:5555 shell am start -n com.carteltv.tv/.MainActivity
sleep 10
"$ADB" -s 192.168.8.242:5555 exec-out screencap -p > v3_idle.png
"$ADB" -s 192.168.8.242:5555 shell input keyevent KEYCODE_DPAD_DOWN
sleep 2
"$ADB" -s 192.168.8.242:5555 exec-out screencap -p > v3_browse.png
bash .agents/shrink v3_idle.png v3_idle_small.png
bash .agents/shrink v3_browse.png v3_browse_small.png
touch .superpowers/fw_done
echo captured

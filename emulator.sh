#!/usr/bin/env bash
# Spustí emulátor s Androidem dané verze a v něm zkoušku: emulator.sh 34 zkouska.sh
set -euo pipefail
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
O="system-images;android-$1;google_apis;x86_64"
sdkmanager emulator "$O" > /dev/null
echo no | avdmanager create avd -n t -k "$O" -d pixel_6 > /dev/null
(emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 > emulator.txt 2>&1 &)
nabehl(){ [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
for i in $(seq 90); do nabehl && break; sleep 3; done
tail -5 emulator.txt; nabehl; sleep 8
for i in $(seq 40); do adb shell ping -c1 -W2 lukas-riha.github.io 2>/dev/null | grep -q "^PING .*(" && echo "internet jde" && break; [ $((i%10)) = 0 ] && adb shell svc wifi disable && sleep 2 && adb shell svc wifi enable; sleep 2; done
# Emulátor se občas sám restartuje; aplikace za to nemůže, zkouška se pak pustí znovu. Jiné selhání se neopakuje.
beh(){ echo "$(adb shell cat /proc/sys/kernel/random/boot_id | tr -d '\r') $(adb shell pidof system_server | tr -d '\r')"; }
# proč aplikace během zkoušky skončila, i když nakonec projde
mkdir -p snimky; (while :; do adb logcat -b events -b system -v time 2>/dev/null | grep --line-buffered -E "(am_kill|am_proc_died|am_crash|am_anr|am_low_memory|Killing|force.?stop).*(cz.brno.navigace|com.google.android.gms|webview)" >> snimky/konce.log || true; sleep 2; done) &
trap 'set +e; kill $! 2>/dev/null; echo "--- konce procesů"; grep -B3 -A1 "cz.brno.navigace" snimky/konce.log | cut -c1-260 | head -40; adb shell dumpsys activity exit-info cz.brno.navigace | grep -E "timestamp|reason=" | cut -c1-200 | head -12' EXIT
gms(){ { grep "Killing .*cz.brno.navigace.*in dying proc com.google.android.gms" snimky/konce.log 2>/dev/null || true; } | sort -u | wc -l; }   # po odpojení se záznam vypíše znovu
for pokus in 1 2 3; do
  P=$(beh); G=$(gms); V=0; bash "$2" || V=$?
  [ $V = 0 ] && exit 0
  if [ $V = 75 ]; then echo "GPS EMULÁTORU UVÁZLA, znovu po restartu"; adb reboot; sleep 15
  elif [ "$(gms)" != "$G" ]; then echo "SLUŽBY GOOGLU SE RESTARTOVALY A VZALY APLIKACI S SEBOU, znovu"
  elif [ "$(beh)" = "$P" ]; then exit 1; else echo "EMULÁTOR SE BĚHEM ZKOUŠKY RESTARTOVAL, znovu"; fi
  for i in $(seq 60); do nabehl && break; sleep 3; done; sleep 10
done
exit 1

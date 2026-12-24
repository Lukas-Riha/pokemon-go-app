#!/usr/bin/env bash
# Navigace nahoře a jiná aplikace dole: opakované otevření dvojice a nedostatek paměti nesmí navigaci zavřít.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; J=com.android.settings; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; stav; fi; }
stav(){ echo "    proces: $(adb shell pidof $B)"; adb shell dumpsys activity activities | tr -d '\r' | grep -E "ResumedActivity|Hist .*$B" | head -6; adb shell dumpsys activity exit-info $B | tr -d '\r' | grep -E "reason=|timestamp" | head -4; adb logcat -d -b crash | tail -15; }
bezi(){ adb shell dumpsys activity activities | tr -d '\r' | grep -E "[rR]esumedActivity.*$1" >/dev/null; }
cekej(){ for q in $(seq 12); do bezi "$1" && return 0; sleep 1; done; return 1; }
uloha(){ adb shell dumpsys activity activities | tr -d '\r' | grep -E "Hist .*$B/.Mapa" | head -1 | grep -oE " t[0-9]+" | tr -dc 0-9; }
nahoru(){ adb shell dumpsys activity service SystemUIService WMShell splitscreen moveToSideStage "$(uloha)" 0 >/dev/null; }
ikona(){ adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $B/.Mapa >/dev/null 2>&1; }
adb root >/dev/null; sleep 4; adb wait-for-device
adb install -r out/navigace.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
adb shell appops set $B SYSTEM_ALERT_WINDOW allow
adb emu geo fix 16.60899 49.2111 >/dev/null; adb logcat -b crash -c
ikona; for i in $(seq 15); do adb emu geo fix 16.60899 49.2111 >/dev/null; sleep 2; done
for k in 1 2 3 4 5 6; do
  adb shell input keyevent HOME; sleep 1
  [ $((k%2)) = 0 ] && { adb shell am force-stop $B; adb shell am force-stop $J; sleep 1; }   # každé druhé otevření je úplně od začátku
  ikona; sleep $((k%3)); adb shell am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 1; nahoru; sleep 3
  cekej "$B/.Mapa" && cekej "$J"; zkus "dvojice č. $k: navigace i druhá aplikace jsou vidět" $?
  sleep 3; bezi "$B/.Mapa"; zkus "a navigace zůstane" $?
  adb exec-out screencap -p > snimky/d$k.png
done
ikona; sleep 12; P=$(adb shell pidof $B)
for k in 1 2; do
  R=$(adb shell ps -A -o PID,NAME | tr -d '\r' | grep "webview.*sandboxed" | awk '{print $1}' | head -1); echo "vykreslování mapy: ${R:-nenalezeno}"
  adb shell kill -9 $R; sleep 14
  bezi "$B/.Mapa" && [ "$(adb shell pidof $B)" = "$P" ]; zkus "když telefon ukončí vykreslování mapy (málo paměti), navigace se nezavře" $?
  node ladeni.mjs; zkus "a mapa se sama vrátí" $?
  adb exec-out screencap -p > snimky/pamet$k.png
done
adb logcat -d -b crash > snimky/pady.log; ! grep -q "$B" snimky/pady.log; zkus "žádný pád" $?
exit $CHYB

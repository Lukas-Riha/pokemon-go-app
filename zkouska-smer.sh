#!/usr/bin/env bash
# Šipka musí platit podle skutečné chůze (kompas emulátoru stojí na místě) a mapa přežít zmenšení okna na půl obrazovky.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; fi; }
ozn(){ adb shell dumpsys notification --noredact | tr -d '\r' | grep -A60 "pkg=$B" | grep -E "android.title=" | head -1; }
# chůze po 4 metrech rychlostí asi 1,3 m/s (rychlost emulátor chce v uzlech)
jdi(){ for k in $(seq "$3"); do adb emu geo fix 16.60899 "$(awk "BEGIN{printf \"%.6f\",$1+$2*$k}")" 230 8 2.6 >/dev/null; sleep 2.8; done; }
adb install -r out/navigace.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
adb shell appops set $B SYSTEM_ALERT_WINDOW allow
adb emu geo fix 16.60899 49.2111 230 8 2.6 >/dev/null; adb logcat -c; adb logcat -b crash -c
adb shell am start -W -n $B/.Mapa
for i in $(seq 20); do adb emu geo fix 16.60899 49.2111 230 8 0 >/dev/null; sleep 2; done
for v in 1080x1030 1080x2400 1080x500 1080x1030; do adb shell wm size $v; sleep 4; done
adb exec-out screencap -p > snimky/pul.png
node ladeni.mjs; zkus "po zmenšení okna je mapa pořád vidět" $?
adb shell wm size reset; sleep 5; node ladeni.mjs; zkus "i po návratu na celou obrazovku" $?
adb exec-out screencap -p > snimky/cela.png
adb shell input keyevent HOME; sleep 3
jdi 49.2111 0.000036 12; A=$(ozn); echo "na sever, cíl je za zády: $A"; echo "$A" | grep -qE "[↘↓↙]"; zkus "cíl za zády: šipka ukazuje dozadu" $?
adb exec-out screencap -p > snimky/smer-sever.png
jdi 49.21153 -0.000036 14; A=$(ozn); echo "na jih, cíl je vepředu: $A"; echo "$A" | grep -qE "[↖↑↗]"; zkus "cíl před sebou: šipka ukazuje dopředu" $?
adb exec-out screencap -p > snimky/smer-jih.png
adb logcat -d -b crash > snimky/pady.log; ! grep -q "$B" snimky/pady.log; zkus "aplikace nespadla" $?
exit $CHYB

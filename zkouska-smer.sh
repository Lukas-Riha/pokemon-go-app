#!/usr/bin/env bash
# Šipka musí platit podle skutečné chůze (kompas emulátoru stojí na místě) a mapa přežít zmenšení okna na půl obrazovky.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; fi; }
ozn(){ adb shell dumpsys notification --noredact | tr -d '\r' | grep -A60 "pkg=$B" | grep -E "android.title=" | head -1; }
# chůze po 4 metrech rychlostí asi 1,3 m/s (rychlost emulátor chce v uzlech)
jdi(){ for k in $(seq "$3"); do adb emu geo fix 16.60899 "$(awk "BEGIN{printf \"%.6f\",$1+$2*$k}")" 230 8 2.6 >/dev/null; sleep 2.8; done; }
# GPS emulátoru občas uvázne pro celý systém; pozná se podle polohy v Androidu, ne podle aplikace, a chůze se zopakuje
projdi(){ for q in 1 2 3; do
  jdi "$1" "$2" "$3"; C=$(awk "BEGIN{printf \"%.6f\",$1+$2*$3}"); P=$(adb shell dumpsys location | tr -d '\r' | grep -oE "last location=Location\[gps [0-9.]+" | head -1 | grep -oE "[0-9.]+$"); echo "systém: ${P:-nic}, má být $C"
  awk "BEGIN{d=${P:-0}-$C; exit !(d<0.0002&&d>-0.0002)}" && return
  echo "GPS emulátoru vázne, znovu"; adb shell cmd location set-location-enabled false; sleep 2; adb shell cmd location set-location-enabled true; sleep 3
done; }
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
# trasa k první zastávce odsud vede nejdřív na sever
projdi 49.2111 0.000036 12; A=$(ozn); echo "na sever, po trase: $A"; echo "$A" | grep -qE "↖|↑|↗"; zkus "po trase: šipka ukazuje dopředu" $?
adb exec-out screencap -p > snimky/smer-sever.png
projdi 49.21153 -0.000036 18; A=$(ozn); echo "na jih, proti trase: $A"; echo "$A" | grep -qE "↘|↓|↙"; zkus "proti trase: šipka ukazuje dozadu" $?
adb exec-out screencap -p > snimky/smer-jih.png
# opravdové rozdělení obrazovky (jen na ukázku, ne každý systém ho umí spustit příkazem)
adb shell am start -n $B/.Mapa >/dev/null; sleep 5
T=$(adb shell dumpsys activity activities | tr -d '\r' | grep -E "ActivityRecord.*$B/.Mapa" | head -1 | grep -oE " t[0-9]+" | tr -dc 0-9)
adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 3
adb shell dumpsys activity service SystemUIService WMShell splitscreen moveToSideStage "$T" 0 | tail -3; sleep 7
adb exec-out screencap -p > snimky/rozdeleno.png
adb logcat -d -b crash > snimky/pady.log; ! grep -q "$B" snimky/pady.log; zkus "aplikace nespadla" $?
exit $CHYB

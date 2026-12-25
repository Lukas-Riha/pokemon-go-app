#!/usr/bin/env bash
# Šipka musí platit podle skutečné chůze (kompas emulátoru stojí na místě) a mapa přežít zmenšení okna na půl obrazovky.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; fi; }
ozn(){ adb shell dumpsys notification --noredact | tr -d '\r' | grep -A60 "pkg=$B" | grep -E "android.title=" | head -1; }
# chůze po 4 metrech rychlostí asi 1,3 m/s (rychlost emulátor chce v uzlech)
jdi(){ for k in $(seq "$3"); do adb emu geo fix 16.60899 "$(awk "BEGIN{printf \"%.6f\",$1+$2*$k}")" 230 8 2.6 >/dev/null; sleep 2.8; done; }
metru(){ echo "$1" | grep -oE "\([0-9,]+ k?m" | tr -d '(' | tr , . | awk '{print ($2=="km")?$1*1000:$1}'; }
# Ujde kus a porovná: když vzdálenost k cíli klesá, musí šipka mířit dopředu, když roste, dozadu.
over(){ jdi "$2" "$3" 6; A=$(ozn); jdi "$(awk "BEGIN{print $2+$3*6}")" "$3" 8; C=$(ozn); a=$(metru "$A"); c=$(metru "$C"); echo "$1: ${a:-?} m -> $C"
  # GPS emulátoru občas uvázne celému systému; pozná se podle polohy v Androidu, ne podle aplikace (75 = pustit znovu)
  M=$(awk "BEGIN{printf \"%.6f\",$2+$3*14}"); S=$(adb shell dumpsys location | tr -d '\r' | grep -oE "last location=Location\[gps [0-9.]+" | head -1 | grep -oE "[0-9.]+$"); echo "    poloha v systému: ${S:-nic}, má být $M"
  [ -n "$S" ] && awk "BEGIN{d=$S-$M; exit !(d>0.0002||d<-0.0002)}" && { echo "GPS emulátoru vázne"; exit 75; }
  if [ -z "$a" ] || [ -z "$c" ] || [ "$a" = "$c" ]; then false; elif awk "BEGIN{exit !($c<$a)}"; then echo "$C" | grep -qE "↖|↑|↗"; else echo "$C" | grep -qE "↘|↓|↙"; fi
  zkus "$1: šipka odpovídá tomu, jestli se cíl blíží" $?; }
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
node strana.mjs spustit
adb exec-out screencap -p > snimky/cela.png
adb shell input keyevent HOME; sleep 3
over "na sever" 49.2111 0.000036
adb exec-out screencap -p > snimky/smer-sever.png
over "na jih" 49.2116 -0.000036
adb exec-out screencap -p > snimky/smer-jih.png
# opravdové rozdělení obrazovky (jen na ukázku, ne každý systém ho umí spustit příkazem)
adb shell am start -n $B/.Mapa >/dev/null; sleep 5
T=$(adb shell dumpsys activity activities | tr -d '\r' | grep -E "ActivityRecord.*$B/.Mapa" | head -1 | grep -oE " t[0-9]+" | tr -dc 0-9)
adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 3
adb shell dumpsys activity service SystemUIService WMShell splitscreen moveToSideStage "$T" 0 | tail -3; sleep 7
adb exec-out screencap -p > snimky/rozdeleno.png
adb logcat -d -b crash > snimky/pady.log; ! grep -q "$B" snimky/pady.log; zkus "aplikace nespadla" $?
exit $CHYB

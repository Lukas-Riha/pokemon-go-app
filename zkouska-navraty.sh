#!/usr/bin/env bash
# Opakované schování a návrat do mapy: okénkem, z posledních aplikací i ikonou. Okénko musí být po každém schování.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; stav; fi; }
ram(){ adb shell dumpsys window windows | tr -d '\r' | grep -A40 "NavigaceOkenko}:" | grep -oE " frame=\[[0-9-]+,[0-9-]+\]\[[0-9]+,[0-9]+\]" | head -1 | tr -c '0-9\n' ' '; }
nahore(){ adb shell dumpsys activity activities | tr -d '\r' | grep -E "topResumedActivity|ResumedActivity:" | head -1 | grep -q "$B/.Mapa"; }
stav(){ echo "    proces: $(adb shell pidof $B)"; adb shell dumpsys activity services $B | tr -d '\r' | grep -E "ServiceRecord|isForeground|startRequested" | head -4; adb shell dumpsys activity activities | tr -d '\r' | grep -E "ResumedActivity|Hist .*$B" | head -4; adb logcat -d -b crash | tail -25; }
cekej(){ for q in $(seq "$2"); do "$1" && return 0; sleep 1; done; return 1; }
je(){ [ -n "$(ram)" ]; }; neni(){ [ -z "$(ram)" ]; }
klepni(){ sleep 1; set -- $(ram); [ $# = 4 ] && adb shell input tap $((($1+$3)/2)) $(($2+40)); }
otevri(){ klepni; klepni; }   # první klepnutí okénko zvětší, druhé otevře mapu
adb install -r out/navigace.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
adb shell appops set $B SYSTEM_ALERT_WINDOW allow
adb emu geo fix 16.60899 49.2111 >/dev/null; adb logcat -c; adb logcat -b crash -c
adb shell am start -W -n $B/.Mapa
for i in $(seq 25); do adb emu geo fix 16.60899 49.2111 >/dev/null; sleep 2; adb shell run-as $B true 2>/dev/null; done
node strana.mjs spustit; adb exec-out screencap -p > snimky/n0.png; P=$(adb shell pidof $B)
for k in 1 2 3 4 5 6 7 8 9 10; do
  adb shell input keyevent HOME; cekej je 12; zkus "schování č. $k: okénko je vidět" $?
  adb exec-out screencap -p > snimky/n$k-schovano.png
  otevri; cekej nahore 10; zkus "druhé klepnutí na okénko č. $k otevře mapu" $?
  cekej neni 8; zkus "a okénko zmizí" $?
  sleep $((k%4+1))
done
for k in 1 2 3; do
  adb shell input keyevent HOME; cekej je 12; zkus "okénko před otevřením z posledních aplikací č. $k" $?
  adb shell input keyevent APP_SWITCH; sleep 3; nahore; [ $? != 0 ]; zkus "poslední aplikace jsou otevřené" $?
  adb shell input tap 540 1100
  # napoprvé se poslední aplikace v emulátoru vykreslují pomalu a klepnutí se ztratí; zkusí se jednou znovu. Že by mapa sama zmizela, hlídá další řádek a číslo procesu.
  cekej nahore 8 || { echo "    klepnutí se ztratilo, ještě jednou"; adb shell input keyevent HOME; sleep 2; adb shell input keyevent APP_SWITCH; sleep 5; adb shell input tap 540 1100; }
  cekej nahore 10 && cekej neni 8; zkus "mapa jde otevřít z posledních aplikací č. $k" $?
  sleep 3; nahore; zkus "a zůstane otevřená" $?
done
adb exec-out screencap -p > snimky/posledni-otevreno.png
# rychlé střídání: schovat a hned zpátky
for k in 1 2 3; do adb shell input keyevent HOME; sleep .3; adb shell am start -n $B/.Mapa >/dev/null; done; sleep 2
adb shell am start -n $B/.Mapa >/dev/null; cekej nahore 10;   # poslední Domů se někdy zpracuje až po otevření
 zkus "rychlé střídání aplikaci neshodí" $?
adb shell input keyevent BACK; cekej je 12; zkus "tlačítko zpět mapu jen schová" $?
adb shell am start -n $B/.Mapa >/dev/null; cekej nahore 10; sleep 3
adb shell input keyevent HOME; cekej je 12; zkus "po všem se okénko pořád ukáže" $?
[ "$(adb shell pidof $B)" = "$P" ]; zkus "aplikace celou dobu běží bez pádu" $?
adb logcat -d -b crash > snimky/pady.log
exit $CHYB

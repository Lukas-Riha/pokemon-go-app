#!/usr/bin/env bash
# Kolik práce dá telefonu okénko s mapkou při chůzi: stejná procházka s naposledy vydanou aplikací a s touhle. Nová nesmí být náročnější.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace
curl -fsSL -o out/vydana.apk "https://github.com/Lukas-Riha/pokemon-go-app/releases/latest/download/navigace.apk" || exit 1
takty(){ adb shell cat /proc/$(adb shell pidof $B | tr -d '\r')/stat | tr -d '\r' | sed 's/.*) //' | awk '{print $12+$13}'; }
snimku(){ adb shell dumpsys gfxinfo $B | tr -d '\r' | grep -m1 "Total frames rendered" | grep -oE "[0-9]+"; }
mer(){
  adb uninstall $B >/dev/null 2>&1; adb install -r "$1" >/dev/null
  for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
  adb shell appops set $B SYSTEM_ALERT_WINDOW allow
  adb emu geo fix 16.60899 49.2091 230 8 2 >/dev/null; adb shell am start -W -n $B/.Mapa >/dev/null
  for i in $(seq 8); do adb emu geo fix 16.60899 49.2091 230 8 0 >/dev/null; sleep 2; done
  node strana.mjs spustit || return 1; node strana.mjs 'NavigaceApp.vyrez("porad"),NavigaceApp.uliceStav()'
  adb shell input keyevent HOME; sleep 12                  # ať doběhne, co ještě dělá schovaná mapa
  adb shell dumpsys gfxinfo $B reset >/dev/null; local a z pid; pid=$(adb shell pidof $B); a=$(takty)
  for k in $(seq 40); do                                   # chůze na jih, telefon se v ruce kýve o ±15°
    adb emu geo fix 16.60899 "$(awk "BEGIN{printf \"%.6f\",49.2091-0.000012*$k}")" 230 8 1.9 >/dev/null
    for u in 15 -15; do adb emu sensor set magnetic-field "$(awk "BEGIN{r=$u*3.14159/180;printf \"%.2f:%.2f:-40\",-20*sin(r),20*cos(r)}")" >/dev/null; sleep .6; done
  done
  [ -n "$pid" ] && [ "$(adb shell pidof $B)" = "$pid" ] || { echo "FAIL $2: aplikace během chůze skončila"; return 1; }
  z=$(takty); PRACE=$((z-a)); SNIMKU=$(snimku); adb exec-out screencap -p > snimky/$2.png; echo "$2: práce procesoru $PRACE setin vteřiny, překresleno ${SNIMKU:-?}×"
}
mer out/vydana.apk vydana || exit 1; P1=$PRACE; mer out/navigace.apk nova || exit 1; P2=$PRACE
if [ "$P2" -le $((P1*5/4+10)) ]; then echo "OK   okénko není náročnější než ve vydané verzi ($P1 -> $P2)"; else echo "FAIL okénko je náročnější ($P1 -> $P2)"; exit 1; fi

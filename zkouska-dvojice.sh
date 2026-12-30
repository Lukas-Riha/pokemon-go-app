#!/usr/bin/env bash
# Navigace nahoře a jiná aplikace dole: opakované otevření dvojice a nedostatek paměti nesmí navigaci zavřít.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; J=com.android.settings; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; stav; fi; }
stav(){ echo "    proces: $(adb shell pidof $B)"; adb shell dumpsys activity activities | tr -d '\r' | grep -E "ResumedActivity|Hist .*$B" | head -6; adb shell dumpsys activity exit-info $B | tr -d '\r' | grep -E "reason=|timestamp" | head -4; adb logcat -d | grep -E "depends on provider|Killing.*$B" | tail -4; adb logcat -d -b crash | tail -15; }
ram(){ adb shell dumpsys window windows | tr -d '\r' | grep -A40 "NavigaceOkenko}:" | grep -oE " frame=\[[0-9-]+,[0-9-]+\]\[[0-9]+,[0-9]+\]" | head -1; }
ozn(){ adb shell dumpsys notification --noredact | tr -d '\r' | grep -A60 "pkg=$B" | grep -E "android.title=" | head -1; }
bezi(){ adb shell dumpsys activity activities | tr -d '\r' | grep -E "[rR]esumedActivity.*$1" >/dev/null; }
cekej(){ for q in $(seq 12); do bezi "$1" && return 0; sleep 1; done; return 1; }
uloha(){ adb shell dumpsys activity activities | tr -d '\r' | grep -E "Hist .*$B/.Mapa" | head -1 | grep -oE " t[0-9]+" | tr -dc 0-9; }
# dvojice po otevření často naskočí sama; přidat do ní znovu úlohu, která v ní už je, shodí systémové rozhraní Androidu 14
nahoru(){ bezi "$B/.Mapa" && bezi "$J" && return 0; adb shell dumpsys activity service SystemUIService WMShell splitscreen moveToSideStage "$(uloha)" 0 >/dev/null; }
ikona(){ adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $B/.Mapa >/dev/null 2>&1; }
adb root >/dev/null; sleep 4; adb wait-for-device
adb install -r out/navigace.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
adb shell appops set $B SYSTEM_ALERT_WINDOW allow
adb emu geo fix 16.60899 49.2111 >/dev/null; adb logcat -b crash -c
ikona; for i in $(seq 15); do adb emu geo fix 16.60899 49.2111 >/dev/null; sleep 2; done; node strana.mjs spustit
for k in 1 2 3 4 5 6; do
  adb shell input keyevent HOME; sleep 1
  [ $((k%2)) = 0 ] && { adb shell am force-stop $B; adb shell am force-stop $J; sleep 1; }   # každé druhé otevření je úplně od začátku
  ikona; sleep $((k%3)); adb shell am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 1; nahoru; sleep 3
  cekej "$B/.Mapa" && cekej "$J"; zkus "dvojice č. $k: navigace i druhá aplikace jsou vidět" $?
  sleep 3; bezi "$B/.Mapa"; zkus "a navigace zůstane" $?
  adb exec-out screencap -p > snimky/d$k.png
done
for k in 1 2; do
  # systém může aplikaci ukončit i sám (restart služeb Googlu v čerstvém emulátoru), tady jde jen o vykreslování
  ikona; sleep 14; P=$(adb shell pidof $B)
  R=$(adb shell ps -A -o PID,NAME | tr -d '\r' | grep "webview.*sandboxed" | awk '{print $1}' | head -1); echo "vykreslování mapy: ${R:-nenalezeno}"
  adb shell kill -9 $R; sleep 14
  bezi "$B/.Mapa" && [ "$(adb shell pidof $B)" = "$P" ]; zkus "když telefon ukončí vykreslování mapy (málo paměti), navigace se nezavře" $?
  node ladeni.mjs; zkus "a mapa se sama vrátí" $?
  adb exec-out screencap -p > snimky/pamet$k.png
done
# tvrdé ukončení celé aplikace: na půl obrazovky i schované. Okénko se musí vrátit samo, s živou vzdáleností, a otevřít mapu
for k in 1 2; do
  ikona; sleep 12
  if [ $k = 1 ]; then adb shell am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 1; nahoru; sleep 5; else adb shell input keyevent HOME; sleep 4; fi
  # okénko ukončené aplikace ještě chvilku dožívá, proto se čeká na nový proces a okénko musí vydržet
  P=$(adb shell pidof $B); adb shell kill -9 $P
  for q in $(seq 25); do sleep 1; N=$(adb shell pidof $B); [ -n "$N" ] && [ "$N" != "$P" ] && [ -n "$(ram)" ] && break; done
  sleep 2; N=$(adb shell pidof $B); [ -n "$N" ] && [ "$N" != "$P" ] && [ -n "$(ram)" ]; zkus "po ukončení telefonem č. $k se okénko samo vrátí (za $q s)" $?
  adb shell input keyevent HOME; sleep 2   # Nastavení Androidu na své obrazovce skrývá všechna cizí okénka a klepnutí by šlo do něj
  adb exec-out screencap -p > snimky/navrat$k.png; sleep 8; A=$(ozn)
  for i in 1 2 3 4 5 6 7 8; do adb emu geo fix 16.60899 "$(awk "BEGIN{printf \"%.6f\",49.2111+0.00006*$i}")" 230 8 3 >/dev/null; sleep 2; done; C=$(ozn); echo "vzdálenost: $A -> $C"
  [ -n "$C" ] && [ "$A" != "$C" ]; zkus "a dál měří vzdálenost" $?
  for q in 1 2; do set -- $(ram | tr -c '0-9\n' ' '); [ $# = 4 ] && adb shell input tap $((($1+$3)/2)) $(($2+40)); sleep 1; done
  cekej "$B/.Mapa"; zkus "a otevře mapu" $?; adb emu geo fix 16.60899 49.2111 >/dev/null
done
adb logcat -d -b crash > snimky/pady.log; ! grep -q "$B" snimky/pady.log; zkus "žádný pád" $?
exit $CHYB

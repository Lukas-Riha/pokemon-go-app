#!/usr/bin/env bash
# Spustí aplikaci v emulátoru: otevře mapu, schová ji a zkontroluje oznámení, vzdálenost a tlačítko Hotovo.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; fi; }
gps(){ adb emu geo fix "$2" "$1" >/dev/null; sleep "${3:-3}"; }
# co si o poloze myslí samotný Android: když se nehne ani on, vázne GPS emulátoru, ne aplikace
system(){ echo "--- systém po posunu na $1:"; adb shell dumpsys location | tr -d '\r' | grep -E "last location=|last coarse|HIGH_ACCURACY|cz.brno" | cut -c1-170 | head -12; }
dojdi(){ for k in 1 2 3 4 5 6 7 8; do gps "$1" "$2" 3; adb shell dumpsys location | grep "last location=" | grep -q "gps $1" && break; done; gps "$1" "$2" 4; system "$1"; }
ozn(){ adb shell dumpsys notification --noredact | tr -d '\r' | grep -A60 "pkg=$B" | grep -E "android.(title|text|subText)=" | head -3; }
adb install -r out/navigace.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
adb shell appops set $B SYSTEM_ALERT_WINDOW allow
gps 49.20918 16.60899; adb logcat -c
adb shell am start -W -n $B/.Mapa
for i in 1 2 3 4 5 6 7 8; do gps 49.20918 16.60899 6; done
if [ -z "$(adb shell pidof $B)" ]; then   # čerstvý emulátor občas restartuje služby Googlu a ty vezmou aplikaci s sebou; jiný důvod je chyba
  PROC=$(adb shell dumpsys activity exit-info $B | tr -d '\r' | grep -m1 -A3 "reason="); echo "aplikace zmizela: $PROC"; adb logcat -d | grep -E "Killing .*$B|FATAL|Process $B|$B.*died" | tail -5
  if echo "$PROC" | grep -q "DEPENDENCY DIED"; then adb shell am start -W -n $B/.Mapa; for i in 1 2 3 4 5 6; do gps 49.20918 16.60899 6; done; fi
fi
node ladeni.mjs; zkus "mapa je vidět po celém okně" $?; adb exec-out screencap -p > snimky/1-mapa.png
node strana.mjs spustit; zkus "trasa jde spustit" $?
node strana.mjs '__ukazBod(NAV_DEN.body[0].id),[...document.querySelectorAll("#bodAkce button")].find(x=>x.textContent=="Jít sem teď").click(),1'   # první zastávka zůstane první, ať je k čemu měřit
node strana.mjs 'NavigaceApp.vyrez("klepnuti")'     # samotné rozbalování zkouší zkouska-okenko.sh
adb shell input keyevent HOME; sleep 3
dojdi 49.2111 16.60899
A=$(ozn); echo "$A"; echo "$A" | grep -Eq "title=.*[0-9] (m|km)"; zkus "schovaná aplikace ukazuje vzdálenost" $?
dojdi 49.2098 16.60899
C=$(ozn); echo "$C"; [ "$(echo "$A" | head -1)" != "$(echo "$C" | head -1)" ]; zkus "vzdálenost se na pozadí mění" $?
# plovoucí okénko: samo je pořád malé, zvětší se až klepnutím a pak má Hotovo
ram(){ adb shell dumpsys window windows | tr -d '\r' | grep -A40 "NavigaceOkenko}:" | grep -oE " frame=\[[0-9-]+,[0-9-]+\]\[[0-9]+,[0-9]+\]" | head -1 | tr -c '0-9\n' ' '; }
set -- $(ram); M=$((${4:-0}-${2:-0})); echo "okénko daleko: $*"; [ "$M" -gt 50 ]; zkus "přes plochu je malé okénko" $?
adb exec-out screencap -p > snimky/5-okenko-male.png
# podržet a přetáhnout doprava dolů; podržení bez pohybu nesmí nic otevřít
X=$1; Y=$2; SX=$((($1+$3)/2)); SY=$((($2+$4)/2))
adb shell input swipe $SX $SY $SX $SY 900; sleep 2; [ -n "$(ram)" ]; zkus "podržení okénka neotevře mapu" $?
adb shell input swipe $SX $SY $((SX+400)) $((SY+700)) 1200; sleep 1; set -- $(ram); echo "okénko po přetažení: $*"
[ "${1:-0}" -gt $((X+300)) ] && [ "${2:-0}" -gt $((Y+550)) ]; zkus "okénko jde přesunout prstem" $?
adb exec-out screencap -p > snimky/8-okenko-presunute.png
dojdi 49.20918 16.60899; set -- $(ram); V=$((${4:-0}-${2:-0})); echo "okénko v dosahu: $*"; [ "$V" -le $((M+12)) ] && [ "$V" -gt 50 ]; zkus "v dosahu se okénko samo nezvětší" $?
adb exec-out screencap -p > snimky/6a-okenko-dosah.png
adb shell input tap $((($1+$3)/2)) $(($2+40)); sleep 1; set -- $(ram); V=$((${4:-0}-${2:-0})); echo "okénko po klepnutí: $*"; [ "$V" -gt $((M*3/2)) ]; zkus "klepnutím se okénko zvětší" $?
adb exec-out screencap -p > snimky/6-okenko-velke.png
adb shell input tap $((($1+$3)/2)) $(($4-70)); sleep 3; ozn | grep -q "subText=.*1 / "; zkus "Hotovo v okénku odškrtne zastávku" $?
adb exec-out screencap -p > snimky/7-okenko-dalsi.png
set -- $(ram); [ $((${4:-0}-${2:-0})) -le $((M+12)) ]; zkus "po Hotovo se okénko zase zmenší" $?
adb shell input tap $((($1+$3)/2)) $(($2+40)); sleep 11; set -- $(ram); [ $((${4:-0}-${2:-0})) -le $((M+12)) ] && [ $# = 4 ]; zkus "nepoužité velké okénko se samo zmenší" $?
# se zhasnutým displejem kompas neběží, po rozsvícení zase ano
kompas(){ adb shell dumpsys sensorservice | tr -d '\r' | sed -nE '/(active|event) connections/,/direct connections/p' | grep -c "$B"; }
K1=$(kompas); adb shell input keyevent 223; sleep 4; K2=$(kompas); adb shell input keyevent 224; sleep 2; adb shell wm dismiss-keyguard; sleep 3; K3=$(kompas); echo "kompas: svítí $K1, zhasnuto $K2, rozsvíceno $K3"
[ "$K1" -gt 0 ] && [ "$K2" = 0 ] && [ "$K3" -gt 0 ]; zkus "zhasnutý telefon kompas nepoužívá" $?
dojdi 49.2098 16.60899 >/dev/null
adb shell cmd statusbar expand-notifications; sleep 3
adb exec-out screencap -p > snimky/2-oznameni.png
klepni(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; local b; b=$(adb shell cat /sdcard/u.xml | grep -oiE "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9' ' '); set -- $b; [ $# = 4 ] && adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); }
klepni "Hotovo"; H=$?
if [ $H != 0 ]; then klepni "Navigace"; sleep 1; klepni "Hotovo"; H=$?; fi
zkus "v oznámení je tlačítko Hotovo" $H; sleep 4
D=$(ozn); echo "$D"; echo "$D" | grep -q "subText=.*2 / "; zkus "Hotovo odškrtne zastávku a ukáže další" $?
adb exec-out screencap -p > snimky/3-dalsi.png
adb shell cmd statusbar collapse; adb shell am start -W -n $B/.Mapa; sleep 12
adb exec-out screencap -p > snimky/4-navrat.png
ozn | grep -q "title=.*Mapa je otev"; zkus "po návratu na mapu je oznámení v klidu" $?
[ -z "$(ram)" ]; zkus "po návratu na mapu zmizí i okénko" $?
adb logcat -d -b crash > snimky/pady.log; [ ! -s snimky/pady.log ] || ! grep -q "$B" snimky/pady.log; zkus "aplikace nespadla" $?
adb logcat -d | grep -iE "chromium.*(ERROR|Uncaught|CONSOLE)|AndroidRuntime" | tail -40 > snimky/konzole.log
exit $CHYB

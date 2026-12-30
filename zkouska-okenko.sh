#!/usr/bin/env bash
# Okénko se musí ukázat pokaždé, když běží trasa, a nikdy, když neběží: hned po otevření, po ukončení aplikace, rychlé schování, celá trasa.
set -uo pipefail
mkdir -p snimky; B=cz.brno.navigace; CHYB=0
zkus(){ if [ "$2" = 0 ]; then echo "OK   $1"; else echo "FAIL $1"; CHYB=1; adb shell run-as $B true 2>/dev/null; adb shell dumpsys activity services $B | tr -d '\r' | grep -E "ServiceRecord|isForeground" | head -4; fi; }
ram(){ adb shell dumpsys window windows | tr -d '\r' | grep -A40 "NavigaceOkenko}:" | grep -oE " frame=\[[0-9-]+,[0-9-]+\]\[[0-9]+,[0-9]+\]" | head -1; }
je(){ for q in $(seq 12); do [ -n "$(ram)" ] && return 0; sleep 1; done; return 1; }
neni(){ sleep 6; [ -z "$(ram)" ]; }
otevri(){ adb shell am start -W -n $B/.Mapa >/dev/null 2>&1; }
domu(){ adb shell input keyevent HOME; }
sluzba(){ adb shell dumpsys activity services $B | grep -q "$B/.Pruvodce"; }
proc(){ node strana.mjs 'NavigaceApp.okenkoProc()'; }
adb install -r out/navigace.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $B android.permission.$p; done
adb shell appops set $B SYSTEM_ALERT_WINDOW allow
adb emu geo fix 16.60899 49.2111 >/dev/null; adb logcat -b crash -c
otevri; for i in $(seq 10); do adb emu geo fix 16.60899 49.2111 >/dev/null; sleep 2; done
domu; neni; zkus "bez spuštěné trasy se okénko neukáže" $?; ! sluzba; zkus "a na pozadí nic neběží" $?
otevri; sleep 3; proc | tee /dev/stderr | grep -q "nebyla spuštěná"; zkus "v nastavení je důvod" $?
node strana.mjs spustit; zkus "trasa jde spustit" $?
for k in 1 2 3 4 5 6; do otevri; sleep $((k%3)); domu; je; zkus "spuštěná trasa: schování č. $k ukáže okénko" $?; done
adb exec-out screencap -p > snimky/o1.png
for k in 1 2 3 4; do adb shell am force-stop $B; sleep 1; otevri; sleep $(((k-1)*2)); domu; je; zkus "schování $(((k-1)*2)) s po studeném startu ukáže okénko" $?; done
otevri; sleep 8; proc
adb shell input keyevent APP_SWITCH; sleep 1; domu; je; zkus "i přes poslední aplikace" $?
otevri; sleep 4; adb shell input keyevent BACK; je; zkus "i tlačítkem zpět" $?
otevri; sleep 4; node strana.mjs 'NavigaceApp.okenko(false),document.getElementById("bPostava").click(),document.getElementById("bSchovat").click(),1'; je; zkus "tlačítko v Nastavení mapu schová a okénko ukáže, i když bylo vypnuté" $?
# když je kolem víc zastávek, okénko se samo rozbalí dolů o mapku a seznam, šířka zůstane
stred(){ set -- $(ram | grep -oE '[0-9]+'); [ $# = 4 ] && echo "$((($1+$3)/2)) $((($2+$4)/2))"; }
misto(){ node strana.mjs "(()=>{const b=NAV_DEN.body.slice(0,50),d=(p,q)=>Math.hypot((p[0]-q[0])*111320,(p[1]-q[1])*72700),n=p=>b.filter(x=>d(p,x.ll)<85).length;const k=b.map(x=>x.ll).filter(p=>n(p)<=6).sort((p,q)=>n(q)-n(p))[0];return k[1]+' '+k[0]+' '+n(k)})()" | sed 's/.*-> //'; }
jsem(){ for i in $(seq 9); do adb emu geo fix $1 $2 >/dev/null; sleep 1; done; }
mira(){ set -- $(ram | grep -oE '[0-9]+'); [ $# = 4 ] && echo "$(($3-$1)) $(($4-$2))"; }
M=$(misto); echo "víc zastávek je u: $M"
jsem 16.6600 49.2400; set -- $(mira); W=$1; H=$2; echo "o samotě ${W}x$H"; adb exec-out screencap -p > snimky/v1-sama.png
jsem $M; set -- $(mira); echo "mezi zastávkami $1x$2"; adb exec-out screencap -p > snimky/v2-vic.png
[ "$1" = "$W" ] && [ "$2" -gt $((H*2)) ]; zkus "mezi zastávkami se okénko samo rozbalí dolů a nerozšíří se" $?
S1=$(stred); set -- $S1; adb shell input tap $1 $2; sleep 2; set -- $(mira); echo "po klepnutí $1x$2"; adb exec-out screencap -p > snimky/v3-hotovo.png; [ "$1" = "$W" ] && [ "$2" -gt $((H*2+100)) ]; zkus "klepnutím přibude Hotovo, šířka zůstane" $?
# plus vedle Hotovo otevře mapu rovnou s oknem Nový bod; po zavření se zase ukáže to, co bylo pod okénkem
novy(){ node strana.mjs 'document.getElementById("oVlozit").classList.contains("otevrene")' | grep -q "true$"; }
vpredu(){ local a; a=$(adb shell dumpsys activity activities | tr -d '\r' | grep -E "topResumedActivity|mResumedActivity"); [[ "$a" == *"$B/.Mapa"* ]]; }
set -- $(ram | grep -oE '[0-9]+'); adb shell input tap $(($3-75)) $(($4-75)); sleep 5; vpredu && novy; zkus "plus v okénku otevře okno Nový bod" $?; adb exec-out screencap -p > snimky/v11-plus.png
node strana.mjs 'document.getElementById("sour").value="49.20300, 16.60700",document.getElementById("bHned").click(),1'; sleep 4; ! vpredu && je; zkus "po přidání bodu se mapa schová a okénko je zpátky" $?
adb exec-out screencap -p > snimky/v12-po-plusu.png
otevri; sleep 3; node strana.mjs 'document.getElementById("bZpet").click(),1'; domu; je
sleep 9; jsem 16.6600 49.2400; set -- $(mira); echo "zase o samotě $1x$2"; [ "$2" = "$H" ]; zkus "o samotě se zase zavře" $?
# + a − v rohu mapky jen mění přiblížení, nic neotevřou
jsem $M; set -- $(ram | grep -oE '[0-9]+'); PX=$(($3-60)); MX=$(($3-144)); PY=$(($2+160)); H1=$(($4-$2)); adb exec-out screencap -p > snimky/v6-ulice.png
adb shell input tap $PX $PY; sleep 1; adb shell input tap $PX $PY; sleep 1; adb exec-out screencap -p > snimky/v7-plus.png; set -- $(mira); [ "$2" = "$H1" ]; zkus "+ v mapce nic neotevře ani nerozbalí" $?
for k in 1 2 3 4; do adb shell input tap $MX $PY; sleep 1; done; adb exec-out screencap -p > snimky/v8-minus.png; set -- $(mira); [ "$2" = "$H1" ]; zkus "ani −" $?
python3 -c 'import PIL' 2>/dev/null || pip3 install -q --break-system-packages pillow
python3 - <<'PY'
from PIL import Image
import sys
b=[Image.open('snimky/%s.png'%x).convert('RGB').crop((30,560,400,860)) for x in ('v6-ulice','v7-plus','v8-minus')]
ulic=[sum(1 for p in x.getdata() if 0x2B<=p[0]<=0x46 and 0x47<=p[1]<=0x68 and 0x55<=p[2]<=0x72) for x in b]   # počítají se i tlačítka, proto rozhoduje, že po oddálení ulic přibude
print('bodů ulic',ulic)
prvni=sum(1 for p in b[0].getdata() if abs(p[0]-0x97)<12 and abs(p[1]-0xF0)<12 and abs(p[2]-0xD0)<12); print('kroužek první zastávky',prvni)   # obří ikona = zapomenuté měřítko
if prvni>3200: sys.exit(1)
sys.exit(0 if ulic[2]>ulic[1]+2000 and b[0].tobytes()!=b[1].tobytes()!=b[2].tobytes() else 1)
PY
zkus "v mapce jsou ulice a přiblížení se mění" $?
# mapa pošle ulice až za běhu trasy (první otevření po instalaci): okénko je musí ukázat bez nového spuštění
bodu(){ adb exec-out screencap -p > snimky/$1.png; python3 -c "
from PIL import Image
print(sum(1 for p in Image.open('snimky/$1.png').convert('RGB').crop((30,560,400,860)).getdata() if 0x2B<=p[0]<=0x46 and 0x47<=p[1]<=0x68 and 0x55<=p[2]<=0x72))"; }
otevri; sleep 4; node strana.mjs 'NavigaceApp.ulice("zkouska","0,0,0,0|0,1"),1'; domu; je; jsem $M; U0=$(bodu v9-bez-ulic)
otevri; sleep 2; node strana.mjs 'NavigaceApp.ulice("zkouska2",NAV_SIT.n.join()+"|"+NAV_SIT.e.join()),1'; domu; je; jsem $M; U1=$(bodu v10-ulice-za-behu); echo "ulice za běhu: $U0 -> $U1"
[ "$U1" -gt $((U0+1000)) ]; zkus "ulice poslané za běhu se v okénku ukážou" $?
jsem $(node strana.mjs "(()=>{const b=NAV_DEN.body;return (b[0].ll[1]*.7+b[1].ll[1]*.3)+' '+(b[0].ll[0]*.7+b[1].ll[0]*.3)})()" | sed 's/.*-> //'); adb exec-out screencap -p > snimky/v5-zacatek.png
otevri; sleep 3; node strana.mjs 'NavigaceApp.vyrez("porad"),NavigaceApp.vyrezStav()'; domu; je; jsem 16.6600 49.2400; set -- $(mira); adb exec-out screencap -p > snimky/v4-porad.png; [ "$2" -gt $((H*2)) ]; zkus "volba Pořád ho nechá rozbalené i o samotě" $?
otevri; sleep 3; node strana.mjs 'NavigaceApp.vyrez("klepnuti"),NavigaceApp.vyrezStav()'; domu; je; jsem $M; set -- $(mira); [ "$2" = "$H" ]; zkus "volba Po klepnutí ho mezi zastávkami nechá malé" $?
# přetažení dolů na křížek zavře celou navigaci, trasa zůstane rozdělaná
krizek(){ set -- $(adb shell dumpsys window windows | tr -d '\r' | grep -A40 "NavigaceKrizek}:" | grep -oE " frame=\[[0-9-]+,[0-9-]+\]\[[0-9]+,[0-9]+\]" | head -1 | grep -oE '[0-9]+'); [ $# = 4 ] && echo "$((($1+$3)/2)) $((($2+$4)/2))"; }
prst(){ adb shell input motionevent "$@"; }
[ -z "$(krizek)" ]; zkus "křížek není vidět, dokud se okénko nepřetahuje" $?
S1=$(stred); prst DOWN $S1; prst MOVE 540 900; prst MOVE 540 1000; sleep 1; K=$(krizek); echo "okénko $S1, křížek $K"; [ -n "$K" ]; zkus "při přetahování se dole ukáže křížek" $?
adb exec-out screencap -p > snimky/o3-krizek.png
prst UP 540 1000; sleep 1; [ -z "$(krizek)" ] && [ -n "$(ram)" ]; zkus "puštění jinde nic nezavře a křížek zmizí" $?
prst DOWN $(stred); prst MOVE 540 1300; prst MOVE ${K:-540 2100}; prst MOVE ${K:-540 2100}; sleep 1; adb exec-out screencap -p > snimky/o4-nad-krizkem.png; prst UP ${K:-540 2100}
sleep 6; [ -z "$(ram)" ] && [ -z "$(krizek)" ]; zkus "puštění na křížku schová okénko" $?; ! sluzba; zkus "a zavře i navigaci na pozadí" $?
! adb shell dumpsys activity activities | grep -q "$B/.Mapa"; zkus "mapa zmizí i z posledních aplikací" $?
! adb shell dumpsys notification --noredact | grep -q "NotificationRecord.*pkg=$B"; zkus "a zmizí i oznámení" $?
otevri; sleep 4; [ "$(node strana.mjs 'document.body.classList.contains("bezi")')" = 'document.body.classList.contains("bezi") -> true' ]; zkus "po otevření je trasa pořád rozdělaná" $?
domu; je; zkus "a okénko se po schování zase ukáže" $?
otevri; sleep 4; node strana.mjs ukoncit; zkus "trasa jde ukončit" $?; adb exec-out screencap -p > snimky/o2-ukonceno.png
domu; neni; zkus "po ukončení se okénko neukáže" $?; ! sluzba; zkus "a na pozadí po ní nic nezůstane" $?
otevri; sleep 3; node strana.mjs spustit; domu; je; zkus "v ukončené trase jde pokračovat i s okénkem" $?
# po posledním Hotovo okénko nezmizí: nabídne další bod, ukončit jde až po zvětšení
otevri; sleep 3; node strana.mjs 'NavigaceApp.trasa(JSON.stringify({bezi:true,hotovo:7,celkem:8,vibrace:true,stanice:[{id:"zk",obr:"",nazev:"Lampent",kratce:"Lampent",m:-1,la:49.2,lo:16.6,dosah:20,cara:[]}]})),1'; domu; je; jsem 16.6600 49.2400
set -- $(stred); adb shell input tap $1 $2; sleep 2; set -- $(ram | grep -oE '[0-9]+'); adb shell input tap $(($1+120)) $(($4-75)); sleep 3; adb exec-out screencap -p > snimky/k1-vse-hotovo.png
je; zkus "po posledním Hotovo okénko zůstane" $?; sluzba; zkus "a trasa na pozadí běží dál" $?
adb shell dumpsys notification --noredact | grep -q "Všechno hotovo"; zkus "oznámení nabízí další bod" $?
set -- $(ram | grep -oE '[0-9]+'); adb shell input tap $((($1+$3)/2)) $(($4-75)); sleep 5; vpredu && novy; zkus "Přidat bod v něm otevře okno Nový bod" $?
node strana.mjs 'document.getElementById("sour").value="49.20300, 16.60700",document.getElementById("bPoCeste").click(),1'; sleep 4; ! vpredu && je; zkus "a po přidání je okénko zpátky" $?; adb exec-out screencap -p > snimky/k2-pridano.png
otevri; sleep 3; node strana.mjs 'NavigaceApp.trasa(JSON.stringify({bezi:true,hotovo:8,celkem:8,stanice:[]})),1'; domu; je; zkus "i po novém schování" $?
set -- $(ram | grep -oE '[0-9]+'); adb shell input tap $((($1+$3)/2)) $(($2+40)); sleep 2; adb exec-out screencap -p > snimky/k3-zvetsene.png
set -- $(ram | grep -oE '[0-9]+'); adb shell input tap $(($1+120)) $(($4-75)); sleep 3; [ -z "$(ram)" ] && ! sluzba; zkus "Ukončit v okénku ho zavře" $?
otevri; sleep 4; [ "$(node strana.mjs 'document.body.classList.contains("bezi")')" = 'document.body.classList.contains("bezi") -> false' ]; zkus "a mapa trasu ukončí taky" $?
node strana.mjs 'document.querySelectorAll(".okno.otevrene").forEach(x=>x.classList.remove("otevrene")),1'; node strana.mjs spustit; domu; je; zkus "pak jde zase pokračovat" $?
# volná procházka: po ukončení aplikace telefonem se vrátí na stejnou mapu
otevri; sleep 3; node strana.mjs 'location.hash="volna",1'; sleep 8; domu; je; zkus "volná procházka má okénko hned" $?; adb exec-out screencap -p > snimky/k4-volna.png
adb shell am force-stop $B; sleep 1; otevri; sleep 6; node strana.mjs 'location.hash' | grep -q "#volna"; zkus "a po vypnutí aplikace se k ní vrátí" $?
node strana.mjs ukoncit; node strana.mjs 'location.hash="dnes",1'; sleep 8; node strana.mjs spustit; domu; je; zkus "z procházky jde zpět na dnešní trasu" $?
# Ukončit přímo v oznámení (stejný příkaz, jaký posílá jeho tlačítko)
adb root >/dev/null; sleep 4; adb wait-for-device; adb shell am startservice -n $B/.Pruvodce -a vypnout >/dev/null 2>&1; sleep 3
[ -z "$(ram)" ]; zkus "Ukončit v oznámení schová okénko" $?
otevri; sleep 4; [ "$(node strana.mjs 'document.body.classList.contains("bezi")')" = 'document.body.classList.contains("bezi") -> false' ]; zkus "a mapa ví, že je trasa ukončená" $?
adb logcat -d -b crash > snimky/pady.log; ! grep -q "$B" snimky/pady.log; zkus "žádný pád" $?
exit $CHYB

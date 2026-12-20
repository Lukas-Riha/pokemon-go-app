# -*- coding: utf-8 -*-
"""Převzetí čerstvých dat z cloudu (větev `data-obnova` na GitHubu).

Data, která se mění ze dne na den, stahuje GitHub (.github/workflows/data.yml)
a nezávisí na tom, jestli je počítač zapnutý. Tenhle skript si je vezme, jakmile
je počítač k dispozici:

  1) stáhne větev `data-obnova` (bez sítě se nestane nic),
  2) u každého zdroje porovná datum stažení v cloudu a u nás; převezme jen
     novější (starší nebo stejně staré data nepřepíše),
  3) projede plný audit dat; když neprojde, vrátí původní soubory,
  4) přestaví TESTOVACÍ appku. Engine (web-app/pokemon_tracker_app.html) se
     nepřepisuje a nespouští se žádné testy ani se nic nevrací ze zálohy, takže
     rozdělaná práce zůstane, jak je.

Do produkce (publish/) tenhle skript nesahá.

Spuštění:   python tools/prevzit_z_cloudu.py
Jen zjistit: python tools/prevzit_z_cloudu.py --jen-zjistit
Jako funkce: from prevzit_z_cloudu import prevzit  (viz tools/audit_zaloha.py)
"""
import datetime
import io
import json
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data"
LOG = ROOT / "zalohy" / "cloud.txt"
ZALOHA = ROOT / "zalohy" / "cloud_pred_prevzetim"
VETEV = "origin/data-obnova"
NOCNI_ULOHA = "PokemonTracker - kontrola a zaloha"

# zdroj -> soubory, které k němu patří (první nese datum stažení)
ZDROJE = {
    "akce": ["events.json"],
    "meta": ["meta.json", "poradi_historie.json"],
    "dmax": ["dmax.json"],
    "hub": ["hub.json"],
    "raketa": ["raketa.json"],
}
# Skripty, které cloud spouští. Cloud je bere z `main` — co se tu změní a
# nepošle se, tam poběží dál ve staré podobě.
SKRIPTY_CLOUDU = ["tools/build_events.py", "tools/build_meta.py", "tools/build_dmax.py",
                  "tools/build_hub.py", "tools/build_raketa.py", "tools/leekduck_okna.py",
                  "tools/audit_data.py"]
# Cloud má o den starou data jen tehdy, když dnes něco selhalo — do téhle
# doby se jeho výsledek bere jako čerstvý a vlastní stahování se dá vynechat.
CERSTVE_HODIN = 20

# Úloha běží přes pythonw (bez okna). Podproces bez tohohle příznaku by si
# otevřel vlastní okno konzole a při každém spuštění by na plochu blikla.
BEZ_OKNA = getattr(subprocess, "CREATE_NO_WINDOW", 0)


def zapis(text):
    radek = "%s  %s" % (datetime.datetime.now().strftime("%Y-%m-%d %H:%M"), text)
    try:
        LOG.parent.mkdir(parents=True, exist_ok=True)
        with LOG.open("a", encoding="utf-8") as f:
            f.write(radek + "\n")
    except OSError:
        pass
    if sys.stdout is not None:
        try:
            print(text)
        except Exception:
            pass


def git(*args, timeout=120):
    h = subprocess.run(["git", *args], cwd=str(ROOT), capture_output=True, timeout=timeout,
                       creationflags=BEZ_OKNA)
    return h.returncode, h.stdout.decode("utf-8", errors="replace")


def datum(obj):
    """Datum stažení z `_meta` souboru (někde `stazeno`, jinde `staženo`)."""
    meta = (obj or {}).get("_meta") if isinstance(obj, dict) else None
    meta = meta or {}
    return str(meta.get("stazeno") or meta.get("staženo") or "")


def cti_json(text):
    try:
        return json.loads(text)
    except (ValueError, TypeError):
        return None


def nocni_uloha_bezi():
    """Za běhu noční úlohy se do dat nesahá — přepisuje je i testovací appku."""
    try:
        h = subprocess.run(
            ["powershell", "-NoProfile", "-NonInteractive", "-Command",
             "(Get-ScheduledTask -TaskName '%s' -ErrorAction SilentlyContinue).State" % NOCNI_ULOHA],
            capture_output=True, timeout=60, creationflags=BEZ_OKNA)
        return h.stdout.decode("utf-8", errors="replace").strip() == "Running"
    except (OSError, subprocess.SubprocessError):
        return False


def stahni_vetev():
    """Vrátí (stav z cloudu, text souborů) nebo (None, None) bez sítě / bez větve."""
    try:
        rc, _ = git("fetch", "--quiet", "--depth=1", "origin", "data-obnova:refs/remotes/origin/data-obnova",
                    "--force", timeout=120)
    except (OSError, subprocess.SubprocessError):
        return None, None
    if rc != 0:
        return None, None
    rc, txt = git("show", VETEV + ":data/_cloud.json")
    stav = cti_json(txt) if rc == 0 else None
    if not stav:
        return None, None
    soubory = {}
    for jmena in ZDROJE.values():
        for j in jmena:
            rc, t = git("show", VETEV + ":data/" + j)
            if rc == 0:
                soubory[j] = t
    return stav, soubory


def cerstve(stav):
    """Zdroje, které cloud při posledním běhu stáhl v pořádku a nedávno."""
    try:
        beh = datetime.datetime.strptime(stav["beh"], "%Y-%m-%dT%H:%M:%SZ").replace(
            tzinfo=datetime.timezone.utc)
    except (KeyError, ValueError):
        return set()
    if (datetime.datetime.now(datetime.timezone.utc) - beh) > datetime.timedelta(hours=CERSTVE_HODIN):
        return set()
    return {z for z, v in (stav.get("kroky") or {}).items() if v == "success"}


def vyber(stav, soubory):
    """Co se z cloudu převezme: {zdroj: [soubory]}."""
    ok = {z for z, v in (stav.get("kroky") or {}).items() if v == "success"}
    cloud_beh = None
    try:
        cloud_beh = datetime.datetime.strptime(stav["beh"], "%Y-%m-%dT%H:%M:%SZ").replace(
            tzinfo=datetime.timezone.utc).timestamp()
    except (KeyError, ValueError):
        pass
    bere = {}
    for zdroj, jmena in ZDROJE.items():
        hlavni = jmena[0]
        if hlavni not in soubory:
            continue
        c = datum(cti_json(soubory[hlavni]))
        mistni_cesta = DATA / hlavni
        m = datum(cti_json(mistni_cesta.read_text(encoding="utf-8"))) if mistni_cesta.exists() else ""
        if not c:
            continue
        novejsi = c > m
        # Stejný den: cloud vyhrává jen tehdy, když běžel později než my
        # a data se opravdu liší.
        stejny_den_novejsi = (c == m and zdroj in ok and cloud_beh is not None
                              and cloud_beh > mistni_cesta.stat().st_mtime
                              and soubory[hlavni].strip() != mistni_cesta.read_text(encoding="utf-8").strip())
        if novejsi or stejny_den_novejsi:
            bere[zdroj] = [j for j in jmena if j in soubory]
    return bere


def skripty_nesedi():
    """Skripty, které se u nás liší od `main` — cloud je spouští ve staré podobě."""
    rc, _ = git("fetch", "--quiet", "--depth=1", "origin", "main", timeout=120)
    if rc != 0:
        return []
    rc, out = git("diff", "--name-only", "FETCH_HEAD", "--", *SKRIPTY_CLOUDU)
    return [x for x in out.splitlines() if x.strip()] if rc == 0 else []


def spust(prikaz, timeout=900):
    h = subprocess.run(prikaz, cwd=str(ROOT), capture_output=True, timeout=timeout,
                       creationflags=BEZ_OKNA)
    return h.returncode, (h.stdout + h.stderr).decode("utf-8", errors="replace")


def prevzit(jen_zjistit=False, prestavet_test=True):
    """Vrátí {"prevzato": [zdroje], "cerstve": [zdroje], "stav": text}.

    `cerstve` jsou zdroje, které cloud nedávno stáhl v pořádku — noční úloha je
    nemusí stahovat znovu. Prázdné, když cloud není k dispozici.
    """
    vysl = {"prevzato": [], "cerstve": [], "stav": ""}
    stav, soubory = stahni_vetev()
    if not stav:
        vysl["stav"] = "cloud nedostupný (bez sítě nebo větev data-obnova ještě není)"
        zapis("cloud: " + vysl["stav"])
        return vysl
    vysl["cerstve"] = sorted(cerstve(stav))
    selhalo = sorted(z for z, v in (stav.get("kroky") or {}).items() if v != "success")
    bere = vyber(stav, soubory)
    vysl["stav"] = "cloud z %s; převzít: %s%s" % (
        stav.get("beh", "?"), ", ".join(sorted(bere)) or "nic nového",
        ("; v cloudu selhalo: " + ", ".join(selhalo)) if selhalo else "")
    if jen_zjistit or not bere:
        zapis("cloud: " + vysl["stav"])
        return vysl

    # záloha toho, co se přepíše — kdyby audit neprošel
    shutil.rmtree(ZALOHA, ignore_errors=True)
    ZALOHA.mkdir(parents=True, exist_ok=True)
    zasazene = []
    for zdroj, jmena in bere.items():
        for j in jmena:
            if (DATA / j).exists():
                shutil.copy2(DATA / j, ZALOHA / j)
            tmp = DATA / (j + ".cloud")
            tmp.write_text(soubory[j], encoding="utf-8", newline="")
            tmp.replace(DATA / j)
            zasazene.append(j)

    rc, vystup = spust([sys.executable, "tools/audit_data.py"])
    if rc != 0:
        for j in zasazene:
            if (ZALOHA / j).exists():
                shutil.copy2(ZALOHA / j, DATA / j)
        zapis("cloud: CHYBA — audit dat po převzetí neprošel, vráceno: " + ", ".join(zasazene))
        zapis("       " + " | ".join(vystup.strip().splitlines()[-4:])[:300])
        vysl["stav"] = "audit po převzetí neprošel, data vrácena"
        return vysl

    vysl["prevzato"] = sorted(bere)
    if "akce" in bere:
        # TEST appka čte `events.json` vedle sebe (viz akce_denne.py).
        (ROOT / "web-app" / "events.json").write_text(
            (DATA / "events.json").read_text(encoding="utf-8"), encoding="utf-8", newline="")
    if prestavet_test:
        rc, vystup = spust([sys.executable, "tools/sync_reference.py", "--test"])
        if rc != 0:
            zapis("cloud: POZOR — data převzata, ale testovací appka se nepřestavila: "
                  + " | ".join(vystup.strip().splitlines()[-3:])[:300])
    zapis("cloud: převzato %s (cloud z %s)" % (", ".join(sorted(bere)), stav.get("beh", "?")))
    nesedi = skripty_nesedi()
    if nesedi:
        zapis("cloud: skripty, které se liší od GitHubu (cloud je spouští ve staré podobě): "
              + ", ".join(nesedi))
    return vysl


def main():
    if nocni_uloha_bezi():
        zapis("cloud: noční úloha právě běží, převzetí odloženo")
        return 0
    vysl = prevzit(jen_zjistit="--jen-zjistit" in sys.argv)
    return 1 if vysl["stav"].startswith("audit po převzetí neprošel") else 0


if __name__ == "__main__":
    sys.exit(main())

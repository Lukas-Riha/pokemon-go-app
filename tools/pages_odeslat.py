# -*- coding: utf-8 -*-
"""Odeslání souborů na větev `gh-pages` (GitHub Pages) odkudkoli.

Dřív se do `gh-pages` posílalo `git subtree push`. Ten skládá historii větve
z historie `main`, takže jakmile do větve přišel commit odjinud (třeba z cloudu,
který obnovuje akce, i když je počítač vypnutý), další `subtree push` skončil
chybou „non-fast-forward“ a nasazení se zasekla.

Tenhle nástroj do větve vždy přidá commit nad její AKTUÁLNÍ konec: stáhne si
čerstvý stav větve, změní jen to, co má, a pošle to normálním pushem (bez
force). Počítač i cloud se tak můžou střídat v libovolném pořadí. Při souběhu
se push zopakuje nad novým koncem.

Režimy:
  python tools/pages_odeslat.py --akce [soubor]   jen events.json
                                                  (výchozí publish/events.json)
  python tools/pages_odeslat.py --vse             celý obsah publish/ (nasazení
                                                  appky; events.json zůstane
                                                  novější z obou)
  --nanecisto    udělá všechno kromě pushe
  --remote URL   kam posílat (výchozí: PAGES_REMOTE z prostředí, jinak origin)
  --zprava TEXT  text commitu

Pojistky pro events.json (stejné jako v tools/akce_denne.py): musí jít přečíst,
musí v něm být akce se jmény a nesmí být podezřele chudší než ten na Pages.
Starší soubor nikdy nepřepíše novější.

Do `main` ani jinam nesahá, mění jen větev gh-pages.
"""
import argparse
import datetime
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PUBLISH = ROOT / "publish"
VETEV = "gh-pages"
AKCE = "events.json"
# O kolik smí nový rozpis zhubnout oproti tomu na Pages (viz akce_denne.py).
MIN_PODIL = 0.6
POKUSU = 3

BEZ_OKNA = getattr(subprocess, "CREATE_NO_WINDOW", 0)


def zprava(text):
    print(text)


def schovat(text, remote):
    """Do výpisu se nesmí dostat přístupový token z adresy."""
    if remote:
        text = text.replace(remote, "<remote>")
    return re.sub(r"://[^/@\s]+@", "://***@", text)


def git(args, cwd, remote="", timeout=300):
    env = dict(os.environ, GIT_TERMINAL_PROMPT="0")
    h = subprocess.run(["git"] + args, cwd=str(cwd), capture_output=True,
                       timeout=timeout, env=env, creationflags=BEZ_OKNA)
    text = (h.stdout + h.stderr).decode("utf-8", errors="replace")
    return h.returncode, schovat(text, remote)


def smazat_strom(cesta):
    """Na Windows jsou soubory v .git jen pro čtení; bez tohohle rmtree padá."""
    def _chyba(fn, p, _exc):
        os.chmod(p, stat.S_IWRITE)
        fn(p)
    shutil.rmtree(cesta, onerror=_chyba)


def razitko(obsah):
    """Čas stažení rozpisu: nejnovější `ziskano` z akcí, jinak datum z _meta."""
    try:
        d = json.loads(obsah.decode("utf-8"))
    except Exception:
        return ""
    nejnovejsi = ""
    for e in d.get("events") or []:
        try:
            z = str((e[8].get("zdroj") or {}).get("ziskano") or "")
        except Exception:
            z = ""
        if z > nejnovejsi:
            nejnovejsi = z
    return nejnovejsi or str((d.get("_meta") or {}).get("stazeno") or "")


def zkontrolovat_akce(nove, stare):
    """Vrátí text chyby, nebo None, když je rozpis v pořádku."""
    try:
        d = json.loads(nove.decode("utf-8"))
    except Exception:
        return "rozpis akcí jde špatně přečíst"
    akce = d.get("events") if isinstance(d, dict) else None
    if not akce:
        return "rozpis akcí je prázdný"
    if any(not (e and e[0]) for e in akce):
        return "v rozpisu je akce bez jména"
    if stare:
        try:
            pred = len(json.loads(stare.decode("utf-8")).get("events") or [])
        except Exception:
            pred = 0
        if pred and len(akce) < pred * MIN_PODIL:
            return "akcí je najednou %d místo %d, vypadá to na rozbitý zdroj" % (len(akce), pred)
    return None


def identita():
    """Dočasný klon nemá nastaveného autora; bere se stejný jako v projektu
    (commity akcí tam byly pod ním i dřív). V cloudu je to bot GitHubu."""
    if os.environ.get("GITHUB_ACTIONS"):
        return ["-c", "user.name=github-actions[bot]",
                "-c", "user.email=41898282+github-actions[bot]@users.noreply.github.com"]
    jmeno = git(["config", "user.name"], ROOT)[1].strip() or "pokemon-go-planner"
    email = git(["config", "user.email"], ROOT)[1].strip() or "noreply@users.noreply.github.com"
    return ["-c", "user.name=" + jmeno, "-c", "user.email=" + email]


def klonovat(remote, cil):
    kod, vystup = git(["clone", "--quiet", "--depth", "1", "--branch", VETEV,
                       "--single-branch", remote, str(cil)], tempfile.gettempdir(), remote)
    return kod == 0, vystup


def pripravit(klon, soubory, uplne):
    """Přepíše obsah klonu. Vrací (chyba, poznámky)."""
    poznamky = []
    stare_akce = (klon / AKCE).read_bytes() if (klon / AKCE).exists() else None
    nove_akce = soubory.get(AKCE)
    if nove_akce is not None:
        chyba = zkontrolovat_akce(nove_akce, stare_akce)
        if chyba:
            return chyba, poznamky
        if stare_akce and razitko(stare_akce) > razitko(nove_akce):
            # Na Pages je čerstvější rozpis (poslal ho cloud nebo jiný běh).
            soubory = dict(soubory)
            soubory[AKCE] = stare_akce
            poznamky.append("na Pages je novější rozpis akcí, ten se nechává")
    if uplne:
        for p in sorted(klon.rglob("*"), reverse=True):
            rel = p.relative_to(klon)
            if rel.parts and rel.parts[0] == ".git":
                continue
            if p.is_file() and rel.as_posix() not in soubory:
                p.unlink()
            elif p.is_dir() and not any(p.iterdir()):
                p.rmdir()
    for rel, obsah in soubory.items():
        cil = klon / rel
        cil.parent.mkdir(parents=True, exist_ok=True)
        cil.write_bytes(obsah)
    return None, poznamky


def odeslat(remote, soubory, uplne, text, nanecisto=False):
    """Vrátí (kód, výpis): 0 = odesláno nebo beze změny, 1 = chyba."""
    autor = identita()
    for pokus in range(1, POKUSU + 1):
        tmp = Path(tempfile.mkdtemp(prefix="pages_"))
        try:
            klon = tmp / "klon"
            ok, vystup = klonovat(remote, klon)
            if not ok:
                return 1, "CHYBA: větev %s se nepodařilo stáhnout\n%s" % (VETEV, vystup[-600:])
            chyba, poznamky = pripravit(klon, soubory, uplne)
            if chyba:
                return 1, "CHYBA: %s, nic se neposílá" % chyba
            git(["add", "-A"], klon, remote)
            kod, _ = git(["diff", "--cached", "--quiet"], klon, remote)
            if kod == 0:
                return 0, "\n".join(poznamky + ["Pages: beze změny, nic k odeslání"])
            if nanecisto:
                _, st = git(["diff", "--cached", "--stat"], klon, remote)
                return 0, "\n".join(poznamky + ["NANEČISTO (neposílá se):", st.strip()])
            kod, vystup = git(autor + ["commit", "--quiet", "-m", text], klon, remote)
            if kod != 0:
                return 1, "CHYBA: commit spadl\n" + vystup[-600:]
            kod, vystup = git(["push", "--quiet", "origin", "HEAD:refs/heads/" + VETEV],
                              klon, remote)
            if kod == 0:
                return 0, "\n".join(poznamky + ["Pages: odesláno (větev %s)" % VETEV])
            if pokus == POKUSU:
                return 1, "CHYBA: push na %s spadl\n%s" % (VETEV, vystup[-800:])
            # Mezitím přibyl commit odjinud — znovu nad novým koncem.
        finally:
            smazat_strom(tmp)
    return 1, "CHYBA: odeslání se nepovedlo"


def vyrobit_soubory(vse, soubor):
    if vse:
        if not PUBLISH.is_dir():
            return None, "chybí složka publish/"
        out = {}
        for p in sorted(PUBLISH.rglob("*")):
            rel = p.relative_to(PUBLISH)
            if p.is_file() and rel.parts[0] != ".git":
                out[rel.as_posix()] = p.read_bytes()
        if AKCE not in out:
            return None, "v publish/ chybí events.json"
        return out, None
    cesta = Path(soubor) if soubor else PUBLISH / AKCE
    if not cesta.is_absolute():
        cesta = ROOT / cesta
    if not cesta.exists():
        return None, "nenašel jsem %s" % cesta
    return {AKCE: cesta.read_bytes()}, None


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    skupina = ap.add_mutually_exclusive_group(required=True)
    skupina.add_argument("--akce", nargs="?", const="", metavar="SOUBOR")
    skupina.add_argument("--vse", action="store_true")
    ap.add_argument("--nanecisto", action="store_true")
    ap.add_argument("--remote", default="")
    ap.add_argument("--zprava", default="")
    a = ap.parse_args(argv)

    remote = a.remote or os.environ.get("PAGES_REMOTE", "")
    if not remote:
        kod, vystup = git(["remote", "get-url", "origin"], ROOT)
        if kod != 0:
            zprava("CHYBA: chybí remote 'origin'")
            return 1
        remote = vystup.strip()
    soubory, chyba = vyrobit_soubory(a.vse, a.akce)
    if chyba:
        zprava("CHYBA: " + chyba)
        return 1
    if a.zprava:
        text = a.zprava
    elif a.vse:
        text = "appka " + datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
    elif os.environ.get("GITHUB_ACTIONS"):
        text = "akce z cloudu " + datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    else:
        text = "akce " + datetime.datetime.now().strftime("%Y-%m-%d")
    kod, vystup = odeslat(remote, soubory, a.vse, text, a.nanecisto)
    zprava(vystup)
    return kod


if __name__ == "__main__":
    sys.exit(main())

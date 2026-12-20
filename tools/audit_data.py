# -*- coding: utf-8 -*-
"""Kontrola integrity dat. Pustit po každém obnovení zdrojů.

Smysl: až přibude nová generace pokémonů, tenhle skript řekne, co se rozbilo,
místo aby appka tiše počítala nesmysly. Každá kontrola je invariant, který
musí platit vždycky — ne jen dnes.

Spuštění:  python tools/audit_data.py
Návratový kód 1 = něco neplatí.

S `--bez-enginu` se přeskočí kontroly, které čtou appku (web-app/): cloudová
obnova dat na GitHubu má jen její starší, zveřejněnou kopii a ta by nová data
shodila kvůli tabulce, která v ní ještě není. Plný audit pak poběží na počítači,
až si čerstvá data převezme.
"""
import io
import json
import re
import sys
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
chyby = []
varovani = []


def nacti(jmeno):
    return json.load(io.open(ROOT / "data" / jmeno, encoding="utf-8"))


def chyba(kde, text):
    chyby.append("%-22s %s" % (kde, text))


def varuj(kde, text):
    varovani.append("%-22s %s" % (kde, text))


dex = nacti("pokedex.json")
moves = nacti("moves.json")
meta = nacti("meta.json")
ref = nacti("reference.json")

species = dex["species"]
cpm = {float(k): v for k, v in dex["cpm"].items()}
powerup = dex["powerup"]
mega = dex["mega"]
chart = ref["typeChart"]
typy = set(chart)

# ---------------------------------------- staty proti druhému zdroji
# pokedex.json je z pogoapi, PvPoke gamemaster je nezávislý mirror téhož
# game masteru. Když se rozejdou, jeden z nich je rozbitý — a appka počítá
# ze statů úplně všechno (CP, stat product, DPS). Tahle kontrola je pojistka
# proti tichému špatnému obnovení dat.
#
# POZOR na názvy forem: PvPoke píše meowth_galarian, pogoapi meowth-galar.
# Bez převodu vyjde přes čtyřicet „neshod", které žádné nejsou — jen se
# porovnávají dva různé druhy.
FORMY = (("-alolan", "-alola"), ("-galarian", "-galar"),
         ("-hisuian", "-hisui"), ("-paldean", "-paldea"))
try:
    gm = json.load(io.open(ROOT / "data" / "raw" / "pvpoke_gamemaster.json",
                           encoding="utf-8"))
except Exception as e:  # zdroj nemusí být stažený, to není chyba dat
    gm = None
    varuj("staty", "PvPoke gamemaster není k dispozici (%s) — křížová"
                   " kontrola statů se přeskočila" % e)

if gm:
    gm_staty = {}
    for e in gm.get("pokemon", []):
        st = e.get("baseStats") or {}
        if not st:
            continue
        k = (e.get("speciesId") or "").replace("_", "-")
        for od, na in FORMY:
            k = k.replace(od, na)
        if k.endswith("-shadow"):
            continue        # shadow je týž druh, jen s multiplikátorem
        gm_staty[k] = (st.get("atk"), st.get("def"), st.get("hp"))

    porovnano = 0
    for klic, v in species.items():
        g = gm_staty.get(klic)
        if not g:
            continue        # formu zná jen jeden zdroj — to samo o sobě chyba není
        porovnano += 1
        if (v[3], v[4], v[5]) != g:
            chyba("staty", "%s: pogoapi %s/%s/%s vs PvPoke %s/%s/%s"
                  % (klic, v[3], v[4], v[5], g[0], g[1], g[2]))
    if porovnano < 800:
        varuj("staty", "porovnalo se jen %d druhů — mapování forem se nejspíš"
                       " rozešlo se zdrojem" % porovnano)

# ------------------------------------------------ mega: seznam musí sedět s hrou
# Prioritu megy si appka počítá sama ze statů mega formy, takže tenhle seznam
# už nic neřídí — musí ale odpovídat hře, protože z něj jde "má tenhle druh
# vůbec megu". Ručně psaný byl a drifty nikdo nehlídal, proto se generuje
# z pokédexu (tools/augment_reference.py) a tady se to ověří.
ohodnocene = set()
for e in ref.get("megaEvolutions", []):
    ohodnocene.add(str(e.get("pokemon", "")).lower().replace(" ", "").replace("'", ""))
for klic in mega:
    zaklad = klic.split("-")[0]
    if zaklad not in ohodnocene and klic not in ohodnocene:
        varuj("mega", "%s má mega formu, ale není v ohodnoceném seznamu"
                      " (reference.json) — appka u něj prioritu neodhaduje"
                      " a nic kvůli ní nedrží" % klic)

# ---------------------------------------------------------------- typová tabulka
if len(typy) != 18:
    chyba("typeChart", "má %d typů, čekáno 18" % len(typy))
for a in chart:
    chybi = typy - set(chart[a])
    if chybi:
        chyba("typeChart", "%s nemá hodnotu proti %s" % (a, ", ".join(sorted(chybi))))
    for d, v in chart[a].items():
        if v not in (0.390625, 0.3906, 0.625, 1.0, 1.6):
            chyba("typeChart", "%s->%s má nečekaný násobek %r" % (a, d, v))

# ---------------------------------------------------------------- druhy
bez_typu = 0
vetvene = []   # druhy s víc než jednou možnou evolucí (Eevee, Ralts, Tyrogue…)
for k, e in species.items():
    if len(e) != 11:
        chyba("species", "%s má %d polí, čekáno 11" % (k, len(e)))
        continue
    # Poslední pole je souhrn zdrojů shiny: součet bitů (wild 1, raid 2,
    # vejce 4, výzkum 8, evoluce 16, photobomb 32), 0 = shiny zatím není,
    # 64 = shiny je, ale zdroj neuvádí odkud, -1 = zdroj na ten druh ještě
    # nedosáhl. Viz SHINY_ZDROJE v tools/build_pokedex.py.
    SHINY_MAX_BITY = 63
    SHINY_BEZ_ZDROJE = 64
    _id, jmeno, ts, atk, dfn, sta, evolvuje, final, vzacnost, candy, shiny = e
    if (not isinstance(shiny, int)
            or not (shiny == -1 or shiny == SHINY_BEZ_ZDROJE
                    or 0 <= shiny <= SHINY_MAX_BITY)):
        chyba("species", "%s má nesmyslný příznak shiny %r" % (k, shiny))
    if not jmeno:
        chyba("species", "%s nemá jméno" % k)
    if not ts:
        bez_typu += 1
    for t in ts:
        if t not in typy:
            chyba("species", "%s má neznámý typ %r" % (k, t))
    for nazev, v in (("útok", atk), ("obrana", dfn), ("HP", sta)):
        if not isinstance(v, int) or v <= 0 or v > 600:
            chyba("species", "%s má nesmyslný %s: %r" % (k, nazev, v))
    if evolvuje not in (0, 1):
        chyba("species", "%s má evolvuje=%r" % (k, evolvuje))
    if final and final not in species:
        chyba("species", "%s ukazuje na neexistující finální evoluci %r" % (k, final))
    if evolvuje == 1 and not final:
        vetvene.append(k)
    if evolvuje == 0 and final and final != k:
        varuj("species", "%s se nevyvíjí, ale ukazuje na %s" % (k, final))
    if vzacnost not in ("", "L", "M", "U"):
        chyba("species", "%s má neznámou vzácnost %r" % (k, vzacnost))
    if candy and (not isinstance(candy, int) or candy < 0):
        chyba("species", "%s má nesmyslnou cenu evoluce %r" % (k, candy))
if bez_typu:
    chyba("species", "%d druhů nemá ani jeden typ" % bez_typu)

# evoluční řetězce nesmí cyklit
for k, e in species.items():
    videno, kur = set(), k
    while kur and species.get(kur) and species[kur][7]:
        if kur in videno:
            chyba("species", "evoluční cyklus u %s" % k)
            break
        videno.add(kur)
        dalsi = species[kur][7]
        if dalsi == kur:
            break
        kur = dalsi

# ---------------------------------------------------------------- CPM a ceny
urovne = sorted(cpm)
if urovne[0] != 1.0:
    chyba("cpm", "nezačíná na L1, ale na L%s" % urovne[0])
if urovne[-1] < 50:
    chyba("cpm", "končí na L%s — hra jde do L50" % urovne[-1])
for a, b in zip(urovne, urovne[1:]):
    if round(b - a, 3) != 0.5:
        chyba("cpm", "díra mezi L%s a L%s" % (a, b))
    if cpm[b] <= cpm[a]:
        chyba("cpm", "CPM neroste mezi L%s a L%s" % (a, b))
if abs(cpm.get(40.0, 0) - 0.79030001) > 1e-6:
    chyba("cpm", "L40 = %r, čekáno 0.79030001" % cpm.get(40.0))
if abs(cpm.get(50.0, 0) - 0.8403) > 5e-5:
    chyba("cpm", "L50 = %r, čekáno 0.8403" % cpm.get(50.0))

pu_urovne = sorted(r[0] for r in powerup)
for u in pu_urovne:
    if u not in cpm:
        chyba("powerup", "cena z L%s, ale ten level v CPM není" % u)
for a, b in zip(pu_urovne, pu_urovne[1:]):
    if round(b - a, 3) != 0.5:
        chyba("powerup", "díra v cenách mezi L%s a L%s" % (a, b))
for u, prach, bonbon, xl in powerup:
    if prach <= 0 or bonbon < 0 or xl < 0:
        chyba("powerup", "nesmyslná cena na L%s: %r" % (u, (prach, bonbon, xl)))
    if u >= 40 and xl == 0 and bonbon == 0:
        varuj("powerup", "L%s nestojí ani bonbón" % u)
# nad L40 se platí XL bonbóny, ne obyčejné — kdyby to zdroj otočil, je to vidět
nad40 = [r for r in powerup if r[0] >= 40]
if nad40 and any(r[2] > 0 for r in nad40):
    varuj("powerup", "nad L40 se objevily obyčejné bonbóny — zkontroluj zdroj")

# ---------------------------------------------------------------- mega
for k, formy in mega.items():
    if k not in species:
        chyba("mega", "mega forma pro neznámý druh %r" % k)
    for m in formy:
        # Schéma (viz _meta.schema_mega): jméno, atk, def, sta, [typy],
        # mega_energie, Mega|Primal, mega_energie_poprvé. Osmé pole přibylo
        # s cenou prvního přeměnění — audit do teď čekal sedm a hlásil
        # chybu u všech 48 záznamů.
        # Devátá položka (0/1) říká, jestli formu veze jen herní soubor.
        # Starší záznamy ji nemají, proto 8 i 9.
        if len(m) not in (8, 9):
            chyba("mega", "%s: záznam má %d polí, čekáno 8 nebo 9" % (k, len(m)))
            continue
        for t in m[4]:
            if t not in typy:
                chyba("mega", "%s: neznámý typ %r" % (k, t))
        if m[6] not in ("Mega", "Primal"):
            chyba("mega", "%s: neznámý druh evoluce %r" % (k, m[6]))
        if not (m[1] > 0 and m[2] > 0 and m[3] > 0):
            chyba("mega", "%s: nesmyslné staty %r" % (k, m[1:4]))

# Chybějící mega se dřív našla jen okem — Mega Staraptor vyšel 19. 9. 2026
# a appka o něm mlčela ještě v listopadu. Zdroje, ze kterých se mega peče
# (pogoapi, herní GAME_MASTER), ho neměly ani jeden. PvPoke svůj gamemaster
# drží čerstvý a mega formy v něm značkuje, takže jeho seznam je nezávislá
# kontrola toho, co appce chybí. Je to varování, ne chyba: PvPoke může mít
# formu dřív, než je ve hře, a build se kvůli tomu zastavit nemá.
_pvp = ROOT / "data" / "raw" / "pvpoke_gamemaster.json"
if _pvp.exists():
    _pk = json.load(io.open(_pvp, encoding="utf-8")).get("pokemon") or []
    _chybi = set()
    for _p in _pk:
        _tags = _p.get("tags") or []
        if "mega" not in _tags and "primal" not in _tags:
            continue
        _zaklad = re.sub(r"_(mega|primal)(_[xy])?$", "", _p.get("speciesId") or "")
        if _zaklad and _zaklad in species and _zaklad not in mega:
            _chybi.add((_zaklad, _p.get("speciesName") or _zaklad))
    for _k, _jm in sorted(_chybi):
        varuj("mega", "%s zná PvPoke jako %s, ale v pokédexu mega forma není"
              " — dopiš ji do data/mega_doplnky.json" % (_k, _jm))

# ---------------------------------------------------------------- Mega Level 4
# Sloupec „Mega lvl“ v žebříčku mega říká 4 jen těm, které jsou v seznamu, a 3
# všem ostatním. Seznam vede ruční soubor a stárne: Super Max se zavádí po
# částech. Proto se hlídá, že jména sedí na mega z pokédexu a že žádná akce,
# která už začala a Super Max u nějaké megy hlásí, v seznamu nechybí.
_sm = dex.get("megaSuperMax") or {}
_sm_megy = _sm.get("megy") or []
_mega_jmena = {_m[0] for _f in mega.values() for _m in _f}
if not _sm_megy:
    chyba("megaSuperMax", "seznam mega s Mega Levelem 4 je prázdný — spusť build_pokedex.py")
if len(set(_sm_megy)) != len(_sm_megy):
    chyba("megaSuperMax", "seznam má duplicitní jména")
for _jm in _sm_megy:
    if _jm not in _mega_jmena:
        chyba("megaSuperMax", "%s je v seznamu Super Max, ale v pokédexu taková mega není" % _jm)
for _jm, _od in (_sm.get("od") or {}).items():
    if _jm not in _sm_megy:
        chyba("megaSuperMax", "datum `od` je u %s, která v seznamu Super Max není" % _jm)
    try:
        date.fromisoformat(str(_od))
    except ValueError:
        chyba("megaSuperMax", "datum `od` u %s není ve tvaru RRRR-MM-DD: %r" % (_jm, _od))
try:
    _udalosti = nacti("events.json").get("events") or []
except (OSError, ValueError):
    _udalosti = []
_dnes = date.today().isoformat()
_oznameno = {}
for _e in _udalosti:
    if str(_e[3] or "")[:10] > _dnes:
        continue          # akce ještě nezačala — Super Max je zatím jen slib
    for _jm in re.findall(r"((?:Mega|Primal) [A-Za-z' .\-]+?): Super Max Level", json.dumps(_e, ensure_ascii=False)):
        _oznameno.setdefault(_jm, _e[0])
for _jm, _akce in sorted(_oznameno.items()):
    if _jm not in _sm_megy:
        varuj("megaSuperMax", "akce %r hlásí Super Max u %s, ale v seznamu není"
              " — dopiš ji do data/mega_super_max.json" % (_akce, _jm))

# ---------------------------------------------------------------- shiny Max forem
# Ve Vyhledávání má přepínač shiny jen ta Dynamax/Gigantamax forma, u které Hub
# shiny vede (shiny druhu o formě nic neříká). Údaj stahuje build_dmax.py po
# formách; bez něj by přepínač nebyl u žádné. Hodnota je datum vydání, True
# (vydáno, datum Hub neříká) nebo False (ve hře není).
try:
    _dmax_shiny = nacti("dmax.json").get("shiny") or {}
except (OSError, ValueError):
    _dmax_shiny = {}
if not _dmax_shiny:
    chyba("dmax shiny", "chybí shiny stav Max forem — spusť python tools/build_dmax.py --shiny")
for _druh, _formy in _dmax_shiny.items():
    for _forma, _v in _formy.items():
        if _forma not in ("Dynamax", "Gigantamax"):
            chyba("dmax shiny", "%s: neznámá forma %r" % (_druh, _forma))
        elif not (_v is True or _v is False
                  or (isinstance(_v, str) and re.match(r"\d{4}-\d{2}-\d{2}$", _v))):
            chyba("dmax shiny", "%s %s: hodnota %r není datum ani ano/ne" % (_druh, _forma, _v))
# Ručně doplněné údaje (tam, kam Hubova databáze nedosáhne) musí mít aspoň dva
# zdroje z RŮZNÝCH webů — jeden zdroj nikdy není stoprocentní (Lukáš 12. 12. 2026).
try:
    _ruc = nacti("dmax_shiny_rucne.json")
except (OSError, ValueError):
    _ruc = {}
for _druh, _formy in _ruc.items():
    if _druh.startswith("_"):
        continue
    for _forma, _z in _formy.items():
        _v = _z.get("shiny")
        if not (_v is True or _v is False
                or (isinstance(_v, str) and re.match(r"\d{4}-\d{2}-\d{2}$", _v))):
            chyba("dmax shiny ručně", "%s %s: hodnota %r není datum ani ano/ne" % (_druh, _forma, _v))
        _weby = {re.sub(r"^https?://([^/]+)/.*$", r"\1", u) for u in _z.get("zdroje") or []}
        if len(_weby) < 2:
            chyba("dmax shiny ručně", "%s %s: ruční údaj má zdroje jen z %d webu — chtějí se aspoň dva"
                  % (_druh, _forma, len(_weby)))
_gmax_bez = [k for k in (dex.get("gmax") or [])
             if not any(_f.get("Gigantamax") is not None for _d, _f in _dmax_shiny.items()
                        if _d.lower() == dex["species"].get(k, [0, ""])[1].lower())]
if _gmax_bez:
    varuj("dmax shiny", "u %d druhů s Gigantamaxem Hub shiny stav nenese: %s"
          % (len(_gmax_bez), ", ".join(sorted(_gmax_bez))))

# ---------------------------------------------------------------- ikony Gigantamaxu
# Herní ikona Gigantamaxu je v mirroru PokeMiners jen u části druhů; ostatní se
# kreslí z obrázku Pokémon HOME, jehož číslo drží tabulka GMAX_HOME v enginu.
# Druh s Gigantamaxem, který v ní chybí, by se ukázal jako obyčejný sprite
# druhu (Lukáš 12. 12. 2026) — po přidání druhu do pokedex.json `gmax` spusť
# python tools/refresh_gmax_ikony.py.
if "--bez-enginu" not in sys.argv:
    _engine = io.open(ROOT / "web-app" / "pokemon_tracker_app.html", encoding="utf-8").read()
    _blok = re.search(r"// === GMAX HOME BEGIN ===(.*?)// === GMAX HOME END ===", _engine, re.S)
    if not _blok:
        chyba("gmax ikony", "v enginu chybí tabulka GMAX_HOME (značky GMAX HOME BEGIN/END)")
    else:
        _mam = set(int(k) for k in re.findall(r"(\d+):\s*\d+", _blok.group(1)))
        _chybi = [k for k in (dex.get("gmax") or []) if species.get(k, [0])[0] not in _mam]
        if _chybi:
            chyba("gmax ikony", "druhy s Gigantamaxem bez obrázku HOME: %s — spusť"
                  " python tools/refresh_gmax_ikony.py" % ", ".join(sorted(_chybi)))

# ---------------------------------------------------------------- útoky
fastN, fast = moves["fastNames"], moves["fast"]
chN, ch = moves["chargedNames"], moves["charged"]
if len(fastN) != len(fast):
    chyba("moves", "rychlých jmen %d, hodnot %d" % (len(fastN), len(fast)))
if len(chN) != len(ch):
    chyba("moves", "nabitých jmen %d, hodnot %d" % (len(chN), len(ch)))
# Doba 0 ms není chyba, ale smluvená značka: takový útok zná jen PvPoke a herní
# data k němu dobu trvání nemají. Musí ale mít PvP hodnoty — jinak by byl
# k ničemu v raidu i v lize a v nabídce by jen zavazel.
pvpF, pvpC = moves.get("pvpFast") or [], moves.get("pvpCharged") or []
jen_pvp_f = jen_pvp_c = 0
for i, m in enumerate(fast):
    if m[0] not in typy:
        chyba("moves", "rychlý %s má neznámý typ %r" % (fastN[i], m[0]))
    if m[3] <= 0:
        jen_pvp_f += 1
        pv = pvpF[i] if i < len(pvpF) else None
        if not pv or pv[0] <= 0 or pv[1] <= 0:
            chyba("moves", "rychlý %s nemá raidovou dobu ANI použitelné PvP hodnoty (%r)"
                  % (fastN[i], pv))
    elif m[2] < 0:
        chyba("moves", "rychlý %s bere energii místo aby ji dával" % fastN[i])
for i, m in enumerate(ch):
    if m[0] not in typy:
        chyba("moves", "nabitý %s má neznámý typ %r" % (chN[i], m[0]))
    if m[3] <= 0:
        jen_pvp_c += 1
        pv = pvpC[i] if i < len(pvpC) else None
        if not pv or pv[0] <= 0 or pv[1] <= 0:
            chyba("moves", "nabitý %s nemá raidovou dobu ANI použitelné PvP hodnoty (%r)"
                  % (chN[i], pv))
    elif m[2] <= 0:
        varuj("moves", "nabitý %s nestojí energii (%r)" % (chN[i], m[2]))

# Jméno útoku je klíč, přes který se páruje sken z Calcy. Dva stejné názvy
# znamenají, že jeden z nich je nedosažitelný — přesně tak se sem omylem
# dostal druhý „Air Slash" s nulovou dobou a přebil ten pravý.
for jmena, kde in ((fastN, "rychlé"), (chN, "nabité")):
    videl = {}
    for n in jmena:
        k = str(n).strip().lower()
        videl[k] = videl.get(k, 0) + 1
    for k, kolik in videl.items():
        if kolik > 1:
            chyba("moves", "%s útoky mají %dx stejný název %r" % (kde, kolik, k))

if jen_pvp_f or jen_pvp_c:
    varuj("moves", "jen s PvP hodnotami: %d rychlých, %d nabitých "
          "(herní data k nim nemají dobu trvání, do raidů se nepočítají)"
          % (jen_pvp_f, jen_pvp_c))

# Útok, který je v herním learnsetu, musí jít v appce vybrat. Tohle je jediná
# kontrola, která sáhne do syrových dat — a je tu proto, že přesně tady vznikla
# tichá ztráta: pogoapi vedl Psywave, Metal Sound a Sand Attack mezi NABITÝMI
# útoky, i když energii dávají, takže je appka neznala jako rychlé. Lapras je
# v learnsetu měl, v nabídce ne, a ručně se zadat nedaly. 66 druhů.
RAW = ROOT / "data" / "raw"
syrove = RAW / "current_pokemon_moves.json"
if syrove.exists():
    # Některá jména zdroj slepil do jednoho slova ("Futuresight") a sestavení
    # je opravuje. Audit musí porovnávat totéž, jinak hlásí ztrátu útoku,
    # který se jen správně přejmenoval. Mapa se bere ze sestavení, aby
    # existovala jen jednou.
    import importlib.util
    _spec = importlib.util.spec_from_file_location("bm", ROOT / "tools" / "build_moves.py")
    _bm = importlib.util.module_from_spec(_spec)
    _spec.loader.exec_module(_bm)
    OPRAVY = {k.strip().lower(): v for k, v in getattr(_bm, "JMENO_OPRAVY", {}).items()}

    fastSet = {n.strip().lower() for n in fastN}
    chSet = {n.strip().lower() for n in chN}
    ztracene = {}
    for zaznam in json.loads(syrove.read_text(encoding="utf-8")):
        for pole, kde in (("fast_moves", fastSet), ("elite_fast_moves", fastSet),
                          ("charged_moves", chSet), ("elite_charged_moves", chSet)):
            for jm in zaznam.get(pole) or []:
                jm = OPRAVY.get(str(jm).strip().lower(), jm)
                if str(jm).strip().lower() not in kde:
                    ztracene.setdefault(str(jm), set()).add(zaznam.get("pokemon_name", "?"))
    for jm in sorted(ztracene):
        druhu = ztracene[jm]
        # Když ten útok v datech JE, jen v druhém seznamu, je to špatné zařazení
        # a je to chyba. Když není nikde, je to jen díra ve zdroji.
        opacny = jm.strip().lower() in (chSet | fastSet)
        (chyba if opacny else varuj)(
            "moves",
            "%s zná %d druhů (%s), ale v appce %s"
            % (jm, len(druhu), ", ".join(sorted(druhu)[:3]),
               "je ve špatném seznamu" if opacny else "chybí"))

# Tataz akce pod obecnym i konkretnim nazvem. Zdroj akci nejdriv ohlasi
# bez druhu ("Super Mega Raid Day") a pozdeji ji prejmenuje ("Chandelure
# Super Mega Raid Day"); archiv si tu starou podobu pamatuje, takze
# v kalendari stala dvakrat pod sebou. Sestaveni to cisti — tohle hlida,
# ze se na to nezapomnelo.
try:
    _ev = json.loads((ROOT / "data" / "events.json").read_text(encoding="utf-8"))
except Exception:
    _ev = {}
_akce = _ev.get("events") or []
_podle = {}
for _e in _akce:
    _podle.setdefault((_e[1], _e[3], _e[4]), []).append((_e[0] or "").strip())
for _klic, _jmena in _podle.items():
    for _a in _jmena:
        for _b in _jmena:
            if _a == _b or not _a or not _b:
                continue
            if _a.endswith(_b) or _a.startswith(_b):
                varuj("akce", "%s a %s maji tyz termin i typ — vypada to na"
                      " jednu akci pod dvema nazvy" % (_a, _b))

bez_learnsetu = []
for k in species:
    l = moves["learn"].get(k) or moves["learn"].get(k.split("-")[0])
    if not l:
        bez_learnsetu.append(k)
        continue
    for idx in l[0] + l[2]:
        if idx >= len(fast):
            chyba("learn", "%s ukazuje na rychlý útok #%d, existuje jich %d" % (k, idx, len(fast)))
    for idx in l[1] + l[3]:
        if idx >= len(ch):
            chyba("learn", "%s ukazuje na nabitý útok #%d, existuje jich %d" % (k, idx, len(ch)))
    if not (l[0] + l[2]) or not (l[1] + l[3]):
        varuj("learn", "%s nemá rychlý nebo nabitý útok" % k)
for k in moves["learn"]:
    if k not in species and k.split("-")[0] not in species:
        varuj("learn", "sada útoků pro neznámý druh %r" % k)

# PvP hodnoty musí být na stejných indexech jako běžné
for jmeno, pole, zaklad in (("pvpFast", moves.get("pvpFast"), fast),
                            ("pvpCharged", moves.get("pvpCharged"), ch)):
    if pole is None:
        varuj("moves", "%s v datech chybí" % jmeno)
        continue
    if len(pole) != len(zaklad):
        chyba("moves", "%s má %d položek, ale útoků je %d" % (jmeno, len(pole), len(zaklad)))

# jména útoků z PvPoke se porovnávají po znormalizování na malá písmena
znameUtoky = set(str(n).lower().replace("_", " ") for n in fastN + chN)

# ---------------------------------------------------------------- ligy
for liga, tabulka in meta["leagues"].items():
    if not tabulka:
        chyba("meta", "liga %s je prázdná" % liga)
    nezname = [k for k in tabulka if k not in species and k.split("-")[0] not in species]
    if nezname:
        varuj("meta", "%s: %d druhů žebříčku není v pokédexu (%s%s)"
              % (liga, len(nezname), ", ".join(sorted(nezname)[:6]),
                 " …" if len(nezname) > 6 else ""))
    # schéma: klíč druhu -> [pořadí, skóre, jméno v PvPoke, doporučený moveset, útoky]
    #
    # Díry v pořadí se počítají přes OBĚ tabulky. Shadow varianty mají od
    # rozdělení žebříčků vlastní mapu, takže v běžné chybějí jejich místa —
    # a to je správně. Díra, kterou nevyplňuje ani shadow, je ale pořád
    # příznak, že se některý záznam nespároval s pokédexem.
    poradi = sorted([v[0] for v in tabulka.values()]
                    + [v[0] for v in (meta.get("shadow") or {}).get(liga, {}).values()])
    if poradi and poradi[0] != 1:
        varuj("meta", "%s: žebříček nezačíná na #1 (nejlepší je #%s)" % (liga, poradi[0]))
    if len(set(poradi)) != len(poradi):
        varuj("meta", "%s: dvě položky mají stejné pořadí" % liga)
    for a, b in zip(poradi, poradi[1:]):
        if b - a > 1:
            varuj("meta", "%s: díra v pořadí mezi #%s a #%s" % (liga, a, b))
            break
    for k, v in tabulka.items():
        if len(v) < 3:
            chyba("meta", "%s: %s má jen %d polí" % (liga, k, len(v)))
            continue
        if not isinstance(v[0], int) or v[0] < 1:
            chyba("meta", "%s: %s má nesmyslné pořadí %r" % (liga, k, v[0]))
        if not (0 <= v[1] <= 100):
            chyba("meta", "%s: %s má skóre mimo 0-100: %r" % (liga, k, v[1]))
        # doporučené útoky musí existovat v datech útoků
        for jm in (v[3] if len(v) > 3 else []):
            klic = str(jm).lower().replace("_", " ")
            if klic not in znameUtoky:
                varuj("meta", "%s: %s doporučuje útok %r, který v datech není" % (liga, k, jm))

# Little Cup nesmí obsahovat finální evoluce — jinak by se do něj cpaly
# pokémoni, kteří tam hrát nemůžou
lc_final = [k for k in meta["leagues"].get("little", {})
            if k in species and species[k][6] == 0 and species[k][7] in ("", k)]
if len(lc_final) > len(meta["leagues"].get("little", {})) * 0.2:
    varuj("meta", "Little Cup má %d nevyvíjejících se druhů — zkontroluj pravidla" % len(lc_final))

# ---------------------------------------------------------------- ruční seznam
MEGA_VE_FORME = re.compile(r"\b(Mega|Primal)\b", re.I)
for zaznam in ref.get("raidAttackers", []):
    if zaznam.get("type") not in typy:
        chyba("reference", "raid útočník %s má neznámý typ %r"
              % (zaznam.get("pokemon"), zaznam.get("type")))
    # Textové "form" u raidového útočníka si nesmí vymýšlet mega formu, kterou
    # hra nemá. Stálo tam "Mewtwo (Mega Y)" a "Machamp (Mega/Shadow)" — appka
    # tím tvrdila, že nejlepší Psychic útočník je mega, kterou si uživatel
    # nikdy nenasadí, a o kus dál u téhož kusu psala "tenhle druh megu nemá".
    forma = str(zaznam.get("form") or "")
    if MEGA_VE_FORME.search(forma):
        k = str(zaznam.get("pokemon", "")).lower().replace(" ", "").replace("'", "")
        if k not in mega and k.split("-")[0] not in mega:
            chyba("reference", "raid útočník %s má formu %r, ale ve hře žádnou"
                  " mega ani primal formu nemá" % (zaznam.get("pokemon"), forma))

# ---------------------------------------------------------------- pokrytí typů
# na každý typ musí existovat aspoň jeden útok, jinak by se nedal counterovat
utocne = set(m[0] for m in fast) | set(m[0] for m in ch)
chybi_utoky = typy - utocne
if chybi_utoky:
    chyba("moves", "na typy %s neexistuje žádný útok" % ", ".join(sorted(chybi_utoky)))

# ---------------------------------------------------------------- výstup
print("audit dat — %d druhů, %d mega, %d rychlých + %d nabitých útoků, %d úrovní CPM"
      % (len(species), len(mega), len(fast), len(ch), len(cpm)))
print("bez sady útoků: %d druhů" % len(bez_learnsetu))
print("větvené evoluce (víc možných forem): %d — %s"
      % (len(vetvene), ", ".join(sorted(vetvene)[:10])))
if bez_learnsetu[:8]:
    print("   napr.: " + ", ".join(bez_learnsetu[:8]))

# ------------------------------------------------- holy klic = ZAKLADNI forma
# Pod jmenem bez formy musi sedet ta forma, kterou chytis ty. Darmanitan nema
# v hernich datech formu "Normal", ale "Standard", takze holy klic dostala ta,
# co byla v datech prvni - GALARSKA. Appka pak u chyceneho ohniveho Darmanitana
# hlasila typ Ice, raid "Ne" a radila Ice Fang + Avalanche.
_regiony = ("galarian", "alolan", "hisuian", "paldean", "galar", "alola", "hisui", "paldea")
for _k, _v in species.items():
    if "-" in _k:
        continue
    _varianty = [x for x in species if x.split("-")[0] == _k and x != _k]
    _regionalni = [x for x in _varianty
                   if any(r in x.split("-", 1)[1] for r in _regiony)]
    _bezne = [x for x in _varianty
              if not any(r in x.split("-", 1)[1] for r in _regiony)]
    # holy klic se shoduje s regionalni formou, a pritom existuje i bezna
    for _r in _regionalni:
        if species[_r][2] == _v[2] and species[_r][3:6] == _v[3:6] and _bezne:
            _jine = [x for x in _bezne if species[x][2] != _v[2]]
            if _jine:
                chyba("pokedex", "%s pod holym jmenem nese regionalni formu %s (%s), "
                                 "ale druh ma i %s (%s)"
                      % (_k, _r, "/".join(species[_r][2]), _jine[0], "/".join(species[_jine[0]][2])))


# ---------------------------------------------------------------- Tym GO Rocket
# Hlasky a sestavy se meni s kazdou rocket akci. Scraper se pri zmene struktury
# stranky zastavi sam (STOP:), tohle hlida to druhe: ze data v repu nezestarla
# a ze jsou cela. Bez toho by appka tise radila proti sestavam, ktere uz nejsou.
try:
    _rak = json.load(io.open(ROOT / "data" / "raketa.json", encoding="utf-8"))
except Exception:
    _rak = None
if _rak is None:
    varuj("raketa", "data/raketa.json chybi - spust tools/build_raketa.py")
else:
    _grunti = _rak.get("grunti") or []
    _vudci = _rak.get("vudci") or []
    if len(_grunti) < 15:
        chyba("raketa", "jen %d gruntu - parser nejspis oslepl" % len(_grunti))
    if len(_vudci) < 3:
        chyba("raketa", "jen %d vudcu - parser nejspis oslepl" % len(_vudci))
    _zname_typy = set(typy) | {"Misc"}
    for _g in _grunti:
        if not str(_g.get("hlaska") or "").strip():
            chyba("raketa", "grunt %r nema hlasku - podle ni se pozna ve hre" % _g.get("typ"))
        if _g.get("typ") not in _zname_typy:
            chyba("raketa", "grunt ma neznamy typ %r" % _g.get("typ"))
        if not any(_g.get("sloty") or []):
            chyba("raketa", "grunt %r nema zadnou sestavu" % _g.get("typ"))
    # Jmena musi jit dohledat v pokedexu, jinak k nim appka nespocita countery.
    _REGIONY = {"alolan": "alola", "galarian": "galar", "hisuian": "hisui",
                "paldean": "paldea"}

    def _klice_jmena(jm):
        """Kandidati na klic druhu. pokemondb pise 'Alolan Sandshrew' nebo
        'Darmanitan (Standard Mode)', pokedex ma 'sandshrew-alola' a
        'darmanitan'."""
        t = str(jm or "").strip()
        zavorka = re.sub(r"\s*\(.*?\)", "", t).strip()
        out = []
        for varianta in (t, zavorka):
            slova = varianta.split()
            if slova and slova[0].lower() in _REGIONY:
                zbytek = re.sub(r"[^a-z0-9]", "", " ".join(slova[1:]).lower())
                out.append(zbytek + "-" + _REGIONY[slova[0].lower()])
                out.append(zbytek)
            out.append(re.sub(r"[^a-z0-9]", "", varianta.lower()))
        return [k for k in out if k]

    _nezname = []
    for _kdo in _grunti + _vudci:
        for _slot in _kdo.get("sloty") or []:
            for _jm in _slot:
                if not any(k in species for k in _klice_jmena(_jm)):
                    _nezname.append(_jm)
    _nezname = sorted(set(_nezname))
    if len(_nezname) > 8:
        varuj("raketa", "%d jmen ze sestav pokedex nezna: %s"
              % (len(_nezname), ", ".join(_nezname[:6])))
    # Staroba dat. Rocket akce chodi zhruba mesicne.
    _stazeno = (_rak.get("_meta") or {}).get("stazeno") or ""
    if _stazeno:
        try:
            _stari = (date.today() - date.fromisoformat(_stazeno)).days
            if _stari > 45:
                varuj("raketa", "sestavy jsou %d dni stare - spust"
                                " tools/build_raketa.py --refresh" % _stari)
        except ValueError:
            chyba("raketa", "nesmyslne datum stazeni %r" % _stazeno)


# ---------------------------------------------------------------- akce a okna
# Akce bez datumu se na osu nenakresli - je to legitimni stav (LeekDuck datum
# u cerstve ohlasene akce obcas nezverejni), ale musi byt videt. Drive to bylo
# tiche: Gible Community Day Classic prisel s prazdnym rozsahem a poznalo se
# to az v testech appky.
try:
    _ev = json.load(io.open(ROOT / "data" / "events.json", encoding="utf-8"))
except Exception:
    _ev = None
if _ev:
    for _a in _ev.get("events", []):
        _nazev = str(_a[0]) if _a else "?"
        if not str(_a[3] or "").strip() and not str(_a[4] or "").strip():
            varuj("eventy", "%s nema datum - na osu se nenakresli" % _nazev)
        for _o in (_a[7] if len(_a) > 7 else []) or []:
            _od, _do = str(_o[0] or "").strip(), str(_o[1] or "").strip()
            if (_od and not _do) or (_do and not _od):
                chyba("eventy", "%s: okno ma jen jeden konec (%r - %r)" % (_nazev, _od, _do))
            elif _od and _do and _do < _od:
                chyba("eventy", "%s: okno konci driv, nez zacina (%s - %s)" % (_nazev, _od, _do))


# --- pamet poradi --------------------------------------------------------
# O nechat/pustit rozhoduje nejlepsi poradi za 30 dni. Kdyby v pameti bylo
# poradi HORSI nez dnesni, nic by se nestalo; kdyby bylo lepsi a stare pres
# okno, appka by drzela druhy, ktere meta davno opustila.
try:
    _meta = json.load(io.open(ROOT / "data" / "meta.json", encoding="utf-8"))
except Exception:
    _meta = None
if _meta is not None:
    _pam = _meta.get("poradiPamet")
    if not _pam:
        varuj("pamet", "meta.json nema poradiPamet - spust tools/build_meta.py")
    else:
        _dni = _pam.get("dni") or 30
        _dnes_poradi = {}
        for _zdroj, _pred in (("leagues", ""), ("poradiVse", ""), ("shadow", "shadow:"),
                              ("poradiVseShadow", "shadow:")):
            for _liga, _tab in (_meta.get(_zdroj) or {}).items():
                _cil = _dnes_poradi.setdefault(_pred + _liga, {})
                for _k, _v in (_tab or {}).items():
                    if _v and _k not in _cil:
                        _cil[_k] = _v[0]
        _stazeno = (_meta.get("_meta") or {}).get("stazeno") or ""
        for _sekce, _pred in (("ligy", ""), ("shadow", "shadow:")):
            for _liga, _tab in (_pam.get(_sekce) or {}).items():
                for _k, _z in (_tab or {}).items():
                    _ted = _dnes_poradi.get(_pred + _liga, {}).get(_k)
                    if _ted is not None and _z[0] >= _ted:
                        chyba("pamet", "%s %s: v pameti #%s, dnes #%s - pamet ma byt jen lepsi"
                              % (_pred + _liga, _k, _z[0], _ted))
                    try:
                        _st = (date.fromisoformat(_stazeno) - date.fromisoformat(_z[1])).days
                        if _st > _dni:
                            chyba("pamet", "%s %s: poradi z %s je starsi nez okno %d dni"
                                  % (_pred + _liga, _k, _z[1], _dni))
                    except ValueError:
                        chyba("pamet", "%s %s: nesmyslne datum %r" % (_pred + _liga, _k, _z[1]))


if varovani:
    print("\nVAROVANI (%d):" % len(varovani))
    for v in varovani[:40]:
        print("  " + v)
    if len(varovani) > 40:
        print("  ... a dalsich %d" % (len(varovani) - 40))

if chyby:
    print("\nCHYBY (%d):" % len(chyby))
    for c in chyby[:60]:
        print("  " + c)
    if len(chyby) > 60:
        print("  ... a dalsich %d" % (len(chyby) - 60))
    sys.exit(1)

print("\nvse v poradku")

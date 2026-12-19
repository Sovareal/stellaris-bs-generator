"""Compares the official wiki (pages/*.txt from split_pages.py) with what the app extracts (app_dump.json
from WikiCrossCheckDumpTool). Prints only differences, capped, so the model reads a few dozen lines instead of
the pages themselves.

Usage: python -I -X utf8 compare.py <work-dir>     (work-dir holds app_dump.json and pages/)
Env:   CAP=<n> lines per section (default 40), GAME_PATH=<stellaris dir> (for the DLC name list)

Method notes (why the output is readable):
- Exclusions are compared after SYMMETRISING both sides (the wiki lists A excludes B on both rows, the game data
  often declares it on one civic only; the generator's civic filter is symmetric since phase 93).
- Ethic tiers collapse (Absolute -> Fanatic for requirements, all tiers -> base for exclusions).
- The wiki group 'Genocidal' expands to the genocidal civics; 'Machine species' = machine founder species.
- Authority/ethic boilerplate that the wiki leaves implicit on the Hive/Machine/Corporate civic pages is ignored
  on the app side (civics only).
"""
import json
import os
import re
import sys
from collections import defaultdict

W = sys.argv[1]
KNOWN = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "known_differences.json"), encoding="utf-8"))
IGNORED_PAIRS = {tuple(sorted(k.split("|"))) for k in KNOWN.get("ignored_pairs", {})}
CAP = int(os.environ.get("CAP", "40"))
app = json.load(open(os.path.join(W, "app_dump.json"), encoding="utf-8"))
ICON = re.compile(r"\u27e6([^\u27e7]*)\u27e7")


# ----------------------------------------------------------------------------- parsing helpers
def rows(t):
    """Rows (id, cells, heading). Every chunk repeats the headings, so a row belongs to the last heading seen."""
    out, heading = [], ""
    for r in t.split("@@ROW")[1:]:
        r = r.lstrip()
        main, sep, after = r.partition("@@H")
        h_here = heading
        if sep:
            heads = re.findall(r"@@H ([^\n]*)", "@@H" + after)
            if heads:
                heading = heads[-1].strip()
        rid, _, rest = main.partition(" ")
        if "\n" in rid:
            rid, _, tail = rid.partition("\n")
            rest = tail + " " + rest
        parts = re.split(r"\|\|(TD|TH)(\d*)\|\|", rest)
        cells = [re.sub(r"\s+", " ", parts[0]).strip()]
        for i in range(1, len(parts), 3):
            cells.append(re.sub(r"\s+", " ", parts[i + 2]).strip())
        if len(cells) > 1 and cells[-1] == "":
            cells = cells[:-1]
        out.append((rid, cells, h_here))
    return out


def page(name):
    p = os.path.join(W, "pages", name + ".txt")
    return open(p, encoding="utf-8").read() if os.path.exists(p) else ""


def norm(s):
    s = s.lower().replace(".png", "")
    s = re.sub(r"\(.*?\)", "", s)
    return re.sub(r"[^a-z0-9]", "", s)


def icons(cell):
    return [a.strip() for a in ICON.findall(cell)]


def text_only(cell):
    return re.sub(r"\s+", " ", ICON.sub(" ", cell)).strip()


GENOCIDAL = ["Fanatic Purifiers", "Devouring Swarm", "Determined Exterminator", "Pyromanic Instinct", "Scorched World Heralds"]
STRIP_WORDS = re.compile(r"(species|authority|homeworld|founder)$")


def key(n, excluded):
    """Canonical key of a requirement name."""
    n = n.strip().lower()
    n = re.sub(r"^absolute ", "fanatic ", n)
    if excluded:
        n = re.sub(r"^fanatic ", "", n)
    k = norm(n)
    k = {"machinespecies": "machinefounder", "machinefounderspecies": "machinefounder", "tankvesselspecies": "tankvessel",
         "volcanicworldhomeworld": "volcanic", "volcanichomeworld": "volcanic"}.get(k, k)
    k = STRIP_WORDS.sub("", k) if len(k) > 8 else k
    return k


# ----------------------------------------------------------------------------- app side
id2name = {}
for kind in ("origins", "civics"):
    for e in app[kind]:
        id2name[e["id"]] = e["name"] or e["id"]
id2name.update(app["ethicNames"])
id2name.update(app["authorityNames"])
CLASS = {"FUN": "Fungoid", "PLANT": "Plantoid", "LITHOID": "Lithoid", "NECROID": "Necroid", "AQUATIC": "Aquatic",
         "TOX": "Toxoid", "INF": "Infernal", "ROBOT": "Robot", "MAM": "Mammalian", "REP": "Reptilian", "AVI": "Avian",
         "ART": "Arthropoid", "MOL": "Molluscoid"}
ARCH = {"MACHINE": "Machine founder species"}
PLANET_NAMES = {"pc_volcanic": "Volcanic"}
BOILER_CIVIC = {"corporate", "gestaltconsciousness", "hivemind", "machineintelligence"}


def app_reqs(entity, civic):
    req, exc = set(), set()

    def name(i, cat):
        if cat == "SPECIES_ARCHETYPE":
            return ARCH.get(i, i)
        if cat == "SPECIES_CLASS":
            return CLASS.get(i, i)
        if cat == "IS_NOMADIC":
            return "Nomadic"
        if cat == "PLANET_CLASS":
            return PLANET_NAMES.get(i, i.replace("pc_", "").replace("_", " ").title()) + " homeworld"
        return id2name.get(i, i)

    def add(cat, reqs):
        if cat in ("GRAPHICAL_CULTURE",):
            return
        for r in reqs:
            if "req" in r:
                if cat == "IS_NOMADIC":
                    (req if r["req"] == "yes" else exc).add("Nomadic")
                else:
                    req.add(name(r["req"], cat))
            elif "not" in r:
                exc.add(name(r["not"], cat))
            elif "nor" in r:
                exc.update(name(v, cat) for v in r["nor"])
            elif "or" in r:
                req.update(name(v, cat) for v in r["or"])

    for blk in (entity["potential"], entity["possible"]):
        for cat, reqs in blk.items():
            if cat == "CROSS_OR":
                for group in reqs:
                    for c2, r2 in group.items():
                        add(c2, r2)
            elif cat != "COUNTRY_TYPE":
                add(cat, reqs)
    return req, exc


def wiki_reqs(cell):
    """A 'No' icon starts an excluded group; everything before the first one is required."""
    req, exc = set(), set()
    cur = req
    for m in re.finditer(r"\u27e6([^\u27e7]*)\u27e7|([^\u27e6\u27e7]+)", cell):
        if m.group(1) is not None:
            if m.group(1).strip().lower() == "no.png":
                cur = exc
            continue
        for piece in re.split(r"\s+\bor\b\s+|\(or\s*\)|\bEither:|\bAny\b", m.group(2)):
            piece = re.sub(r"\(or\s*$", "", piece).strip(" ()")
            if len(piece) > 1:
                cur.add(piece)
    if "Genocidal" in exc:
        exc.discard("Genocidal")
        exc.update(GENOCIDAL)
    return req, exc


# ----------------------------------------------------------------------------- collect entities
class E:  # one comparable entity (origin or civic) per side
    def __init__(self, label, name):
        self.label, self.name = label, name
        self.req, self.exc = set(), set()
        self.ids = set()


wiki, appx = {}, {}
report = defaultdict(list)
stats = defaultdict(lambda: defaultdict(int))


def diff(section, line):
    report[section].append(line)


KNOWN_DLC = []
gp = os.environ.get("GAME_PATH", "F:/Games/SteamLibrary/steamapps/common/Stellaris")
if os.path.isdir(os.path.join(gp, "dlc")):
    for d in sorted(os.listdir(os.path.join(gp, "dlc"))):
        for f in os.listdir(os.path.join(gp, "dlc", d)):
            if f.endswith(".dlc"):
                m = re.search(r'^name\s*=\s*"([^"]+)"', open(os.path.join(gp, "dlc", d, f), encoding="utf-8").read(), re.M)
                if m:
                    KNOWN_DLC.append(m.group(1))
known_dlc = {norm(n) for n in KNOWN_DLC}

# --- origins (wiki)
by_name_o = {norm(o["name"] or o["id"]): o for o in app["origins"]}
for rid, cells, heading in rows(page("Origin")):
    if heading.startswith("Unselectable") or len(cells) < 4:
        continue
    ic = [a for a in icons(cells[0]) if not a.lower().endswith(".png")]
    if not ic:
        txt = norm(text_only(cells[0]))
        hit = max((n for n in by_name_o if txt.startswith(n)), key=len, default=None)
        if not hit:
            continue
        ic = [by_name_o[hit]["name"]]
    nm = ic[0]
    k = norm(nm)
    e = E("origin " + nm, nm)
    e.req, e.exc = wiki_reqs(cells[2]) if len(cells) > 2 else (set(), set())
    wiki[("o", k)] = e
    o = by_name_o.get(k)
    if not o:
        diff("origins", f"{nm}: on wiki, NOT in app")
        continue
    stats["origins"]["compared"] += 1
    probs = []
    w = re.sub(r"[^0-9]", "", cells[3])
    if w and int(w) != o["weight"]:
        probs.append(f"weight wiki {w} vs app {o['weight']}")
    slots = re.search(r"\+(\d+) Civic Slots", cells[1])
    ws = int(slots.group(1)) if slots else 0
    if ws != o["extraCivicSlots"]:
        probs.append(f"civic slots wiki +{ws} vs app +{o['extraCivicSlots']}")
    wd = {norm(a) for a in icons(cells[-1])}
    wd = {x for x in wd if any(x == kd or kd.startswith(x) or x.startswith(kd) for kd in known_dlc)}
    ad = {norm(a) for a in o["dlc"]}
    if not all(any(a == x or a.startswith(x) or x.startswith(a) for x in wd) for a in ad) or (wd and not ad):
        probs.append(f"DLC wiki {sorted(wd)} vs app {sorted(ad)}")
    if probs:
        stats["origins"]["differ"] += 1
        diff("origins", f"{nm}: " + "; ".join(probs))
for k, o in by_name_o.items():
    if ("o", k) not in wiki:
        diff("origins", f"{o['name']} ({o['id']}): in app, not in the wiki's selectable origins")
    ae = E("origin " + o["name"], o["name"])
    ae.ids.add(o["id"])
    ae.req, ae.exc = app_reqs(o, False)
    appx[("o", k)] = ae

# --- civics (wiki)
by_name_c = defaultdict(list)
for c in app["civics"]:
    by_name_c[norm(c["name"] or c["id"])].append(c)
seen = set()
REQ_HINT = re.compile(r"No\.png|Fanatic|Absolute|Authoritarian|Egalitarian|Spiritualist|Materialist|Militarist|Pacifist|Xenophile|Xenophobe|Oligarchic|Dictatorial|Imperial|Democratic|founder species|Nomadic|Gestalt|species|Corporate|Hive|Machine")
for pg in ("Civics", "Hive_mind_civics", "Machine_intelligence_civics", "Corporate_civics"):
    for rid, cells, heading in rows(page(pg)):
        if re.match(r"(Unselectable|Unplayable|Pre-FTL|Fallen empire|Enclave|Genocidal|Sovereign)", heading) or len(cells) < 4:
            continue
        ic = [a for a in icons(cells[0]) if not a.lower().endswith(".png")]
        if not ic:
            continue
        nm = ic[0]
        k = norm(nm)
        label = f"{nm} [{pg}]"
        cands = by_name_c.get(k, [])
        req_idx = next((i for i in range(len(cells) - 1, 0, -1) if REQ_HINT.search(cells[i])), None)
        e = E("civic " + label, nm)
        e.req, e.exc = wiki_reqs(cells[req_idx]) if req_idx else (set(), set())
        wiki[("c", k)] = e
        if not cands:
            diff("civics", f"{label}: on wiki, NOT in app")
            continue
        seen.update(c["id"] for c in cands)
        stats["civics"]["compared"] += 1
for c in app["civics"]:
    k = norm(c["name"] or c["id"])
    ae = E("civic " + (c["name"] or c["id"]), c["name"] or c["id"])
    ae.ids.add(c["id"])
    ae.req, ae.exc = app_reqs(c, True)
    ae.req = {n for n in ae.req if key(n, False) not in BOILER_CIVIC}
    ae.exc = {n for n in ae.exc if key(n, True) not in BOILER_CIVIC}
    appx.setdefault(("c", k), ae)
    if c["id"] not in seen and ("c", k) in wiki:
        pass

# ----------------------------------------------------------------------------- symmetric closure + comparison
def closure(entities):
    """exclusions symmetric over all origins and civics of that side"""
    by_key = defaultdict(list)
    for (kind, _k), e in entities.items():
        by_key[key(e.name, True)].append(e)
    ex = {id(e): {key(n, True) for n in e.exc} for e in entities.values()}
    for e in entities.values():
        mine = key(e.name, True)
        for other in list(ex[id(e)]):
            for oe in by_key.get(other, []):
                ex[id(oe)].add(mine)
    return ex


def auth_classes(raw):
    """Authority classes a civic can exist in: corp / hive / machine / std (None = unrestricted)."""
    allowed = {"corp", "hive", "machine", "std"}
    def cls(i):
        return "corp" if "corporate" in i else "hive" if "hive" in i else "machine" if "machine" in i else "std"
    for blk in (raw["potential"], raw["possible"]):
        for cat, reqs in blk.items():
            groups = [(cat, reqs)] if cat != "CROSS_OR" else [(c2, r2) for g in reqs for c2, r2 in g.items()]
            for c2, r2 in groups:
                if c2 == "ETHICS":
                    for r in r2:
                        if "not" in r and "gestalt" in r["not"]:
                            allowed -= {"hive", "machine"}
                if c2 != "AUTHORITY":
                    continue
                for r in r2:
                    if "req" in r: allowed &= {cls(r["req"])}
                    elif "or" in r: allowed &= {cls(v) for v in r["or"]}
                    elif "not" in r and "corporate" in r["not"]: allowed -= {"corp"}
                    elif "not" in r and "gestalt" in r["not"]: allowed -= {"hive", "machine"}
    return allowed


civic_auth = {}
for c in app["civics"] + app["origins"]:
    civic_auth[key(c["name"] or c["id"], True)] = auth_classes(c)


def coexist(a, b):
    x, y = civic_auth.get(a), civic_auth.get(b)
    return not (x is not None and y is not None and not (x & y))


wex, aex = closure(wiki), closure(appx)
for ex_map in (wex, aex):
    for ent in list(wiki.values()) + list(appx.values()):
        if id(ent) in ex_map:
            me = key(ent.name, True)
            ex_map[id(ent)] = {o for o in ex_map[id(ent)] if coexist(me, o)}
names = {}
for d in (wiki, appx):
    for e in d.values():
        names[key(e.name, True)] = e.name
        for n in e.req | e.exc:
            names.setdefault(key(n, True), n)
            names.setdefault(key(n, False), n)


def reqkeys(e):
    s = {key(n, False) for n in e.req}
    for k_ in list(s):
        if k_.startswith("fanatic") and k_[7:] in s:
            s.discard(k_)
    return s


for kd, section in (("o", "origin requirements"), ("c", "civic requirements")):
    for (kind, k), we in wiki.items():
        if kind != kd:
            continue
        ae = appx.get((kind, k))
        if ae is None:
            continue
        stats[section]["compared"] += 1
        parts = []
        wr, ar = reqkeys(we), reqkeys(ae)
        if wr - ar: parts.append("wiki requires, app does not: " + ", ".join(sorted(names.get(x, x) for x in wr - ar)))
        if ar - wr: parts.append("app requires, wiki does not: " + ", ".join(sorted(names.get(x, x) for x in ar - wr)))
        wx, ax = wex[id(we)], aex[id(ae)]
        if wx - ax: parts.append("wiki excludes, app does NOT: " + ", ".join(sorted(names.get(x, x) for x in wx - ax)))
        if ax - wx: parts.append("app excludes, wiki does not: " + ", ".join(sorted(names.get(x, x) for x in ax - wx)))
        if parts:
            stats[section]["differ"] += 1
            diff(section, f"{we.label}: " + " | ".join(parts))

# ----------------------------------------------------------------------------- wiki exclusion pairs (for the stress test)
by_key_app = defaultdict(list)
for e in appx.values():
    by_key_app[key(e.name, True)].append(e)
pairs = set()
for (kind, k), we in wiki.items():
    ae = appx.get((kind, k))
    if ae is None:
        continue
    mine = key(we.name, True)
    for other in wex[id(we)]:
        if "shipset" in other or other == mine:
            continue
        for oe in by_key_app.get(other, []):
            for a in ae.ids:
                for b in oe.ids:
                    if a != b and tuple(sorted((a, b))) not in IGNORED_PAIRS:
                        pairs.add(tuple(sorted((a, b))))
json.dump(sorted(pairs), open(os.path.join(W, "wiki_pairs.json"), "w", encoding="utf-8"))
print("wiki exclusion pairs emitted:", len(pairs))

# ----------------------------------------------------------------------------- SPECIES TRAITS
traits_by_name = defaultdict(list)
for tr in app["speciesTraits"]:
    traits_by_name[norm(tr["name"] or tr["id"])].append(tr)
    traits_by_name[norm(re.sub(r"^trait_", "", tr["id"]))].append(tr)
randomized_of = {t["id"]: t["randomized"] for t in app["speciesTraits"]}
PAGE_ARCH = {"Biological_traits": {"BIOLOGICAL", "LITHOID"}, "Machine_traits": {"ROBOT", "MACHINE"}}
NUM = re.compile(r"^[+\u2212-]?\d+$")
wiki_trait_names = set()
OPP = []   # for the verification list: (page, trait name, id, wiki-only, app-only)
wiki_opp_names = defaultdict(set)   # (page, trait id) -> set of opposite trait ids as the wiki lists them
page_rows = {}
for pg in PAGE_ARCH:
    page_rows[pg] = []
    for rid, cells, heading in rows(page(pg)):
        if len(cells) < 4:
            continue
        nm = text_only(cells[0])
        if not nm or len(nm) > 60:
            continue
        wiki_trait_names.update((norm(nm), norm(rid)))
        cands = traits_by_name.get(norm(nm)) or traits_by_name.get(norm(rid)) or []
        fit = [t for t in cands if set(t["archetypes"]) & PAGE_ARCH[pg]] or []
        if not fit:
            continue
        tr = fit[0]
        res = set()
        for c in cells[1:4]:
            if text_only(c) == "" and icons(c):
                hits = set()
                for a in icons(c):
                    keys = {norm(a), norm(re.sub(r"^trait[ _]", "", a.lower()))}
                    for t2 in [t for k in keys for t in traits_by_name.get(k, [])]:
                        if set(t2["archetypes"]) & PAGE_ARCH[pg]:
                            hits.add(t2["id"])
                if hits:
                    res = hits
                    break
        page_rows[pg].append((tr, cells, res))
        wiki_opp_names[(pg, tr["id"])] |= res

for pg, lst in page_rows.items():
    arch = PAGE_ARCH[pg]
    app_ids = {t["id"] for t in app["speciesTraits"] if set(t["archetypes"]) & arch}
    # symmetric closure on both sides (the game blocks a pair when either trait lists the other)
    appopp = defaultdict(set)
    for t in app["speciesTraits"]:
        if t["id"] in app_ids:
            for o in t["opposites"]:
                if o in app_ids:
                    appopp[t["id"]].add(o)
                    appopp[o].add(t["id"])
    wikiopp = defaultdict(set)
    for (p2, tid), res in wiki_opp_names.items():
        if p2 == pg:
            for o in res:
                wikiopp[tid].add(o)
                wikiopp[o].add(tid)
    nm = {t["id"]: (t["name"] or t["id"]) for t in app["speciesTraits"]}
    done = set()
    for tr, cells, res in lst:
        if tr["id"] in done:
            continue
        done.add(tr["id"])
        stats["species traits"]["compared"] += 1
        probs = []
        cost = next((c for c in cells[1:] if NUM.match(c)), None)
        if cost is not None:
            wc = int(cost.replace("\u2212", "-").replace("+", ""))
            if wc != tr["cost"]:
                probs.append(f"cost wiki {wc} vs app {tr['cost']}")
        w, a_ = wikiopp.get(tr["id"], set()), appopp.get(tr["id"], set())
        # traits that are never rolled (randomized = no, e.g. Invasive Species with 53 opposites) are not comparable noise;
        # same-named lithoid/biological variants count as one trait
        # hub traits with dozens of opposites (Invasive Species) are noise on both sides
        a_ = {x for x in a_ if len(appopp.get(x, ())) <= 20}
        w = {x for x in w if len(appopp.get(x, ())) <= 20}
        wn, an = {nm[x] for x in w}, {nm[x] for x in a_}
        wn.discard(tr["name"]); an.discard(tr["name"])
        if wn != an and w:
            wo, ao = sorted(wn - an), sorted(an - wn)
            if wo: probs.append("opposites wiki only: " + ", ".join(wo))
            if ao: probs.append("opposites app only: " + ", ".join(ao))
            OPP.append((pg, tr["name"], tr["id"], wo, ao))
        if probs:
            stats["species traits"]["differ"] += 1
            diff("species traits", f"{tr['name']} ({pg}): " + "; ".join(probs))
for tr in app["speciesTraits"]:
    if norm(tr["name"] or tr["id"]) not in wiki_trait_names and norm(re.sub(r"^trait_", "", tr["id"])) not in wiki_trait_names:
        diff("species traits missing on wiki", f"{tr['name']} ({tr['id']}) cost {tr['cost']}")
with open(os.path.join(W, "trait_opposites_for_verification.md"), "w", encoding="utf-8") as f:
    f.write("# Trait opposites: wiki vs app (both sides symmetrised)\n\n| Page | Trait | id | Wiki says also opposite | App says also opposite |\n|---|---|---|---|---|\n")
    for pg, n, i, wo, ao in sorted(OPP):
        f.write(f"| {pg.replace('_traits','')} | {n} | {i} | {', '.join(wo) or '-'} | {', '.join(ao) or '-'} |\n")

# ----------------------------------------------------------------------------- RULER (LEADER) TRAITS
leader_pages = {"Commander_traits": "commander", "Official_traits": "official", "Scientist_traits": "scientist", "Common_leader_traits": "common"}
wiki_leader = defaultdict(set)
for pg, cls in leader_pages.items():
    for rid, cells, heading in rows(page(pg)):
        if not cells or "Leader trait bg" not in cells[0]:
            continue
        for a in icons(cells[0]):
            if not a.lower().endswith(".png"):
                wiki_leader[norm(a)].add(cls)
        wiki_leader[norm(text_only(cells[0]))].add(cls)
        wiki_leader[norm(re.sub(r"^leader_trait_", "", rid))].add(cls)
for tr in app["rulerTraits"]:
    keys = {norm(tr["name"] or ""), norm(re.sub(r"^leader_trait_", "", tr["id"]))}
    classes = set().union(*[wiki_leader.get(k_, set()) for k_ in keys])
    stats["ruler traits"]["compared"] += 1
    if not classes:
        stats["ruler traits"]["differ"] += 1
        diff("ruler traits", f"{tr['name']} ({tr['id']}): not found on the 4 leader trait pages")
        continue
    want = set(tr["classes"])
    if "common" not in classes and not want <= classes:
        stats["ruler traits"]["differ"] += 1
        diff("ruler traits", f"{tr['name']} ({tr['id']}): app classes {sorted(want)} but wiki pages {sorted(classes)}")

# ----------------------------------------------------------------------------- output
banners = {p: (re.search(r"verified for the current PC version \(([^)]*)\)", page(p)) or [None, None])[1]
           for p in ["Origin", "Civics", "Hive_mind_civics", "Machine_intelligence_civics", "Corporate_civics", "Biological_traits",
                     "Machine_traits", "Commander_traits", "Official_traits", "Scientist_traits", "Common_leader_traits"]}
print("wiki version banners:", sorted(set(map(str, banners.values()))), "| app game version:", app.get("gameVersion"))
print("PAGES MISSING/EMPTY:", [p for p in banners if not page(p)] or "none")
for sec, d in stats.items():
    print(f"{sec}: compared {d['compared']}, with differences {d['differ']}")
for sec, lines in report.items():
    print(f"\n### {sec} ({len(lines)})")
    for l in lines[:CAP]:
        print(" -", l[:360])
    if len(lines) > CAP:
        print(f"   ... {len(lines) - CAP} more (set CAP=N)")

if os.environ.get("COMPARE_JSON"):
    json.dump({"banners": banners, "appVersion": app.get("gameVersion"),
               "stats": {k: dict(v) for k, v in stats.items()},
               "items": [{"section": sec, "line": l} for sec, lines in report.items() for l in lines]},
              open(os.environ["COMPARE_JSON"], "w", encoding="utf-8"), ensure_ascii=False)

"""One-command driver for the mandatory wiki cross-check. Keeps the token cost small:

  plan    --revs "Origin:123;Civics:456;..."   which wiki pages changed since the last run (revision ids), so only
                                               those are re-read in the browser; unchanged pages come from the cache
  ingest  <persisted-result.json> ...          merge fetched chunks into the cache, verify completeness, remember revisions
  accept  --match REGEX --reason TEXT [--section S] [--prune]   record reviewed differences in the baseline
  check   [--full] [--baseline-init]           dump what the app extracts (--full), compare with the cached pages,
                                               classify against known_differences.json and print ONLY what is new;
                                               --full also runs the wiki exclusion pair stress test
Work dir (cache, state, dump): docs/wiki-crosscheck/ (local, gitignored) or $WIKI_WORK.
Exit code 1 when `check` finds NEW differences or a stress test failure.
"""
import json
import os
import re
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
WORK = os.environ.get("WIKI_WORK", os.path.join(REPO, "docs", "wiki-crosscheck"))
PAGES = ["Origin", "Civics", "Hive_mind_civics", "Machine_intelligence_civics", "Corporate_civics", "Biological_traits",
         "Machine_traits", "Commander_traits", "Official_traits", "Scientist_traits", "Common_leader_traits"]
STATE = os.path.join(WORK, "state.json")
KNOWN = os.path.join(HERE, "known_differences.json")
sys.path.insert(0, HERE)


def load(path, default):
    return json.load(open(path, encoding="utf-8")) if os.path.exists(path) else default


def save(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    json.dump(obj, open(path, "w", encoding="utf-8"), indent=1, ensure_ascii=False)


def parse_revs(s):
    return {kv.split(":")[0]: kv.split(":")[1] for kv in s.split(";") if ":" in kv}


def cmd_plan(args):
    revs = parse_revs(args[args.index("--revs") + 1])
    st = load(STATE, {"revisions": {}, "chunks": {}})
    missing = [p for p in PAGES if p not in revs]
    if missing:
        print("WARNING: no revision for", missing)
    fetch, same = [], []
    for p in PAGES:
        cached = os.path.exists(os.path.join(WORK, "pages", p + ".txt"))
        if revs.get(p) != st["revisions"].get(p) or not cached:
            fetch.append(p)
        else:
            same.append(p)
    st["pending_revisions"] = revs
    save(STATE, st)
    print(f"UNCHANGED since last run (cached): {len(same)} pages")
    if fetch:
        print("FETCH these pages in the browser (number of chunks; ingest verifies and tells if a page needs more):")
        for p in fetch:
            print(f"  {p}: {st['chunks'].get(p, 3)} chunk(s)")
    else:
        print("NOTHING to fetch: every page is at the revision of the last run. Run: run.py check --full")


def cmd_ingest(args):
    import split_pages
    st = load(STATE, {"revisions": {}, "chunks": {}})
    rep = split_pages.ingest(os.path.join(WORK, "pages"), args)
    ok = True
    for name, r in rep.items():
        print(f"{name:32} chunks {r['chunks']}/{r['declared'] or '-'}  rows {r['rows']}  {'OK' if r['ok'] else 'PROBLEM: ' + r['problem']}")
        if r["ok"]:
            st["revisions"][name] = st.get("pending_revisions", {}).get(name, st["revisions"].get(name))
            st["chunks"][name] = r["declared"] or r["chunks"]
        else:
            ok = False
    st["ingestedAt"] = time.strftime("%Y-%m-%d %H:%M")
    save(STATE, st)
    print("INGEST:", "complete" if ok else "INCOMPLETE, re-fetch the pages with problems")
    return 0 if ok else 1


def cmd_accept(args):
    """accept --match REGEX --reason TEXT [--section S] [--prune]: move matching current differences (new or open) into the
    accepted baseline with a reason (for example verified in game); --prune drops baseline entries that no longer appear."""
    def opt(name):
        return args[args.index(name) + 1] if name in args else None
    res = load(os.path.join(WORK, "compare.json"), None)
    if res is None:
        print("run check first")
        return 1
    known = load(KNOWN, {"accepted": {}, "open": {}, "ignored_pairs": {}})
    rx = re.compile(opt("--match") or "$^")
    moved = 0
    for i in res["items"]:
        k = f"{i['section']}|{i['line']}"
        if opt("--section") and i["section"] != opt("--section"):
            continue
        if rx.search(i["line"]) and k not in known["accepted"]:
            known["open"].pop(k, None)
            known["accepted"][k] = opt("--reason") or "reviewed"
            moved += 1
    pruned = 0
    if "--prune" in args:
        current = {f"{i['section']}|{i['line']}" for i in res["items"]}
        for bucket in ("accepted", "open"):
            for k in [k for k in known[bucket] if k not in current]:
                del known[bucket][k]
                pruned += 1
    save(KNOWN, known)
    print(f"accepted {moved}, pruned {pruned}")
    return 0


def gradle(args, env_extra=None, timeout=1800):
    exe = os.path.join(REPO, "gradlew.bat" if os.name == "nt" else "gradlew")
    env = dict(os.environ, **(env_extra or {}))
    return subprocess.run([exe, *args, "--offline", "-i"], cwd=REPO, env=env, capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=timeout)


# rules used only when creating the baseline: differences tied to tracked open issues
OPEN_RULES = [
    (lambda sec, line: "Payback" in line and "Scorched" in line, "ISSUES #5 pending in-game check: Scorched World Heralds + Payback"),
    (lambda sec, line: "wiki excludes, app does NOT" in line and "Volcanic" in line,
     "ISSUES #1b wiki excludes a Volcanic homeworld that the game data does not (Marine Machines, Maritime Robotics): verify in game"),
    (lambda sec, line: sec == "origins" and "on wiki, NOT in app" in line and any(n in line for n in (
        "Shroud-Forged", "Primal Calling", "Payback", "Broken Shackles", "Overtuned", "Slingshot", "Imperial Fiefdom", "Scion")),
     "ISSUES #2 zero-weight origins"),
    (lambda sec, line: sec == "species traits" and "opposites" in line, "ISSUES #4 trait opposites (verify in game)"),
    (lambda sec, line: re.search(r"Hospitality|Mutagenic|Hyper Lubrication|Rogue Servitor|Forever Cruise", line) is not None,
     "ISSUES #3 civic display-name swaps"),
]
AUTO = "auto-baseline 2026-12-19: reviewed as tool noise or equivalent encoding (residue not triaged item by item)"


def cmd_check(args):
    full = "--full" in args
    work_env = {"WIKI_DUMP_DIR": WORK}
    if full:
        r = gradle([":backend:test", "--tests", "*WikiCrossCheckDumpTool"], work_env)
        if "WIKI DUMP written" not in r.stdout:
            print("APP DUMP FAILED\n" + r.stdout[-1500:] + r.stderr[-500:])
            return 1
    for p in ("app_dump.json",):
        if not os.path.exists(os.path.join(WORK, p)):
            print("missing", p, "- run with --full")
            return 1
    missing = [p for p in PAGES if not os.path.exists(os.path.join(WORK, "pages", p + ".txt"))]
    if missing:
        print("missing cached pages:", missing)
        return 1
    out_json = os.path.join(WORK, "compare.json")
    r = subprocess.run([sys.executable, "-I", "-X", "utf8", os.path.join(HERE, "compare.py"), WORK],
                       env=dict(os.environ, COMPARE_JSON=out_json, CAP="0"), capture_output=True, text=True, encoding="utf-8")
    if r.returncode != 0:
        print("compare.py failed:\n", r.stderr[-1500:])
        return 1
    # keep the emitted pairs file in sync with the test resource
    pairs_src = os.path.join(WORK, "wiki_pairs.json")
    pairs_dst = os.path.join(REPO, "backend", "src", "test", "resources", "wiki", "exclusion_pairs.json")
    pairs_changed = False
    if os.path.exists(pairs_src):
        new = open(pairs_src, encoding="utf-8").read()
        old = open(pairs_dst, encoding="utf-8").read() if os.path.exists(pairs_dst) else ""
        if new != old:
            open(pairs_dst, "w", encoding="utf-8").write(new)
            pairs_changed = True
    res = json.load(open(out_json, encoding="utf-8"))
    known = load(KNOWN, {"accepted": {}, "open": {}, "ignored_pairs": {}})
    items = {f"{i['section']}|{i['line']}": i for i in res["items"]}
    if "--baseline-init" in args:
        for k, i in items.items():
            if k in known["accepted"] or k in known["open"]:
                continue
            label = next((lab for rule, lab in OPEN_RULES if rule(i["section"], i["line"])), None)
            if label:
                known["open"][k] = label
            else:
                known["accepted"][k] = AUTO
        save(KNOWN, known)
        print(f"baseline written: {len(known['accepted'])} accepted, {len(known['open'])} open")
    new_items = [k for k in items if k not in known["accepted"] and k not in known["open"]]
    stale = [k for k in list(known["accepted"]) + list(known["open"]) if k not in items]
    open_by = {}
    for k in items:
        if k in known["open"]:
            open_by[known["open"][k]] = open_by.get(known["open"][k], 0) + 1
    print(f"wiki banners: {sorted(set(map(str, res['banners'].values())))} | app: {res['appVersion']}")
    print(f"differences: {len(items)} | accepted {sum(1 for k in items if k in known['accepted'])} | "
          f"open (tracked) {sum(open_by.values())} | NEW {len(new_items)} | stale baseline entries {len(stale)}")
    for lab, n in sorted(open_by.items()):
        print(f"  open: {lab}: {n}")
    if pairs_changed:
        print("  exclusion_pairs.json UPDATED from the wiki: rerun the stress test and review `git diff`")
    for k in new_items[:40]:
        print("  NEW:", k.replace("|", ": ", 1)[:300])
    if len(new_items) > 40:
        print(f"  ... {len(new_items) - 40} more NEW")
    if stale:
        print(f"  stale (fixed or changed, remove from the baseline): {len(stale)}; first: {stale[0][:140]}")
    code = 1 if new_items else 0
    if full:
        seed = os.environ.get("WIKI_STRESS_SEED", "20261219")
        r = gradle([":backend:test", "--tests", "*WikiExclusionPairsStressTest"], {"WIKI_STRESS_N": os.environ.get("WIKI_STRESS_N", "6000"), "WIKI_STRESS_SEED": seed})
        lines = [l.strip() for l in r.stdout.splitlines() if "WIKI PAIRS" in l or "WIKI VIOLATION" in l or "VOLCANIC" in l]
        print("stress test:", "PASS" if r.returncode == 0 else "FAIL")
        for l in lines[:12]:
            print("  ", l[:200])
        if r.returncode != 0:
            code = 1
    print("RESULT:", "PASS (nothing new)" if code == 0 else "ATTENTION: new differences or failing stress test")
    return code


if __name__ == "__main__":
    cmd, rest = (sys.argv[1] if len(sys.argv) > 1 else ""), sys.argv[2:]
    fn = {"plan": cmd_plan, "ingest": cmd_ingest, "check": cmd_check, "accept": cmd_accept}.get(cmd)
    if not fn:
        print(__doc__)
        sys.exit(2)
    sys.exit(fn(rest) or 0)

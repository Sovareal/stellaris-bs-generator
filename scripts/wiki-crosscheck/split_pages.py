"""Splits persisted browser_batch results into one merged text file per wiki page and VERIFIES completeness.

Why: get_page_text silently cuts text at ~65K characters ("too long to check ... Read a smaller part"),
so big wiki pages are read in chunks of table rows (see README). This merges the chunks and fails loudly when a
page is cut off or a chunk is missing.

CLI: python -I -X utf8 split_pages.py <out-dir> <persisted-result.json> [...]
Module: ingest(out_dir, [paths]) -> {page: {"chunks": captured, "declared": n, "ok": bool, "problem": str|None}}
"""
import json
import os
import re
import sys


def ingest(out, paths):
    os.makedirs(out, exist_ok=True)
    pages, declared = {}, {}
    for path in paths:
        last_chunks = None
        for p in json.load(open(path, encoding="utf-8")):
            text = p.get("text", "")
            m = re.match(r"\[javascript_tool:javascript_exec\] chunks=(\d+)", text)
            if m:
                last_chunks = int(m.group(1))
                continue
            if not text.startswith("[get_page_text] Title: "):
                continue
            body = text[len("[get_page_text] "):]
            name = re.search(r"^URL: https://stellaris\.paradoxwikis\.com/(\S+)", body, re.M).group(1)
            body = re.sub(r"\.{200,}", "", body)
            pages.setdefault(name, []).append(body)
            if last_chunks is not None and name not in declared:
                declared[name] = last_chunks
            last_chunks = None
    report = {}
    for name, chunks in pages.items():
        n_decl = declared.get(name)
        used = chunks[:n_decl] if n_decl else chunks
        merged = "\n".join(used)
        problem = None
        if "too long to check" in merged:
            problem = "text still truncated by the tool, use more/smaller chunks"
        elif n_decl and len(chunks) < n_decl:
            problem = f"declared {n_decl} chunks but only {len(chunks)} captured"
        if problem is None:
            with open(os.path.join(out, name + ".txt"), "w", encoding="utf-8") as f:
                f.write(merged)
        report[name] = {"chunks": len(used), "declared": n_decl, "ok": problem is None, "problem": problem,
                        "chars": len(merged), "rows": merged.count("@@ROW")}
    return report


if __name__ == "__main__":
    rep = ingest(sys.argv[1], sys.argv[2:])
    for name, r in rep.items():
        print(f"{name:32} chunks {r['chunks']}/{r['declared'] or '-'}  chars {r['chars']}  rows {r['rows']}  {'OK' if r['ok'] else 'PROBLEM: ' + r['problem']}")
    print("PROBLEMS: " + ("; ".join(f"{n}: {r['problem']}" for n, r in rep.items() if not r["ok"]) or "none"))

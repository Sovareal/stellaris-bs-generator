"""Splits persisted browser_batch results into one merged text file per wiki page and VERIFIES completeness.

Why: get_page_text silently cuts text at ~65K characters ("too long to check ... Read a smaller part"),
so big wiki pages are read in chunks of table rows (see fetch_wiki.js). This script merges the chunks and
fails loudly when a page is cut off or a chunk is missing.

Usage: python -I -X utf8 split_pages.py <out-dir> <persisted-result.json> [<persisted-result.json> ...]
"""
import json
import os
import re
import sys

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
pages = {}      # name -> list of chunk texts
declared = {}   # name -> declared chunk count (from the JS result 'chunks=N' before chunk 0)

for path in sys.argv[2:]:
    parts = json.load(open(path, encoding="utf-8"))
    last_chunks = None
    for p in parts:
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

problems = []
for name, chunks in pages.items():
    n_decl = declared.get(name)
    used = chunks[:n_decl] if n_decl else chunks
    merged = "\n".join(used)
    cut = "too long to check" in merged
    if cut:
        problems.append(f"{name}: text still truncated by the tool, use more/smaller chunks")
    if n_decl and len(chunks) < n_decl:
        problems.append(f"{name}: declared {n_decl} chunks but only {len(chunks)} captured")
    with open(os.path.join(out, name + ".txt"), "w", encoding="utf-8") as f:
        f.write(merged)
    print(f"{name:32} chunks {len(used)}/{n_decl or '-'}  chars {len(merged)}  rows {merged.count('@@ROW')}")
print("PROBLEMS: " + ("; ".join(problems) if problems else "none"))

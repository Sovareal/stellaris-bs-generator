# Wiki cross-check tooling

Mandatory before every push and release tag (see CLAUDE.md). Goal: compare the official wiki with what the app
extracts and generates, WITHOUT pushing wiki pages through the model's context.

## Pipeline (about 10K tokens per run instead of 250K+)
1. **App dump**: `WIKI_DUMP_DIR=<dir> ./gradlew :backend:test --tests "*WikiCrossCheckDumpTool"` writes `<dir>/app_dump.json`.
2. **Read the wiki in Chrome** (Claude in Chrome tools). Pages: Origin, Civics, Hive_mind_civics,
   Machine_intelligence_civics, Corporate_civics, Biological_traits, Machine_traits, Commander_traits, Official_traits,
   Scientist_traits, Common_leader_traits. Per page use `browser_batch`: `navigate`, one `javascript_tool` call with the
   prep below, `get_page_text`, then for big pages `window.__chunk(k)` + `get_page_text` for k = 1, 2, ...
   - `get_page_text` is cut at about 65K characters ("too long to check ... Read a smaller part"): read big pages in chunks,
     `split_pages.py` fails loudly if a page is still cut or a chunk is missing.
   - Large tool results are saved to a file and only a 2K preview reaches the model; put all pages in ONE batch.
   - Chrome blocks a public page from posting to localhost (tried, hangs); `javascript_tool` results are capped
     (100 list items, 1000 chars per string), so the saved `get_page_text` file is the channel.
   - Images carry the meaning (required item = its icon, excluded group = preceded by a `No.png` icon), so the prep
     turns images and table structure into text markers.
3. `python -I -X utf8 split_pages.py <work>/pages <persisted-result.json> ...` (merges chunks, verifies completeness).
4. `python -I -X utf8 compare.py <work>` prints only differences (CAP=n lines per section). It also writes
   `wiki_pairs.json`; copy it to `backend/src/test/resources/wiki/exclusion_pairs.json` to refresh the stress test
   `WikiExclusionPairsStressTest` (the real arbiter: can the app GENERATE a combination the wiki forbids?).
5. Triage: game files stay the authority; report every wiki-vs-data conflict to the user; encode confirmed facts as tests.

## Browser prep (JavaScript, run once per page after `navigate`)
```js
const root=document.querySelector('#mw-content-text')||document.body;
root.querySelectorAll('.mw-editsection,style,script').forEach(e=>e.remove());
root.querySelectorAll('.mw-collapsed').forEach(e=>e.classList.remove('mw-collapsed'));
root.querySelectorAll('[style*="display:none"],[style*="display: none"]').forEach(e=>e.style.display='block');
root.querySelectorAll('img').forEach(im=>{const a=(im.getAttribute('alt')||im.getAttribute('title')||'').trim();im.replaceWith(document.createTextNode(' \u27e6'+a+'\u27e7 '))});
root.querySelectorAll('br').forEach(b=>b.replaceWith(document.createTextNode(' \u23ce ')));
root.querySelectorAll('h2,h3,h4').forEach(h=>h.prepend(' @@H '));
root.querySelectorAll('tr').forEach(tr=>{const c=tr.querySelector('td,th');if(c)c.prepend(' @@ROW '+(tr.id||'-')+' ')});
root.querySelectorAll('td,th').forEach(c=>c.prepend(' ||'+c.tagName+(c.rowSpan>1?c.rowSpan:'')+'|| '));
window.__html=root.innerHTML;
window.__chunk=(k)=>{root.innerHTML=window.__html;const rows=[...root.querySelectorAll('tr')].filter(tr=>!tr.querySelector('table'));let cum=0;const idx=rows.map(r=>{const i=Math.floor(cum/45000);cum+=r.textContent.length;return i});rows.forEach((r,i)=>{if(idx[i]!==k)r.remove()});if(k>0)root.querySelectorAll('p,ul,ol,dl,blockquote').forEach(e=>{if(!e.closest('table'))e.remove()});return 'chunks='+(Math.floor(cum/45000)+1)};
window.__chunk(0)
```
Pages with fewer than 65K characters need no chunking (Hive, Machine intelligence civics, Machine traits, Scientist traits).
The Civics tabs (Hive, Machine, Corporate) are separate wiki pages, not hidden tabs.

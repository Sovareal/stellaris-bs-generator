# Wiki cross-check tooling

Mandatory before every push and release tag (see CLAUDE.md). Compares the official wiki with what the app extracts and
generates WITHOUT pushing wiki pages through the model's context. Work dir (cache, state, app dump): `docs/wiki-crosscheck/`
(local, gitignored; override with `$WIKI_WORK`). Reviewed baseline: `known_differences.json` (tracked).

## Routine (2 to 3K tokens when nothing changed on the wiki, about 10K after a wiki update)
1. **Browser, once per session** (any `stellaris.paradoxwikis.com` tab, Claude in Chrome tools). One `browser_batch`:
   - `javascript_tool`: snippet **A** below (stores the prep script in `localStorage`; survives navigation and sessions,
     only re-run when `xc_prep` is missing or this README changes it).
   - `javascript_tool`: snippet **B** (returns `Page:revision;...` for the 11 pages, one short string).
2. `python -I -X utf8 scripts/wiki-crosscheck/run.py plan --revs "<string from B>"` prints which pages changed and how many
   chunks each needs. **If it says NOTHING to fetch, skip to step 4.**
3. Fetch only the listed pages: ONE `browser_batch` for all of them (the result is saved to a file, only a 2K preview
   reaches the model). Per page: `navigate`, `javascript_tool` `(0,eval)('('+localStorage.getItem('xc_prep')+')')()`
   (returns `chunks=N`), `get_page_text` (`max_chars` 500000), then for k = 1..N-1 `javascript_tool` `window.__chunk(k)` +
   `get_page_text`. Then `run.py ingest <saved-result.json>`; it verifies completeness and says which page needs more
   chunks (a page that grew). Close the tab afterwards.
4. `python -I -X utf8 scripts/wiki-crosscheck/run.py check --full`: dumps what the app extracts (Gradle test
   `WikiCrossCheckDumpTool`), compares with the cached pages, classifies against `known_differences.json` and prints ONLY new
   differences, refreshes `backend/src/test/resources/wiki/exclusion_pairs.json`, then runs the stress test
   `WikiExclusionPairsStressTest` (deterministic: `WIKI_STRESS_SEED`, `WIKI_STRESS_N`, default 6000 empires plus rerolls).
   Exit code 1 and `RESULT: ATTENTION` when something is new.
5. Triage NEW items: game files are the authority, wiki text is a fact check; report wiki-vs-data conflicts to the user, fix
   real bugs with tests. After review either fix the cause or add the item to the baseline (`check --baseline-init` adds all
   current items; prefer hand-editing `known_differences.json` for single items). Record the run in PROGRESS.md.

Pages: Origin, Civics, Hive_mind_civics, Machine_intelligence_civics, Corporate_civics, Biological_traits, Machine_traits,
Commander_traits, Official_traits, Scientist_traits, Common_leader_traits.

## Why it is built this way (all learned the hard way)
- `get_page_text` silently cuts at about 65K characters ("too long to check ... Read a smaller part"): pages are read in chunks
  of at most 45K characters of table rows. `ingest` fails loudly if a page is cut or a chunk is missing.
- Large tool results are saved to a file with a 2K preview: put all pages in one batch.
- `javascript_tool` results are capped (100 list items, 1000 chars per string, base64-looking strings blocked) and Chrome blocks
  a public page from posting to localhost (the request hangs), so the saved `get_page_text` output is the only channel.
- The meaning is in images: a required item shows its icon, an excluded group is preceded by a `No.png` icon. The prep script
  turns images and table structure into text markers (`⟦alt⟧`, `@@ROW`, `||TD||`).
- The Civics page holds only standard civics; Hive, Machine and Corporate civics are separate pages.

## Snippet A: store the prep script (run once)
```js
function xcPrep(){const root=document.querySelector('#mw-content-text')||document.body;root.querySelectorAll('.mw-editsection,style,script').forEach(e=>e.remove());root.querySelectorAll('.mw-collapsed').forEach(e=>e.classList.remove('mw-collapsed'));root.querySelectorAll('[style*="display:none"],[style*="display: none"]').forEach(e=>e.style.display='block');root.querySelectorAll('img').forEach(im=>{const a=(im.getAttribute('alt')||im.getAttribute('title')||'').trim();im.replaceWith(document.createTextNode(' \u27e6'+a+'\u27e7 '))});root.querySelectorAll('br').forEach(b=>b.replaceWith(document.createTextNode(' \u23ce ')));root.querySelectorAll('h2,h3,h4').forEach(h=>h.prepend(' @@H '));root.querySelectorAll('tr').forEach(tr=>{const c=tr.querySelector('td,th');if(c)c.prepend(' @@ROW '+(tr.id||'-')+' ')});root.querySelectorAll('td,th').forEach(c=>c.prepend(' ||'+c.tagName+(c.rowSpan>1?c.rowSpan:'')+'|| '));window.__html=root.innerHTML;window.__chunk=(k)=>{root.innerHTML=window.__html;const rows=[...root.querySelectorAll('tr')].filter(tr=>!tr.querySelector('table'));let cum=0;const idx=rows.map(r=>{const i=Math.floor(cum/45000);cum+=r.textContent.length;return i});rows.forEach((r,i)=>{if(idx[i]!==k)r.remove()});if(k>0)root.querySelectorAll('p,ul,ol,dl,blockquote').forEach(e=>{if(!e.closest('table'))e.remove()});return 'chunks='+(Math.floor(cum/45000)+1)};return window.__chunk(0)}
localStorage.setItem('xc_prep', xcPrep.toString()); 'stored ' + localStorage.getItem('xc_prep').length
```

## Snippet B: revision ids of the 11 pages
```js
const t=['Origin','Civics','Hive_mind_civics','Machine_intelligence_civics','Corporate_civics','Biological_traits','Machine_traits','Commander_traits','Official_traits','Scientist_traits','Common_leader_traits'];const j=await(await fetch('/api.php?action=query&prop=revisions&rvprop=ids&format=json&formatversion=2&titles='+t.join('%7C'))).json();j.query.pages.map(p=>p.title.replace(/ /g,'_')+':'+p.revisions[0].revid).join(';')
```

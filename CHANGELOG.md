# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.1.4] - 2026-12-18

### Added

- Great Mosaic origin starts with three civic slots instead of two (a third civic roll and reroll slot appears in the civics panel; rerolling the origin adds or drops it)
- Stellaris 4.6 "Corona Borealis" / Willpower expansion: new civics (Open Stars Sovereignty, Path of the Self, Megacity Architects, Social Concord, Warmongers and their corporate versions) and origins (Great Mosaic, Golden Generation, Lost Makers), plus the Crusader shipset
- Willpower and the other DLCs known to the game appear in the DLC filter automatically; the list is now read from the game's own DLC files, so future DLCs show up without an app update

- Every origin is now generated at about the same rate (all 61 between 1.5 and 1.8 percent of empires); the balance is calibrated automatically from the game data and your DLC settings instead of hand tuned
- Eight player-selectable origins that the generator never produced are now generated: Payback, Scion, Overtuned, Primal Calling, Broken Shackles, Slingshot to the Stars, Imperial Vassal (Imperial Fiefdom) and Shroud-Forged
- Civics and authorities are shown under the name the game gives them for the empire: Mutagenic Spas (Hyper Lubrication Basin with Rogue Servitor), Hospitality Servitor (Rogue Servitor with Forever Cruise), Terravore (Lithoid Devouring Swarm), Mutualistic Intelligence (Hive Mind with the Wilderness origin)

### Fixed

- DLC filtering now covers species traits and shipsets, understands content that needs any of several DLCs (for example Shared Burden), and no longer loses the Megacorp requirement of several 4.6 civics
- DLC names in saved settings that differed from the game's names (Machine Age, The Shroud, First Contact) are migrated, so those DLC toggles now filter correctly
- An unknown DLC or DLC check in the game files can no longer stop the app or silently disable filtering
- Traits that limit the homeworld (Aquatic, Terraphobic) are only offered when a possible homeworld remains; rerolling a civic, origin or nomadic flag with such traits no longer fails, and nomadic empires keep their ark when traits or the origin change
- The species trait budget now counts what origins and civics grant: Overtuned (+2 points, +1 pick), Evolutionary Predators (+1 pick) and Natural Design (+2 points, +2 picks); changing or rerolling them keeps traits within the new budget
- The homeworld planet class now respects civics and origins that forbid it (for example no Volcanic homeworld with Agrarian Idyll, Catalytic Processing, Anglers or Tree of Life); about 1 in 2000 empires used to break this
- Civics are now checked against the restrictions declared by the other side: Lost Makers can no longer end up with Machine Servitor, Assimilator or Terminator, Megacity Architects and Warmongers exclude the civics the game lists as incompatible, and corporate civics are no longer offered to non-corporate empires
- Exclusions the game declares as one block listing several civics were only applied for the first entry (Pleasure Seekers now also excludes Shared Burden, Slaver Guilds, Corporate Hedonism and Dystopian Society)
- Rerolling could duplicate a civic or pair Planetscapers with an origin that forbids it
- Absolute ethics (introduced in 4.6, not selectable at empire creation) are kept out of generation


## [1.1.3] - 2026-12-18

### Fixed

- Stellaris 4.6 "Corona Borealis" compatibility: the game's new `value:name|KEY|@variable|` script value syntax in the civics files stopped the app from starting ("Could not parse 2 game file(s)")
- `civic_corporate_dominion` was offered again because 4.6 changed how it declares that it needs the Megacorp DLC to be absent

### Changed

- The script tokenizer now accepts any character that is not structural instead of a fixed list, so a new punctuation character in a future game update no longer blocks loading
- Toxic Knights shows its nomadic title when nomadic (new in 4.6)


## [1.1.2] - 2026-10-09

### Fixed

- Stellaris 4.5 "Cygnus" compatibility: `ruler? = { ... }` scopes in the game's authority and trait files made the parser skip those files, so no authorities loaded and every Generate click failed with "No compatible authorities"

### Changed

- Game data loading is now strict: if any game file cannot be parsed, or the loaded data is implausibly small, the app shows a clear error listing the affected files (with a "Copy details" button) instead of silently skipping them

## [1.1.1] - 2026-10-01

### Fixed

- Stellaris 4.5 "Cygnus" compatibility: the game's new `!=` comparisons in `00_ethics.txt` made the parser skip the whole ethics file, so every Generate click failed with "Could not pick 3 compatible ethics"
- Trait conflicts hidden behind `initial = no` and `species_potential_add` are now excluded
- Origin/Nomadic icon size and nomadic state handling on reroll
- Desktop app backend connectivity: fixed backend port, corrected CORS origin, `127.0.0.1` for all backend calls, and Tauri v2 environment detection
- Release builds now use the installed backend jar, with production logging enabled
- `stop-dev.sh` no longer silently does nothing when `lsof` is unavailable

### Added

- Nomads DLC support: nomadic empire generation with a Nomadic indicator on the Origin panel, and nomadic title variants for origins such as Storm Chasers
- Dev process cleanup scripts (`scripts/stop-dev.ps1`, `scripts/stop-dev.sh`) for stuck ports 8080/5173
- Graceful backend shutdown on app exit
- Export dialog migrated to Radix Dialog (focus trap, accessibility)

### Changed

- Icon cache is pre-warmed after game data loads
- Backend CORS origins restricted and icon endpoint hardened against path traversal
- Empire generation distribution rebalanced (species classes, fanatic ethics)

## [1.1.0] - 2026-05-01

### Added

#### UI Redesign -- Telemetry Console
- Full UI redesign: three-column telemetry console layout replacing the single-card view
- New primitive components: Panel, MonoRow, Tag, HBar (20-segment budget meter), InlineReroll, RowReroll, ConsoleButton
- IDEOLOGY column: Ethics, Authority, Civics, Origin panels
- GENOME column: Species, Traits, Homeworld, Shipset, Secondary Species panels
- LOGISTICS column: Leader panel with trait display
- Designation banner, status bar, and telemetry keyframe animations
- Post-redesign UX fixes: font scale-up, overflow guards, aria-labels

#### Name Pool
- Name pool extraction from Stellaris game files (ruler names, regnal names, homeworld names)
- Lazy name suggestion at export time via `POST /api/empire/suggest-names`
- ExportModal auto-fills all name fields on open with a "Suggest again" button to re-randomize
- Hand-authored custom name pool across all categories (empire, ruler, regnal, homeworld, system)

#### Tooling
- knip dead-code scanner for the frontend (`npm run knip` in `frontend/`)

### Changed

- Name pool storage: split monolithic `name_pool.json` (96KB, 4895 lines) into `custom_names.json` (hand-authored, 22KB) and `name_pool_extracted.json` (generated, 41KB) -- both compact single-line JSON
- Notifications moved from inline layout flow to fixed bottom-right overlay (no layout jump)
- Settings page now accessible post-setup via gear icon in the header
- DLC content filter added to settings page

### Fixed

- Over-budget trait state: prevent and recover from impossible trait combinations
- `preserveRandomTraits` pick-count trim; removed dead `rerollTraits` code
- Incompatible civics selectively replaced on authority reroll (not full civic wipe)
- Origin names resolved in localization; civics re-rolled on authority change
- MINDWARDEN excluded from random species pool
- Shipset blacklist enforced from `NOR graphical_culture` constraints

### Removed

- Dead code: `NameSuggestionService`, `ErrorToast` component, unused `ErrorResponse` type, unused `badge.tsx` and `card.tsx` shadcn components, unused `formatSeed` function

## [1.0.0] - 2026-02-25

### Added

#### Infrastructure & Tooling
- Initialize git repository with README and gitignore
- Scaffold Spring Boot backend (Task 0.1)
- Scaffold frontend with Tauri 2.0 and sidecar wiring (Tasks 0.2, 0.3)
- Add Tauri build pipeline with bundled JRE and NSIS installer (Phase 30)
- Cross-platform build support with `before-build.js` script
- App branding and custom icons (Phase 31)
- GitHub Actions CI workflow (backend tests + TypeScript type-check)
- GitHub Actions release workflow (3-platform Tauri builds on `v*` tags)
- `scripts/bump-version.js` for syncing version across all manifest files

#### Backend -- Parsing & Extraction
- Implement Clausewitz tokenizer (Task 1.1)
- Implement Clausewitz AST parser (Task 1.2)
- Implement multi-file loader with global variable support (Task 1.3)
- Implement version detection and data cache (Task 1.4)
- Implement game data models and extractors (Phase 2): ethics, civics, traits, origins, species classes
- Icon resolution with DDS-to-PNG conversion and caching
- Extract DTOs to package, add habitability preference
- Civic modifier and description extraction

#### Backend -- Generation & Rules
- Implement rule/constraint engine (Phase 3)
- Implement empire generation engine (Phase 4)
- Gestalt consciousness empire generation (Task 6.1)
- Origin/civic/ethic-aware trait filtering (Task 6.2)
- Single reroll per generation enforcement (Task 6.3)
- Secondary species generation for multi-species origins and civics
- Origin-enforced species traits and Luminary leader multi-trait selection
- Homeworld, shipset, and starting leader generation (Phase 7)
- Species class model, extraction, and trait filtering
- Rarity-weighted origin selection with stratified promotion paths
- Per-trait reroll via `TRAIT_SINGLE` category

#### Frontend -- UI & Features
- TypeScript types, API client, and Zustand store (Task 5.5)
- Layout shell, header/footer, loading/error screens (Task 5.1)
- Empire display card with ethics, traits, and slot components (Task 5.3)
- Generate button, reroll controls, and error toast (Task 5.4)
- shadcn/ui component library, Zustand state, Stellaris theme
- Error handling, settings page, and configurable game path
- Homeworld/habitability preference display
- Game entity icons in the UI
- Save to Game feature (Phase 35)
- Per-trait reroll from the empire card
- Secondary species slot with trait rolling
- Trait-by-trait rolling animation for species and Luminary leader traits (Phase 39)
- Trait preservation, picks fixes, and remove-trait controls (Phase 41)
- No-blink trait roll, color coding, and leader 3-case display (Phase 42)
- Secondary species trait rolling (Phase 43)
- Roll Trait / Done Rolling button animations (Phase 46)
- Auto-dismiss save toast on next click

### Fixed

- Localization display names, homeworld trait constraints, and trait points display
- 13 playtest issues in the generation pipeline (Phase 9)
- CORS for Tauri production origin; hide backend console window on Windows
- Filter non-selectable origins in OriginExtractor
- Show real trait cost for enforced traits (e.g. Aquatic shows +2, not +0)
- Homeworld/habitability preference sync on origin/trait reroll
- Filter civics requiring absent DLC (removes `civic_corporate_dominion`)
- Origin distribution floor: all 46 origins achieve >= 1.5% representation
- Display fixes, generation order restructure, civic-enforced traits
- Count enforced traits against picks/budget; fix export government + leader traits
- Reroll token enforcement and trait budget rolling logic (Phase 40)
- Budget fix, no-blink trait roll, color coding, leader 3-case (Phase 42)
- Shipset enforcement, export names, leader trait styling (Phase 45)
- Resolve 7 issues from manual testing (Phase 44)
- `beforeBuildCommand` path for Tauri 2 CWD resolution
- Wildcard CORS, backend log capture

### Removed

- Civic description/modifier tooltip feature (reverted -- incomplete)

[Unreleased]: https://github.com/Sovareal/stellaris-bs-generator/compare/v1.1.2...HEAD
[1.1.2]: https://github.com/Sovareal/stellaris-bs-generator/compare/v1.1.1...v1.1.2
[1.1.1]: https://github.com/Sovareal/stellaris-bs-generator/compare/v1.1.0...v1.1.1
[1.1.0]: https://github.com/Sovareal/stellaris-bs-generator/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/Sovareal/stellaris-bs-generator/releases/tag/v1.0.0

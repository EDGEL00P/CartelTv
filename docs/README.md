# CartelTV docs

*Owner: repo maintainer · Last verified: 2026-12-01*

Every maintained document in `docs/` is listed here; the dated drafts under `superpowers/plans` and
`superpowers/specs` are working papers and are not indexed. Diátaxis types are noted per entry:
explanation (why it is built this way), how-to (a task, step by step), reference (facts to look up),
status (what exists today).

## Index

| Document | Type | Answers |
|---|---|---|
| [project-brief.md](project-brief.md) | explanation | what the app is, how it is laid out, and which files to read first |
| [playback.md](playback.md) | explanation | how the playback engine survives bad providers (HLS / TS / DASH, live, recovery) |
| [troubleshooting-playback.md](troubleshooting-playback.md) | how-to | a channel misbehaves — what to check, in order |
| [epg.md](epg.md) | explanation | where guide data comes from and how channels are matched to it |
| [modules.md](modules.md) | reference | what each Gradle module holds, dependency rules, and what moves next |
| [primitive-feasibility.md](primitive-feasibility.md) | status | which hard launcher primitives work on this app and this SHIELD, and which do not |
| [design/screen-grammar.md](design/screen-grammar.md) | reference | the screen grammar: four archetypes, one matte stage, one focus readout and one motion budget |
| [design/premium-reference-canvases.md](design/premium-reference-canvases.md) | reference | shipped premium TV interfaces and editorial canvases, described in dp so a screen can be laid out from them |
| [nuvio-on-demand-parity.md](nuvio-on-demand-parity.md) | status | what On Demand can do today, and what is still open |
| [premium-free-techniques.md](premium-free-techniques.md) | reference | which advanced UI/UX techniques and free data sources survive this box, this dependency set and the screen grammar — and which do not |
| [naming-conventions.md](naming-conventions.md) | reference | how names are chosen in this codebase |
| [anti-slop-rules.md](anti-slop-rules.md) | reference | what counts as slop here, how the build catches it, and what is review-only |
| [feed-traps.md](feed-traps.md) | reference | the silent failure modes in ESPN's scoreboard feed, and the guard that catches each |
| [photo-credits.md](photo-credits.md) | reference | credited photography shipped as hero, wallpaper and scene art |
| [handover/CONSOLIDATED.md](handover/CONSOLIDATED.md) | status | the dated engineering log: present state, measurements and known regressions |
| [adr/0001-media3-player-stack.md](adr/0001-media3-player-stack.md) | decision | Media3/ExoPlayer as the engine, one shared recipe |
| [adr/0002-live-failure-ladder.md](adr/0002-live-failure-ladder.md) | decision | fail-fast segment retries under a bounded recovery ladder |
| [adr/0003-epg-one-generation-publishing.md](adr/0003-epg-one-generation-publishing.md) | decision | guide releases publish one generation at a time |
| [adr/0004-guide-source-model.md](adr/0004-guide-source-model.md) | decision | provider guide first, curated extras, guarded matching |
| [vespertv-transplant-reference.md](vespertv-transplant-reference.md) | reference | VesperTV source snapshot mapped to CartelTV terminology, Kotlin contracts, and port order |
| [external-apps-transplant-reference.md](external-apps-transplant-reference.md) | reference | External IPTV apps mapped to CartelTV terminology, Kotlin contracts, license gates, and port priorities |
| [transplant/README.md](transplant/README.md) | reference | Full file manifests and CartelTV/Kotlin reference skeletons for cloned external app snapshots |

## Conventions

- **Update docs with code.** A change that moves a documented fact ships in the same commit as the
  doc update; reviewers treat a stale doc as a bug.
- **Every claim is checkable.** Prefer naming the code (`file.kt`, or a path) over paraphrasing
  numbers that drift. Default values live in code, not in prose.
- **One state column, dated.** Status docs say what *is*, with a state per item.
- **Style:** sentence-case headings, fenced code with a language tag, prose wrapped at ≤ 120
  columns (tables exempt), internal links relative and resolving.
- **Metadata:** each doc carries an owner and a `Last verified:` date, refreshed when its facts are
  re-checked against the code.

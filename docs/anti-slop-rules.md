# Anti-slop rules (CartelTV)

Companion to `~/.claude/rules/no-slop.md` and `android-tv.md`. Applies to every change in this
repo. Each rule states the tell, how to detect it here, and the prevention. AGENTS.md points here.

## 0. Gate before shipping
- Read every line shipped; be able to say why it is there.
- No new dependency without registry verification (slopsquatting).
- No weakening tests/checks to pass. There are no unit tests in this repo (`app/src/test` removed);
  verify with `gradlew.bat :app:compileDebugKotlin` plus device smoke.
- Claims need evidence: file:line, command+output, or screenshot.

### Enforced by the build
`carteltv.source-rules` (`build-logic/src/main/kotlin/SourceRules.kt`) runs `verifySourceRules` before
`preBuild` in `:app`, `:core:common` and `:core:network`. It fails on:
- colour literals and named hues outside `ui/theme/` (`ui/sports/TeamColors.kt` excepted);
- `MaterialTheme.colorScheme`;
- font families, `fontSize` literals and corner radius literals outside `ui/theme/`;
- `Toast.makeText` and `AlertDialog(`;
- emoji and dingbat symbols outside `data/`;
- strings that read only OK, Ok, Submit, Confirm or Yes;
- uplift verbs in strings ("unlock" is left to review: a PIN lock uses it correctly);
- John Doe and Jane Doe;
- `localhost`, `10.0.2.2` and `192.168.*` URLs;
- key, secret, token and password literals, and Google API keys.

`TvDialogs.confirm` requires `confirmLabel`, so the compiler stops a confirm button without an action name.

A violation is fixed in the code. A rule changes only when it is wrong for a real case, never to pass a build.

Everything else in this file is review-only, because a pattern cannot decide it: cancellation swallowing,
gradients, `CircleShape`, state architecture, missing states, layout shift, N+1, optimistic updates. TODO
markers and "lorem ipsum" are not in the gate; only the Claude Code hook `~/.claude/hooks/no_slop.py`
blocks them, so check for them when another tool wrote the change.

## 1. Visual & UI
| Tell | Detect here | Prevention |
|---|---|---|
| Default-library look (unstyled M3 lavender `#6750A4`/`#D0BCFF`) | `MaterialTheme.colorScheme` defaults; any `Color(0x…)` outside `ui/theme/` | Surfaces/inks only from `SeasonalTheme`/`ThemeSemantics`; `Color(0x…)` only in `ui/theme/` (and team/league colours as data) |
| Template homogeneity (hero + 3-card grid + stat strip) | Repeated identical card rows; `tracked caps` eyebrows over every heading | One radius per shelf; vary section treatment; no `WORD — fragment` labels or `01/02/03` markers |
| VibeCode purple/lavender leak | `Color(0xFF…)` violet/indigo in non-theme; gradient text; neon edges | Accent from theme only; gradients only in hero/scrim cases (android-tv.md) |
| Bento-grid syndrome | Asymmetric boxes with no hierarchy | Cards span whole columns of the 12-col grid; one hierarchy per screen |
| Decorative filler (blobs, glassmorphism, unmotivated blurs) | `Blur`, translucent panels with faint white border outside tab bar | Glass only on tab bar; no glow blobs/neumorphism |
| Emoji-icon navigation | Emoji in UI text/composables (✓✗ are symbols standing in for icons) | Icons only via `ui/theme/PhosphorIcon.kt`; profile faces in `Profiles.kt` are the only exception; no emoji in notifications |
| Generic font pairing | New font families; sizes outside `ThemeSpec.Type` | Only families in `res/font` via `ThemeTypography`; sizes from `ThemeSpec.Type` |
| Contrast/token drift | `Color(0x…)` in screens; random spacing | Tokens only; spacing from the single scale; check on device in Standard picture mode |

## 2. UX & Interaction
| Tell | Detect here | Prevention |
|---|---|---|
| Happy-path bias | Screens with no empty/loading/error branch | Every screen handles loading/empty/error/offline (use `PageStateViews.kt`) |
| Missing boundary states | `PageStateContent` callers; `if (data != null)` without else | Add empty/error/loading to every async surface |
| Hover-only ergonomics | `Modifier.pointerInput`/hover without D-pad equivalent | All functions reachable via D-pad (up/down/left/right/select/back); no Menu/touch/pointer-only |
| Focus-trap / a11y blindness | Missing `FocusRequester`/initial focus; no focus ring | Every screen has one deliberate initial focus; use `ThemeSpec.Focus` ring; never lose focus on reload |
| Modal & toast fatigue | `AlertDialog` for trivial confirms; `Toast` | Transient confirmations via `StatusMessageHost`; back closes topmost transient |
| Layout shift/jitter | `Modifier` sizes changing with async data | Fixed slots; images requested at slot size; `graphicsLayer` for animation |

## 3. Copy & Microcopy
| Tell | Detect here | Prevention |
|---|---|---|
| Synthetic copy (delve, unleash, elevate, seamlessly) | grep for uplift verbs | Say the specific thing in user terms; no buzzword bloat |
| Placeholder realism (John Doe, Acme, fake metrics) | grep for `Lorem`/`John Doe`/`foo` | Real data or real empty state; never sample data on screen |
| Buzzword bloat | Vague slogans in UI strings | Verb + noun action labels; tracked caps only for pairing codes/stage eyebrow |
| Ambiguous action labels | "Submit"/"Confirm"/"OK" buttons | "Close", "Save profile", etc.; `·` joins metadata only |

## 4. Frontend & State Architecture
| Tell | Detect here | Prevention |
|---|---|---|
| Logic-in-view leakage | Business calls inside `@Composable` | Hoist logic to ViewModel/use-case; composables render state |
| State sync bugs | Duplicating server state into local `remember`/`mutableStateOf` | Single source of truth; flow from data layer |
| Prop-drilling sprawl | Composables with 5+ params of callbacks/data | Use composition/hoisted state; extract |
| Unthrottled effect loops | `LaunchedEffect(Unit)` re-running; missing keys | Key effects to their inputs; `LaunchedEffect(id)` not `LaunchedEffect(Unit)` for data |
| Hardcoded magic numbers | Inline dp/px/sp literals in screens | Use `ThemeSpec` tokens; named constants for domain values |
| Reinvented primitives | Custom dialogs/dropdowns | Use `ui/components/TvDialog.kt`, existing components; accessible primitives |

## 5. Backend, API & Data
| Tell | Detect here | Prevention |
|---|---|---|
| Prototype drift | Inconsistent endpoint naming/shapes | Follow `core/network` patterns; one response shape per resource |
| Hallucinated contracts | Frontend reading fields backend never returns | Verify field exists in client/decoder before use |
| Silent error swallowing | `catch (e: Exception) {}` without rethrow; `runCatching` around a suspend call | Use `suspendRunCatching` when the guarded block contains a suspend call; pure synchronous parsing/cleanup may keep stdlib `runCatching`; never empty catch; log with context |
| N+1 query blindness | Network calls inside loops | Batch; use `ScatterGather`/parallel helpers |
| Optimistic data corruption | UI updated before persistence confirmed | Confirm persistence, then update; rollback on failure |
| Schema-last modeling | Unstructured JSON blobs for structured data | Normalized relations; typed models |

## 6. Performance, Security & Production Readiness
| Tell | Detect here | Prevention |
|---|---|---|
| Bundle/asset bloat | Importing whole libs; unoptimized images | Request images at slot size; lazy rows with stable keys + content types |
| Phantom edge-case engineering | Factories/abstractions for non-existent features | Smallest change at cause; no speculative generality |
| Fake test coverage | (no tests in repo) | Verify via compile + device smoke; don't claim unverified |
| Comment clutter | Narrating syntax line-by-line | Comments explain why, not what |
| Client-side secret exposure | API keys in `res/`, `BuildConfig`, or source | Secrets only on backend or user-supplied; never in APK; rotate if leaked (OWASP mobile) |
| Raw response bodies in logs | `Log.*${body}`, `body.take(n)` | Log status code and length only; redact URLs with `HttpSupport.redact` |
| Worked-on-my-machine | `localhost`/`127.0.0.1` in release paths; missing env validation | Config from validated sources; no hardcoded dev hosts in prod flows |

Open exception, not a precedent: `app/build.gradle.kts` injects `TG_API_ID`, `TG_API_HASH`, `YT_CLIENT_ID` and `YT_CLIENT_SECRET` from env/`local.properties` into `BuildConfig`. None is committed, but all ship in the APK. Moving them off-client needs a backend or user-supplied config and is a product decision recorded in `docs/handover/CONSOLIDATED.md`; no privileged secret may be added under this exception.

## 7. Android TV specifics (android-tv.md)
- Focus is the primary interface; one focused element always; distinctive high-visibility ring (>=2dp, 3:1).
- No full-pill shapes; radii 6/8/12/16dp only; nothing fully rounded.
- 5% safe area (48dp L/R, 27dp T/B); backgrounds bleed, text/controls inside.
- Lazy rows/grids with stable keys and content types; no recomposition on focus move (hoist state, `graphicsLayer`).
- Motion only orients; durations 150/200/300ms only.
- Real data only; offline/empty state when feed down.

## 8. Cancellation (coroutine correctness)
- `runCatching` swallows `CancellationException`, breaking structured concurrency.
- In suspend code use `core.SuspendCatching.suspendRunCatching` when the guarded block contains a suspend call; that is the only way `CancellationException` reaches the block. Pure synchronous parsing/cleanup inside `withContext(IO)` may keep stdlib `runCatching`.
- Never `catch (e: Exception)` in suspend code without rethrowing `CancellationException`.

## 9. Prevention playbook (research-backed specifics)

### Frontend state
- Prop drilling: prefer composition (compound components) and feature-scoped stores over 5+ param passing; avoid global state just to dodge drilling (sticky, unclear ownership).
- Logic-in-view: separate logic from presentation; composables render state, side effects keyed to inputs (`LaunchedEffect(id)`, not `Unit`).
- Unthrottled effects: `derivedStateOf` for derived values; immutable/stable models (`@Stable`/`@Immutable`); stable keys in lazy lists (IDs, not positions).

### Backend/data
- N+1: batch with JOINs or batched queries; never network/DB calls inside loops; use `ScatterGather`/parallel helpers.
- Hallucinated contracts: verify every field exists in decoder/client before reading.
- Optimistic updates: confirm persistence, then update; rollback on failure.
- Schema-last: typed models over unstructured JSON blobs; don't store queryable data in Serialized LOB.

### Over-engineering
- Rule of Three: no abstraction until a second real case exists; prefer concrete + micro-generalization; speculative generality charges rent in onboarding/review.

### Copy
- Button labels = verb + noun ("Delete this workspace", not "Submit"/"Confirm"/"OK"); answer "what happens next / can I undo / is it safe".
- Never placeholder-only labels (disappear on input, tax memory, break a11y); persistent label + placeholder as format example.
- No synthetic uplift verbs (delve, unleash, elevate, seamlessly) or buzzword slogans.

### Performance/security
- Images at slot size; lazy rows with stable keys + content types; no whole-lib imports.
- Secrets never in APK/resources/BuildConfig; move privileged ops to backend; short-lived scoped tokens; rotate if leaked.
- No hardcoded dev hosts in prod flows; validate env/config.

### UX interaction
- Every async surface has loading/empty/error/offline states (where slop hides).
- Hover-only → must work on touch/D-pad/keyboard; focus rings visible; tab order sane.
- Modal/toast fatigue: no trivial confirms; use `StatusMessageHost` for transient confirmations.
- Layout shift: fixed slots; images sized to slot.

## 10. Names, titles and labels (code, files, UI, docs)

A name is a claim about what a thing is. If it would fit any app in the category, it says nothing, and
someone has to open the file or press the button to find out.

### Code and files
- One top-level type per file: file named exactly after it, PascalCase, `.kt`. Several related
  declarations: file named for what they do together. Never `Utils.kt`, `Helpers.kt`, `Misc.kt`,
  `Common.kt` (Kotlin coding conventions; Android Kotlin style guide).
- Types are nouns or noun phrases from the domain; functions are verb + object. `PaymentProcessor`
  not `PaymentManager`, `calculateTax` not `doTaxCalculation`. `Manager`, `Helper`, `Util`,
  `Processor`, `Handler`, `Data`, `Info`, `Common` are placeholders for a decision nobody made
  (SSW Rules, "Do you avoid generic names like manager or helper?").
- No temporal or diff names: `New`, `Old`, `Enhanced`, `V2`, `Improved`, `Temp`, `Legacy`. If the
  behaviour changed, the old name and the old code go.
- A name made of two joined concepts (`VoicePipeline`, `AssistantRole`) is fine only while it does
  both jobs; the third responsibility splits the file, not the name.
- Receiver/service/activity names say their one job: `FindMyRemoteVisibilityReceiver`, not
  `AssistantVisibilityReceiver`; `CartelVoiceSessionService`, not `AssistantHelperService`.

### UI strings
- Sentence case. Tracked caps stay the pairing code and the stage eyebrow, nothing else.
- A control label is verb + object and says what happens next: "Save and continue" when it saves,
  "Continue" when it does not; "Delete draft", not "Submit", "Confirm", "OK", "Go", "Click here"
  (GOV.UK Design System button and link guidance).
- No uplift or AI vocabulary in any label, title, error or status: unlock, supercharge, elevate,
  seamless, effortless, next-gen, smart, AI-powered, magic, sparkle, reimagined.
- A screen title names the thing, not a feeling: "Recordings", not "Your shows, your way".
- One term per concept across the product; a second word for the same idea is a bug.
- TV copy is a label or a short fact, never a sentence of explanation.

### Docs, handover notes and commit subjects
- A heading says what changed and where it now lives: "Cartel Assistant claims the assistant role",
  not "Hijacking Google Assistant", "Voice, reimagined" or "Supercharged mic".
- No metaphor verbs for work (hijack, take over, slay, crush), no marketing adjective, no emoji.
- Handover files are `yyyy-mm-dd-<topic>.md`; the consolidated section repeats the date and a plain
  topic ("assistant role", "focus ring"), not a slogan.

Detection: grep the diff for the words above before reporting. If a name or label would fit three
other apps unchanged, replace it with the specific thing this one does.

## Verification before reporting
- `gradlew.bat :app:compileDebugKotlin` passes.
- Changed flows driven on device with D-pad; screenshots judged against "Finished means".
- Handover note updated in `docs/handover/CONSOLIDATED.md`.
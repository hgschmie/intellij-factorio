# FDE 1.2.0

The packaged plugin passed 121 tests in the default suite on IntelliJ IDEA 2026.2. This includes 120 unit tests and one live debugger test that launched Factorio 2.1.28 twice.

All 118 separate platform tests passed on both IDEA 2026.2 (262.8665.258) and 2026.3.2 (263.9005.84) on Apple silicon. We ran 107 tests headlessly and 11 with desktop windows. The native module filter test used IntelliJ’s headless test services with a real Swing window because the mock tool window cannot supply a native decorator. The generated API tests used matching game data and JSON files.

A direct disconnect at a breakpoint in standalone Factorio 2.1.28 reproduced [game issue 137219](https://forums.factorio.com/viewtopic.php?t=137219) on macOS. FDE keeps the workaround that resumes the game before shutdown. The standalone probe exited cleanly three times with that change. The packaged shutdown code stopped headless Factorio 2.1.28 at a breakpoint on Linux ARM64 in 87 ms.

The release matches the final development ZIP for all 226 FDE classes and for every bundled FMTK file. JetBrains Plugin Verifier found both FDE and EmmyLua2 0.30.0-240 compatible with both IDEs using LSP4IJ 0.31.0. FDE still has six internal API usages in LSP4IJ.

The EmmyLua analyzer passed smoke tests for macOS, Linux and Windows on x86_64 and arm64. See the [release notes](releases/1.2.0.md) for details of the test environments.

# FDE 1.1.2

On Apple silicon, the release ZIP passed 120 unit tests on IntelliJ IDEA 2026.2. It passed 108 headless integration tests on each of IDEA 2026.2 and 2026.3.1. The live desktop game test and two native profiler window tests were excluded. The packaged shutdown code also stopped headless Factorio 2.1.28 at a breakpoint on Linux ARM64. The game exited with code 0 in 95 ms.

All 221 classes and bundled FMTK files match the reviewed 1.1.2-dev ZIP. JetBrains Plugin Verifier found both IDEs compatible with official LSP4IJ 0.31.0 and EmmyLua2 0.30.0-228. LSP4IJ 0.31.0 is now the minimum. The companion ZIP is identical to 1.1.1. See `build/logs/release-1.1.2/` and the [release notes and downloads](releases/1.1.2.md).

# FDE 1.1.1

On Apple silicon, the release ZIP passed 96 unit tests with IntelliJ IDEA 2026.2. The opt-in desktop game test was skipped. All 85 integration tests passed on both IDEA 2026.2 and 2026.3.1. JetBrains Plugin Verifier reported compatibility on both IDEs with unchanged API findings. All 198 compiled classes and the bundled FMTK files match the final development ZIP. EmmyLua2 0.30.0-228 is unchanged from 1.0.2. See `build/logs/release-1.1.1/` and the [release notes and downloads](releases/1.1.1.md).

## Mod locations and links

The packaged plugin passed 96 unit tests with the opt-in game test skipped, plus all 77 platform tests on each of IntelliJ IDEA 2026.2 and 2026.3.1. JetBrains Plugin Verifier reported compatibility on both builds with the same API findings as 1.1.0-dev. Results are in `build/logs/mod-links-final/`.

The red badge build passed 96 unit tests with the opt-in game test skipped and ten focused platform tests on each of IDEA 2026.2 and 2026.3.1 on macOS. The Project view renderer tests check **In mods folder**, link and unlink transitions, occupied names and mismatched folder names. A separate test checks the tooltip for an invalid home and for an external source when linking is unavailable. All four badges rendered identically across the two IDEs in light and dark themes. Plugin Verifier found no changes in API usage warnings on either IDE. See `build/logs/mod-location-error/`.

On Windows, IDEA 2026.3.1 with the earlier three-badge build showed green badges on both correctly named modules under a custom home's `mods` folder. A misnamed folder showed the expected name from `info.json`. Switching back to the inherited Steam installation refreshed all four modules. The external module had an inline warning but its hover said **Not linked**. The red badge build moves the reason and expected path into the tooltip.

After installing the revised ZIP on Windows and restarting IDEA 2026.3.1, IntelliJ confirmed the FDE update. The external `fde-hand-crank_0.1.0` module displayed a red exclamation badge in place of the empty circle. The user hovered over the module and confirmed the error message looked correct.

All ten mod discovery and location tests also passed on Linux ARM64 in Docker. Windows uses direct folders.

On Apple silicon, standalone Factorio 2.1.27 loaded an unversioned symlink from the selected home's `mods` directory. A native DAP client hit line 13 in the external checkout's `control.lua`, verified the source path and evaluated `count + 1` as 42. See `build/test-work/mod-links-live/evidence/linked-source.jsonl`.

## Native debugger shutdown

Stopping at a Lua breakpoint reproduced a game-side hang in a standalone Python client. In Linux ARM64 Docker runs with a new save and a four-line mod, 2.1.21 exited normally. Every build from 2.1.22 through 2.1.27 was still running 15 seconds after sending `terminated`. The tests used a short benchmark because headless Factorio rejects the debugger with `--start-server`. See `build/test-work/dap-versions/report-runs/`.

The [macOS 2.1.23 capture](PROFILING.md) and the 2.1.27 sample below show the same wait. In the Python client, sending `continue` before `terminate` allowed all seven Linux builds and standalone macOS 2.1.27 to exit normally. See [Factorio issue 137219](https://forums.factorio.com/viewtopic.php?t=137219).

With the Java client and a breakpoint on every tick, 2.1.27 could pause again before processing `terminate`. FDE now clears the current adapter's line breakpoints before resuming a paused thread. An isolated Java harness loaded the packaged shutdown code on Linux ARM64 and hit the breakpoint on each of 2.1.21 through 2.1.27. All seven processes exited with code 0 in 56–93 ms after Stop. See `build/logs/dap-137219/linux/run-*-clear.log`.

On Linux ARM64, headless Factorio 2.1.28 (88205) still hung in three out of three runs when stopped at a breakpoint without the workaround. With the 1.1.1 release JAR, the game hit the breakpoint and exited with code 0 in 105 ms after Stop. See `build/test-work/dap-versions/retest-2.1.28/results.txt` and `build/logs/release-1.1.1/linux/stop.log`.

## Steam launch

On Apple silicon, the macOS Steam edition of Factorio 2.1.27 (88162) accepted the native adapter's initialize and launch requests, hit the fixture mod's breakpoint, inspected variables, evaluated expressions and stepped into, out of and over Lua code. The same executable returned its version and advertised `--dap` in its help output.

On Windows, the user confirmed that starting a debug session launched Factorio from the Steam installation. Breakpoint handling and shutdown remain unverified on Windows.

Before the workaround, the opt-in real-game test failed its process-exit assertion after the game reported `Goodbye` and sent `terminated`. A separate protocol run reproduced the hang. A macOS process sample showed the main thread joining the debug-adapter thread, which was waiting inside `LuaDebugAdapter::update`. Closing stdin after the disconnect request did not release it. Evidence is in `build/test-work/steam-debug-111/evidence/`.

With the workaround, the packaged plugin passed all 97 tests including the native protocol test. Both Steam launches hit the fixture breakpoint, stepped through Lua, cleared the session breakpoint, resumed, terminated and exited with code 0. See `build/test-work/dap-protocol/session-13241630047107272815/`. The test uses the plugin's shutdown code directly with the game. IntelliJ's Stop action is tested separately using a controlled adapter.

All 31 Stop, restart and REPL tests passed on each of IDEA 2026.2 and 2026.3.1. The tests verify that IntelliJ keeps its breakpoint, running sessions receive no extra resume, and a missing cleanup response or failed resume cannot block termination. JetBrains Plugin Verifier reported compatibility on both IDEs with unchanged API findings. Results are in `build/logs/dap-137219/`.

# FDE 1.1.0-dev

The packaged plugin passed 91 unit tests and 75 IntelliJ platform tests on each of IDEA 2026.2 and 2026.3.1 on macOS. The opt-in real-game test was skipped. Platform tests cover settings migration, welcome-screen defaults, module imports, launch arguments and two modules using separate API and game data folders. Directory fixtures cover standalone and secondary Steam libraries for macOS, Windows and Linux. JetBrains Plugin Verifier reported compatibility on both IDE builds.

# FDE 1.0.4-dev

The packaged plugin passed 89 unit tests and 74 IDE tests on each of IntelliJ IDEA 2026.2 and 2026.3.1. The opt-in real-game test was skipped. The settings regression goes through the welcome-screen configurable, imports a mod with the existing-sources builder, changes the IDE toolchain and verifies inherited and explicitly overridden paths. JetBrains Plugin Verifier reported compatibility on both IDEs.

# FDE 1.0.3-dev

API docs detection uses the installation root for Windows and Linux executables under `bin/x64`. The five path and mod tests passed on macOS, including the Windows, Linux and macOS layouts and an explicit docs override. Verified the version and resolver in the installable development ZIP.

# FDE 1.0.2

The released FDE and EmmyLua2 0.30.0-228 archives passed 87 unit tests and 73 IDE integration tests on each of IntelliJ IDEA 2026.2 and 2026.3.1 on Apple silicon. The opt-in real-game test was skipped. JetBrains Plugin Verifier reported compatibility for both plugins on both IDEs with the existing API findings.

All six packaged language servers match the patched analyzer binaries tested on macOS, Linux and Windows. Comparing the contents of both plugin archives against 1.0.1 verified that only the platform binaries, their analyzer pins and plugin version metadata changed. [Release notes and downloads](releases/1.0.2.md)

# FDE 1.0.1

The packaged FDE ZIP passed 87 unit tests and all 73 IDE integration tests on each of IntelliJ IDEA 2026.2 (262.8665.258) and 2026.3.1 (263.8311.190) on macOS arm64. The opt-in real-game debugger test was skipped. The suites loaded the release JAR with EmmyLua2 0.30.0-226 and official LSP4IJ 0.30.3. JetBrains Plugin Verifier reported compatibility on both IDEs, with the same API findings as FDE 1.0.0.

The packaged FMTK CLI reports `2.2.0-15`. The release check matched all six analyzer source pins, confirmed the FDE icon resources in the JAR, and rendered the colored and outlined Terminal Gear on light and dark backgrounds. [Release notes and downloads](releases/1.0.1.md)

# FDE 1.0.0

The release ZIP contains the same 183 application classes, resources and bundled
FMTK as 0.9.11-dev. The descriptor and manifest carry version 1.0.0.
JetBrains Plugin Verifier reported compatibility on IDEA 2026.2 (262.8665.258)
and 2026.3.1 (263.8311.190) with EmmyLua2 0.30.0-223 and LSP4IJ 0.30.3.
Its API findings on each IDE match the development build. The standalone macOS
arm64 analyzer matches the executable inside the companion plugin byte for byte
and passed an LSP initialization and shutdown check.
[Release notes and downloads](https://github.com/hgschmie/intellij-factorio/releases/tag/v1.0.0).

# FDE 0.9.11-dev (2026-12-09)

Install `intellij-factorio-0.9.11-dev.zip` together with EmmyLua2 0.30.0-223
and official LSP4IJ 0.30.3. The FDE development analyzer pin is `4917ce6c7`.
The packaged Lua language-level test passed on IDEA 2026.2 and 2026.3.1.

# FDE 0.9.10-dev with official LSP4IJ 0.30.3 (2026-12-07)

The workspace pairs the existing Factorio distribution with EmmyLua2 0.30.0-221
and the official LSP4IJ release. IntelliJ’s debug adapter template chooser finds
**EmmyLua Debug Adapter (Lua)** on IDEA 2026.2 and 2026.3.1.
See the [installation guide](../README.md#install-and-configure).

# FDE 0.9.10-dev — runtime geometry, colors and property types (2026-11-19)

FMTK revision `73d44dcd4d0d128a51947393c71c55c632806722` supplies the generated Factorio
annotations. They distinguish the geometry, colors and render targets returned
by the game from the forms accepted as inputs. GUI styles, research queues
and tile filters use their documented read and write types. The analyzer is
EmmyLua2 0.30.0-220.

The packaged CLI reproduced all 1,171 files in the Factorio 2.1.25 reference
output. On IntelliJ IDEA IU-262.8665.258 and IU-263.7307.200, the packaged JAR
passed the cache-upgrade, asymmetric-property and runtime-shape tests using the
bundled CLI. The runtime test checks valid geometry and member access and keeps
the type warning for assigning a style object where the game expects its name. JetBrains Plugin Verifier
1.411 reported compatibility on both IDEs with the same API findings as 0.9.9-dev.

# FDE 0.9.9-dev — runtime position types (2026-11-19)

This release bundles FMTK revision `3e9460e6a955019ae2af4f1966edaba19c901047`.
Generated EmmyLua annotations expose named coordinates on runtime position reads.
Both named coordinates and positional tuples remain valid inputs. Records used as
both inputs and outputs retain their public type so a mod can edit a returned
record and pass it back to the game. The development analyzer pin is
`7512c454f0eefc868a7fbb8a9e83e1e9fdc1646c` from EmmyLua2 0.30.0-220.

The packaged generator reproduced all 1,171 files from the reviewed Factorio
2.1.25 generator output and selected a new definitions cache. The generator
upgrade and asymmetric API integration tests passed with the packaged plugin JAR
on IU-262.8665.258. JetBrains Plugin Verifier 1.411 reported the ZIP compatible
with that IDE and IU-263.7307.200 using EmmyLua2 0.30.0-220 and LSP4IJ
0.30.0-SNAPSHOT-18. Both IDEs reported the same API usages as FDE 0.9.8-dev.

# FDE 0.9.8-dev — IntelliJ IDEA 2026.2 and 2026.3 (2026-11-18)

The distribution was compiled against IDEA 2026.2 (IU-262.8665.258). Its
descriptor accepts builds 262 through 263.*. On 2026.3 the Problems tab uses
the bundled Problems View plugin. Filtering a profiler recording retains the
path captured at import, including after the original file is moved or deleted.

JetBrains Plugin Verifier 1.411 reported the same ZIP compatible with
IU-262.8665.258 and IU-263.7307.200 using EmmyLua2 0.30.0-219 and LSP4IJ
0.30.0-SNAPSHOT-18. Both reports list eight internal and 47 experimental API
usages. The 2026.2 report lists 15 deprecated usages. The 2026.3 report lists
13 deprecated usages and one usage scheduled for removal.

All 73 IDE integration tests passed on IU-263.7307.200. On IU-262.8665.258,
72 passed on the first run. The closed-file Lua diagnostic test timed out,
then passed with its original 30-second timeout when rerun from the project
checkout. Both IDEs loaded the same packaged FDE JAR and exercised the
Factorio Problems tab and profiler filtering.

# EmmyLua2 0.30.0-216 — train-tracker fixes (2026-11-05)

The development analyzer pin is `7fda1835e6b0a1446affae363fbb27abe5b89852`.
UP-145 clears the false runtime-member assignment warning in train-tracker's
framework/prototypes/data-util.lua:68; UP-146 clears two false generic argument
warnings in stdlib/area/area.lua. The exact packaged server removes those three
warnings with no additions and matches the approved source's diagnostics.

The packaged server completes all27 compaktcircuit files in
5.223s and retains all52 accepted frozen LSP observations by
exact native-binary identity. All48 exact packaged-client tests and19 relevant
FDE native language/API/cache tests pass without failures or skips. All379
client classes and non-arm64 server payloads are unchanged from215. The combined
source retains425 language-server tests and workspace static checks; earlier
full-suite scopes and historical comparator exceptions remain documented in the
source integration receipts.

FDE stays at0.9.7-dev with its existing ZIP. Only its development analyzer pin
and release documentation change. LSP4IJ18 and FMTK `880e0075` remain unchanged.
The custom analyzer applies to macOS arm64. Nothing is installed into the IDE.
Evidence: `../../memory/findings/F-20261105-train-tracker-release216/`.

Earlier acceptance records follow.

# EmmyLua2 0.30.0-215 — analyzer-only update (2026-11-03)

The development analyzer pin is `5b465dde700adbf5933d9c4476efe1b0d23113a1`.
Approved UP-124 and UP-033/UP-078 performance corrections eliminate the
compaktcircuit recursive-call stall. The exact packaged server completes all
27 frozen mod files in 5.522 seconds including startup and indexing, with
unchanged diagnostic payloads. All 52 accepted frozen LSP observations match;
that replay is retained by exact native-binary identity.

The exact 215 archive passes all 48 EmmyLua2 client tests and all 19 relevant
FDE native language/API/cache tests with no failures or skips. Frozen dependency
and fixture hashes remain unchanged. The first client attempt aborted during
sandboxed macOS application registration; the unchanged retry outside the
sandbox passes. All 379 client classes are identical to build 214. The analyzer
composition has the same tree as the validated private source: 3,867 workspace
passes / 30 existing ignores, plus the final convergence regression among 54
focused cases; static checks pass. Repeated suites retain the earlier full-run
PASS for the unchanged linear stress test. The historical LTN203 comparator
exception is unchanged.

FDE stays at 0.9.7-dev with its existing ZIP; this changes only its development
analyzer dependency and documentation. LSP4IJ stays at 0.30.0-SNAPSHOT-18 and
FMTK at `880e00756d3b096ba74a51d3e134b492ff6e5777`. Prior FDE unit and verifier
coverage below is retained, not rerun. The custom analyzer applies to macOS arm64;
other platform payloads are unchanged. Nothing is installed into the regular IDE.
Exact evidence: `../../memory/findings/F-20261103-compaktcircuit-release215/`.

Previous release acceptance follows.

# FDE 0.9.7-dev — game-compatible changelogs (2026-11-02)

UP-100's complete-entry exemption is reverted because Factorio rejects repeated
physical entry/continuation lines within the same version and category. The
FMTK pin is `880e00756d3b096ba74a51d3e134b492ff6e5777`. The independent maintained
branch now contains only corrected regression coverage above upstream; its prior
source and rejected proposal are preserved as history.

The restored checker passes45 focused/LSP tests, including10 duplicate-line
regressions. Clean-checkout typechecking and affected-file ESLint pass. The source
branch has the same two unused-field typecheck errors as its exact upstream base;
the maintained work branch includes the existing fixes and typechecks cleanly.
The original checkout's broad TypeScript glob also included old checkouts under
build/; the successful clean check uses the exact same work commit and no changed
compiler configuration.

The rebuilt ZIP passes plugin-structure validation and13 fresh packaged-CLI
protocol checks. These cover credits, repeated first/continuation/nested lines,
category/version scopes, reopened categories, blank lines, LF/CRLF links and the
frozen real LTN changelog. The original LTN diagnostic is restored at line23,
referring to line21; the source fixture is unchanged.

All183 product classes match0.9.6-dev exactly. Other non-FMTK ZIP contents
are unchanged except the product JAR name and its manifest/plugin version.
EmmyLua2 0.30.0-213 and LSP4IJ 0.30.0-SNAPSHOT-18 are unchanged. Therefore the
same-day87-unit/19-native validation and verifier assessment below are reused,
not rerun: Compatible, with8 inherited internal-API uses causing the strict task
to fail (also15 deprecated/47 experimental uses). No policy is relaxed.

The original ZIP remains in build/distributions/ and the installable copy is
published in ../plugins/. The same tested bundled CLI is distributed separately
in FMTK's build/distributions/. Nothing is installed into the regular IDE.
Exact hashes, inputs and diagnostics: `../../memory/findings/F-20261102-up100-game-changelog/publication.json`.

Previous release acceptance follows.

# Refreshed analyzer and FDE 0.9.6-dev — consumer acceptance (2026-11-02)

The coordinated dependencies are EmmyLua2 **0.30.0-213** (analyzer
`06b0960b4a3c63036a975f849ffa0e9f26f734b1`) and LSP4IJ **0.30.0-SNAPSHOT-18**.
FDE updates its editor-cache invalidation call for EmmyLua2's project-scoped API;
the development version is **0.9.6-dev**. FMTK remains pinned to
`1c1db13d8543714bbf4471ff9db7c63bea2238fc` for this release.

The exact213 archive passed all19 relevant native language/API/cache checks and
all87 unit tests, with the existing opt-in real-game test skipped (88 discovered).
The generated-API hover test now passes: independent analyzer UP-144 restores
the method return type that current upstream omitted from the hover. Inferred
types are unchanged. Frozen API/mod/plugin inputs are hash-verified unchanged.
The28 earlier debugger/profile cases are retained prior coverage, not rerun here.

The analyzer's approved composition includes all79 maintained heads covering97
active fixes. Its420 language-server tests and static checks pass; unchanged
analysis code retains the recorded3,848-test full-workspace validation with30
existing ignored tests. All52 protocol responses match the approved pre-hover
composition; the separate hover fixture restores the expected nullable return.
Historical baseline differences and the LTN203 comparator exception remain
explicitly assessed in the workspace release receipts.

Only the macOS arm64 analyzer contains these local patches. The held212 archive
and its failed hover test remain preserved, along with accepted209 and earlier
FDE/LSP archives. No regular IDE installation is performed. Build/verifier and
publication outcomes, exact archive hashes and source IDs are in
`../../memory/findings/F-20261102-generated-api-hover/`; see its
`fde213-package.json` and `publication213.json` for final distribution status.

Plugin Verifier reports **Compatible** against IU-262.11879.100 with the exact
213/LSP18 dependencies: no unresolved classes or binary compatibility problems.
The strict Gradle task exits unsuccessfully for eight internal API usages; all
eight flagged call sites are unchanged from the prior FDE source. It also reports
15 deprecated and 47 experimental API usages. No verifier policy was changed and
no warnings were suppressed. This retains the documented development-release
limitation; it does not represent a clean strict-verifier pass.

The final ZIP's 183 product classes exactly match the native test sandbox.

Historical acceptance records follow.

# EmmyLua2 build 208 with FDE 0.9.5-dev — consumer acceptance (2026-10-26)

The development analyzer pin is `82345f4b17be2aa7c2b2bcbe0b47a6b18c1ad671`.
This appends the reviewed UP-015 amendment `7704989b` to accepted build 207;
there is no additional upstream-base refresh. EmmyLua2 **0.30.0-208** ZIP SHA-256:
`ddfba329aa9ad40ddd952a7eeda833d1a248b3efa607e8cac2e2759683b39e30`.
Its macOS arm64 executable is
`825728a5a5c32882c190d6a8226f199c2c0fe199a1b0b65b79a280ce937753d6`, mode 0755.
Final source differs from tested `544a45f8` only in documentation; crates and
Cargo inputs are identical. Packaging is `e1eb9542`. All 20 private/sandbox files,
CRCs, descriptor and pin match. All 378 client classes equal accepted 207; the
three off-platform analyzers remain unchanged and do not include these patches.
LSP4IJ remains **0.21.1-SNAPSHOT-16**, source `044671ff`, ZIP `9bb3199a`.

The exact 208/LSP16 pair passed **48 native tests**, zero failures, errors or skips,
on current FDE 0.9.5: 20 analyzer/API/cache checks and 28 debugger/profile cases.
The full unit suite passed **87 tests**, with the existing opt-in real-game DAP
test skipped (88 discovered). Exact prior case sets and assertions are retained.
No FDE runtime or test source changed for this analyzer dependency update.

The first exact-artifact client run passed 34 of 35 tests and failed a strict
thread-leak assertion during code-style teardown. The listener name belongs to
the earlier runtime-configuration fixture. One bounded comparison then passed
all 35 tests on accepted 207 and all 35 on 208, with identical test names and
assertions. FDE independently verified the XML/logs and the exact 208 JAR first
on the classpath, with main compilation outputs excluded and the sandbox JAR
byte-identical to the archive. The only 208 launch-init change was its evidence
output filename. The initial failure and every assertion are preserved. Both 208
runs used the same six-class order; 207 ran code-style first, so that baseline
does not establish
identical ordering or an inherited failure.

Fixes classified the failure as an unresolved listener lifetime across fixtures,
consistent with asynchronous startup/shutdown timing. It was not reproduced on 207,
and indirect 208 timing effects remain possible: no inherited failure or repaired
root cause is claimed. Manager decision `6288c57c`, with order addendum
`5cb109ce`, accepts compatibility of this exact source/binary/ZIP with that known
validation limitation. It neither changes assertions nor claims the leak fixed;
any cleanup implementation remains a separate task.

Independent packaged protocol acceptance passed the original 203 diagnostic
cases, 255 type observations, five navigation checks, 38 complete comparisons
and all supplemental gates. Existing twelve GUI and two precision decisions
remain separate; required called-writer nil diagnostics are unchanged. Exactly
six existing Dollies `cursor_ghost` hover responses restore the paragraphs/link
already present in the frozen generated API. Their types, ranges, diagnostics
and every other 207 response remain exact. Manager's bounded decision `6df4118f`
and independent FDE/source reviews bind those complete responses and API hashes.
The initial strict failure is preserved alongside the passing reviewed validator.

The new 19-case UP-015 gate and complete paired comparison pass: directional
callback context, LF/CRLF and named/string/integer paragraph hovers, no-space
prose, boundaries, inline/range/navigation controls and completion. Five exact
synthetic callback assignment warnings are explicitly classified: contextual
inference uses the final repeated writer, while assignment checking still uses
the first writer, as already observed for ordinary duplicate fields in 207.
This update does not repair that existing inconsistency. No original diagnostic
was waived, and no broader prose normalization was introduced. All 16,336 previously
sealed paths and 4,349 accepted 207 evidence records remain unchanged. FDE
independently rehashed the final 5,283-record evidence seal and owner receipts.

All 218 original mod files remained unchanged throughout FDE validation, with
no drift from 207. The 1,171 immutable API files, Factorio 2.1.23 docs,
FMTK `1c1db13` / CLI `4197640e` and five runtime bundles retain their bytes.
FDE remains **0.9.5-dev**. The complete sandbox JAR equals the published release
JAR `5ef861d99db732b88ea4d0a9cbd75a46f270c0df1c71de5dff662d6c22886e83`.
All three retained 0.9.5 ZIP copies remain
`a6208f00b5b2ea418ab8129b78639f1b9978c8150e7c469c3d0e69475a22b929`;
ten retained archive copies, including older FDE/Emmy/LSP releases, are unchanged.
No FDE version bump, ZIP rebuild or regular IDE installation was needed.

Evidence: `build/reports/up015-review-analyzer208-20261026/` contains native/unit
XML/HTML, logs, exact input manifests and independent client/protocol intakes.
Protocol receipt SHA-256:
`f1b081fcc33318c0680679067ffa98f462a748496d77def0d5a22c01cd318d27`;
evidence seal: `9c0c37282f91c7102417f7a8eae49cc5948fa4ae97efaeafe463629876b39796`.
See the [source, review, client and publication receipts](../../memory/findings/F-20261026-211533-up015-analyzer208/finding.md)
for Integration's 3,399 Rust tests/static checks and the complete handoff.

# EmmyLua2 build207 with FDE 0.9.5-dev — consumer acceptance (2026-10-26)

The development analyzer pin is `ce1164dde2450d2d6ab778da086244e6e859a8d3`.
Verified EmmyLua2 **0.30.0-207** ZIP SHA-256:
`00762d43aac16b34d69fc7e84479716e31f5a405b1b5cb6d7b60cafe08e6fda2`.
Its macOS arm64 executable is
`22e2795fd8f96b2ba55f9340e72823ab43d15e9547231d64db86ee63960efddf`, mode0755.
The final source differs from tested `93ec820b` only in documentation/manifests;
crates and Cargo inputs are identical. All 20 private/sandbox files, nested CRCs,
descriptor and pin match. The 378 client classes equal accepted build204; the
three off-platform analyzers remain unchanged and do not include these patches.
LSP4IJ remains **0.21.1-SNAPSHOT-16**, source `044671ff`, ZIP `9bb3199a`.

The exact packaged207/LSP16 pair passed **48 native tests**, zero failures,
errors or skips, on current FDE0.9.5: 20 analyzer/API/cache checks and 28
DAP/profiler/executor checks. The full unit suite passed **87 tests**, with one
existing opt-in real-game DAP test skipped (88 discovered). No FDE source or test
assertions changed for this dependency update.
Integration also passed 35 client tests with the immutable207 JAR first on the
test classpath, main compilation outputs excluded, and the test sandbox JAR
byte-identical to the archive. FDE independently rehashed its six XML suites,
log and both JARs; earlier source-only client runs remain separate evidence.

Independent packaged protocol acceptance passed with no unapproved differences:
203 selected diagnostic cases,255 type assertions,5 navigation assertions,
38 complete comparisons,59 length cases and3 closure cases, frozen LTN and all
supplemental GUI/global-member/UP-064/UP-133 controls. Only the separately approved
12 GUI and2 supplemental hover responses differ from their frozen comparisons;
required nil diagnostics remain exact. This preserves guards across unknown or
harmless calls while invalidating narrowing for visible conflicting writes.
All16,336 frozen protocol evidence/input records stayed unchanged. Private builds205 and206
remain rejected history; their failing cases and prior FDE results are retained.

All218 current original mod files stayed unchanged during the FDE run. Six LTN
edits earlier on October26 remain separately sealed; there was no additional drift
since the build206 intake. All1,171 immutable API files, Factorio2.1.23 docs,
FMTK `1c1db13`/CLI4197640e and five runtime bundles retain their accepted bytes.

FDE remains **0.9.5-dev**. The entire sandbox JAR equals the published release JAR
`5ef861d99db732b88ea4d0a9cbd75a46f270c0df1c71de5dff662d6c22886e83`.
All three retained0.9.5 ZIP copies remain
`a6208f00b5b2ea418ab8129b78639f1b9978c8150e7c469c3d0e69475a22b929`;
older0.9.4/Emmy203/204/LSP15/16 archives are also preserved. This analyzer update
requires no FDE version bump or ZIP rebuild. No regular IDE installation occurred.

Evidence: `build/reports/analyzer-lsp-refresh-20261026/emmy207-lsp16-full48/`
and `emmy207-lsp16-unit/` preserve fresh XML/HTML, exact cases and input manifests.
Native log: `build/logs/analyzer-lsp-refresh-emmy207-lsp16-full48-20261026-182533.log`.
The independent protocol receipt is preserved as `emmy207-protocol-acceptance.json`
(SHA256 `b619bb7684f57856fed8dab6ba0e739cbace4be5deb5ba5475a4dbefc14ec7fb`).
See the [cross-role source, protocol and publication receipts](../../memory/findings/F-20261026-120748-analyzer-lsp-upstream-refresh/finding.md)
for source/client validation, approved precision changes and Integration's publication.

# FDE 0.9.5-dev — portal operation confirmations (2026-10-26)

**Synchronize Mod Portal Details** now identifies the metadata inputs and image
effects, with its own dialog title and synchronization button. It keeps the
existing `details` CLI route. **Upload Mod ZIP** identifies the selected archive;
**Publish** retains the full release warning. Details and upload previews no
longer inspect Git or publish configuration.

The full unit suite passed **87 tests**, with one existing opt-in real-game DAP
test skipped (88 discovered). Four new cases cover action routing, details with
`sync_portal_details: false`, configured/default Markdown sources, gallery
pruning/retention, the selected upload ZIP and the full publish warning.

The pinned CLI's details command also passed a disposable loopback-portal test
with fake credentials. It submitted exactly one metadata edit with the expected
title, homepage, summary, README and FAQ. All local file bytes and version 3.4.3
were unchanged; a Git-call trap recorded no invocations, hooks did not execute,
and no release upload occurred. The first test expectation used LF for Markdown
form fields; the recorded multipart body used CRLF, and that transport-level
expectation was corrected before the passing rerun. No production behavior or
semantic assertion was relaxed.

Dependencies remain accepted EmmyLua2 **0.30.0-204**, LSP4IJ
**0.21.1-SNAPSHOT-16**, and FMTK `1c1db13` / CLI `4197640e`.
This UI correction is separate from the analyzer refresh: private builds 205 and
206 remain unaccepted pending their independent protocol gates. Their native
results against the retained FDE 0.9.4 archive remain preserved separately.

The distribution passed `buildPlugin` and `verifyPluginStructure`; ZIP SHA-256
`a6208f00b5b2ea418ab8129b78639f1b9978c8150e7c469c3d0e69475a22b929`. Its bundled CLI is byte-identical
to the accepted FMTK build and passed the same loopback check from the extracted ZIP.
Only the two intended production classes change behavior; seven action constructors
have identical disassembly with shifted source line metadata, and one preview
record is added. The existing 0.9.4 archive remains unchanged.

Evidence in the isolated FDE checkout: `build/reports/portal-details-20261026/`
and `build/test-work/portal-details/run-kn7c6f0_/`. The durable handoff is
[the portal confirmation finding](../../memory/findings/F-20261026-164141-details-publish-confirmation/finding.md).
No real portal synchronization, release upload or IDE installation was performed.

# LSP4IJ build16 with EmmyLua2 build204 — consumer acceptance (2026-10-26)

Validated **LSP4IJ 0.21.1-SNAPSHOT-16** from
`044671ffa1ef6b0d95f02fd98035fdf9878ad7fa`, based on upstream `42f1f16e`.
ZIP SHA-256: `9bb3199a478ef3f8f1fe62f6f102e0c92989a14ee4fd40cfd248635bc2a70d4f`.
Main plugin JAR SHA-256: `7961fdd02ecd82e85943b8bf5245906ed360e1018a1fe0689c8918c9b6282e0a`.
The development pin and private artifact.lock agree; all 24 private and sandbox
archive files, plugin ID/version, since-build262 and nested CRCs were verified.
The analyzer remains accepted Emmy204, pin `1429a6fd5ba9024e50bb57f3d19277ad9f80d3b3`.

All **48 native tests passed**, zero failures/errors/skips: 20 analyzer/API/cache
checks and 28 DAP/profiler/executor checks covering breakpoint removal, restart,
REPL/completion/tracing, shutdown/profile lifecycles and Factorio-only executor
routing. The full unit suite passed **83 tests**, with one existing opt-in
real-game DAP test skipped (84 discovered). An earlier focused 28-test native
run also passed. No FDE runtime compatibility change was required.

The initial old204/LSP15 baseline exposed a fixture teardown race: profile CLOSED
and session removal precede completion of asynchronous client/log cleanup.
Signed fixture commit `62922bd3e8530212ea839c763a9750b167dbe09d` waits for actual
log completion before disposing the test project, preserving strict thread-leak
checks and all protocol assertions. Its targeted 20 shutdown cases and corrected
full 48-test old-dependency baseline passed. The observed production notification
exception-safety risk remains a [separate follow-up](../../memory/findings/F-20261026-121806-dap-cleanup-notification-race/finding.md).

All 218 original mod files stayed unchanged during final validation. Six LTN files
changed before that run relative to the earlier baseline; their exact manifests
are retained separately. All 1,171 immutable API files, installed Factorio2.1.23
docs, FMTK `1c1db13`/CLI `4197640e` and old release archives retain their hashes.

FDE remains **0.9.4-dev**. Its sandbox JAR exactly equals the retained release JAR
(SHA-256 `0e2be233cf3474054d02ec6b562f754d57744fad12b7e8f977a2b785fe33c490`,
all 182 classes), validating the existing ZIP against the new dependency.
Both FDE ZIP copies retain `c4db2b9e86c7b13a44b7b7fd67c100b2c790b4207a607750af5bcbaa4ace539a`;
no FDE rebuild, version bump or regular IDE installation was performed.

Evidence: `build/reports/analyzer-lsp-refresh-20261026/emmy204-lsp16-full48/`
and `emmy204-lsp16-unit/` preserve XML/HTML, exact cases and integrity summaries;
native log: `build/logs/analyzer-lsp-refresh-emmy204-lsp16-full48-20261026-130625.log`.
The parent directory retains artifact/sandbox verification and initial/corrected
baseline evidence. LSP's owning source-suite result retains 41 matched old15
assertion failures and three existing skips; it is not a green source-suite claim.
See the [owner receipts and bounded validation limits](../../memory/findings/F-20261026-120748-analyzer-lsp-upstream-refresh/finding.md)
for source validation, Emmy client checks and Integration's publication.

# EmmyLua2 build204 — analyzer branch refresh (2026-10-25)

FDE's development analyzer pin is `1429a6fd5ba9024e50bb57f3d19277ad9f80d3b3`.
The exact EmmyLua2 **0.30.0-204** archive has SHA-256
`2a4243d33c0ad32fc6e30ac1dbf66d30d1456fd9bdc04091efcf30acb8ec1605`;
its macOS arm64 executable is
`faffe93db5db4b26b09ef204fdb27d492d1657b42496b1d326b091b839d4c28b`, mode0755.
The IDE test sandbox's embedded pin and executable match these inputs exactly.
Only the macOS arm64 analyzer includes the local patches.

All **20 native tests passed**, zero failures/errors/skips: 18 PerModServersTest
cases, FactorioLuaLanguageLevelTest and DefinitionsUpgradeTest. The forced run
used private EmmyLua2/LSP4IJ dependencies and the independent FMTK checkout at
`1c1db13d8543714bbf4471ff9db7c63bea2238fc`; its CLI retains SHA-256
`4197640edba13b9b4d7e521a9e0d716b7e2cbf6c5f95779174a1204c58754b3a`.
The same 20 tests also passed with accepted build203 on today's mod copies before
the pin update. No FDE runtime or test changes were required; the unit suite was
not rerun for this dependency-only refresh.

All 218 original mod inputs, 20 private EmmyLua2 files and 1,171 immutable generated
API files retained their hashes during testing. The installed API docs remain
Factorio 2.1.23 with the accepted bytes. Eleven original mod files had changed
before this task relative to the October 23 snapshot; that existing drift is
recorded separately from frozen semantic comparisons. No additional input drift
occurred between today's baseline and build204 validation.

FDE remains **0.9.4-dev**. Both existing FDE ZIP copies retain SHA-256
`c4db2b9e86c7b13a44b7b7fd67c100b2c790b4207a607750af5bcbaa4ace539a`.
Accepted Emmy203 and LSP4IJ SNAPSHOT-15 archives remain unchanged.
No FDE ZIP rebuild, push or regular IDE installation was performed.

Evidence: `build/logs/analyzer-refresh-20261025-013857.log` and
`build/reports/analyzer-upstream-refresh-20261025/build204-native/` contain the
XML, HTML, IDE log, exact case names and integrity summary. The parent directory
records artifact verification, input manifests, sandbox identity and the runner.
See the [shared assignment and owner receipts](../../memory/findings/F-20261025-003435-analyzer-upstream-refresh/finding.md)
for source provenance, independent packaged semantic acceptance and publication.

# FDE 0.9.4-dev and EmmyLua2 build203 — numeric enums and receiver flow (2026-10-23)

Validated FDE **0.9.4-dev** with FMTK `1c1db13d8543714bbf4471ff9db7c63bea2238fc`
and corrected analyzer `633268c36d7a429a2ac097f5ffacb4ec22fa747b`.
All **20 native tests passed**, zero failures/errors/skips: the 18 existing checks
plus generated numeric-enum and cache-upgrade regressions. The new enum test was
meaningfully red with the old FMTK/build202 and passes unchanged with this pair.
The unit suite has 83 passed and one existing opt-in real-game DAP test skipped.

The exact bundled generator produces a new managed API cache automatically;
no manual cache edit or FDE cache implementation change is needed. All 218 original
mod inputs, 20 private EmmyLua2 files and 1,171 generated API files retain their
hashes. Only defines.lua changes from the old generator for the same 2.1.23 docs.
The initial 203 LTN generic-assignment regression was corrected and revalidated;
its original artifact/results remain preserved separately.

FDE ZIP SHA-256: `c4db2b9e86c7b13a44b7b7fd67c100b2c790b4207a607750af5bcbaa4ace539a`.
Corrected EmmyLua2 ZIP SHA-256: `ad5978b48ea0c47f2f921e9be45b78950f9eb3df677127b7e18af6793786559c`.
LSP4IJ SNAPSHOT-15 and prior archives remain unchanged; custom analyzer patches
apply to macOS arm64 only. No push or regular IDE installation.
See [release inputs, validation and inherited FMTK limits](DOLLIES_FLOW_ENUMS_2026-10-23.md)
and `build/reports/dollies-flow-enum-20261023/corrected203-native/`.

# EmmyLua2 build202 — callable compatibility and copied signatures (2026-10-23)

FDE's development analyzer pin is `3219ece399ba8256868457213fe34355be0d652d`.
The EmmyLua2 **0.30.0-202** archive has SHA-256
`e2c9fe2663fe7c946a7e2a3b5ded6150cf64e298ed00b743b753d814fc805a1c`;
its macOS arm64 executable is
`d033dc4a7b2b0dfd6354bb1d42bb2c60eced6f4e7ade3ce509cac36b89ae7902`, mode0755.
The IDE test sandbox loaded the matching executable and embedded analyzer pin.
Only the macOS arm64 analyzer contains these local patches.

All **18 native integration tests passed**, with zero failures/errors/skips:
17 PerModServersTest cases plus FactorioLuaLanguageLevelTest. The forced run used
private EmmyLua2/LSP4IJ copies, the independent FMTK checkout at
`dce9f47a3f37a6e0df8029c77a0721180a7fcbb9`, copied real-mod fixtures and the
existing service-startup fixture correction `f80b24fb400bd5ac4045486153530fb1b723a06d`.
This batch required no FDE runtime or test changes.

All 199 original mod inputs and 20 private EmmyLua2 files retained their hashes.
The 29,705-entry upstream FMTK tree, including ignored outputs and Git metadata,
was unchanged. FDE remains **0.9.3-dev**; both existing ZIP copies retain SHA-256
`82eeb3355df04075667c42fcf4ebaebe1728d06f19bba55c0f8183b40393488d`.
LSP4IJ SNAPSHOT-15 is unchanged. No push or regular IDE installation was performed.

Native evidence: `build/logs/callable-alias-20261023-121606.log` and
`build/reports/callable-alias-fixes-20261023/build202-native/` contain the XML,
HTML, IDE log, summary and integrity comparison. The parent directory records
artifact verification, input manifests and the exact runner.
Investigations separately accepted all 33 new cases/42 type observations and
the unchanged prior 126 cases/100 types using the same packaged executable.
See the [shared assignment and owner receipts](../../memory/findings/F-20261023-114101-callable-alias-fixes-build/finding.md)
for reported-case acceptance and Integration's publication gate.
API-model and pure-self-alias findings remain outside this batch.

# EmmyLua2 build201 — five analyzer fixes (2026-10-23)

FDE's development analyzer pin is `98696a91ac84e52e63c238f929d76a423a18a276`.
The corrected EmmyLua2 **0.30.0-201** archive has SHA-256
`459bd870ba1c89371acc6b952a6f805577a4ccc1b4b0d1a7091fa1f9166edaa1`;
its macOS arm64 executable is
`f131ad14742aeb8c5ece0dc1424fe58e53809b65b7c5bd4c707b88a7a7aa0386`, mode0755.
The IDE test sandbox's binary and pin matched this exact candidate.

All **18 native integration tests passed**, with zero failures/errors/skips:
all 17 PerModServersTest cases plus FactorioLuaLanguageLevelTest. The forced run
used private EmmyLua2/LSP4IJ copies and the independent FMTK checkout at
`dce9f47a3f37a6e0df8029c77a0721180a7fcbb9`, with copied real-mod fixtures.
Coverage includes unsaved dependencies, diagnostics and lifecycle, module/VFS
reload, semantic tokens, formatting, generated APIs, asymmetric attributes,
typed remote calls, LocalisedString, real-mod navigation and Lua language level.

The first candidate exposed a fixture startup race: startServices schedules four
services, but the unsaved-dependency test had awaited only the two analyzers.
Signed fixture commit `f80b24fb400bd5ac4045486153530fb1b723a06d` waits for all four
services before edits, preserving strict thread-leak teardown. Failed/full and
isolated runs, the build200 comparison and the passing corrected suite are retained.
Private FMTK setup is in signed commit `1b9552334184ec66b9b0824cfcd4ebb7af1551cf`.

All 199 original mod inputs and all 20 private EmmyLua2 files retained their
hashes. The 29,705-entry upstream FMTK tree, including ignored outputs and Git
metadata, was unchanged. FDE remains **0.9.3-dev**; both existing ZIP copies retain
SHA-256 `82eeb3355df04075667c42fcf4ebaebe1728d06f19bba55c0f8183b40393488d`.
No FDE runtime implementation, release archive, push or IDE installation changed.
Only the macOS arm64 analyzer includes the local patches.

Known API-model observations remain separate: two frozen LTN MapPosition warnings
and a LuaGuiElement.style warning use over-broad generated read types. Private
annotation controls identify their cause; no model fix or analyzer suppression
is included here. See the [model finding](../../memory/findings/F-20261023-010622-map-position-read-contract/finding.md)
and [style assessment](../../memory/findings/F-20261023-010622-map-position-read-contract/fde-gui-style-directionality.md).

Native evidence: `build/logs/five-fixes-20261023-030853.log` and
`build/reports/five-analyzer-fixes/corrected201-native/` (XML, HTML, IDE log,
summary and input-integrity results). Exact invocation and dependency verification
are recorded in the same evidence directory's parent. Packaged reported-case
acceptance and publication are tracked in the [shared assignment receipts](../../memory/findings/F-20261023-000345-five-analyzer-fixes/finding.md).

# LSP4IJ build10 — scoped diagnostic invalidation (2026-10-19)

Validated `lsp4ij-0.21.1-SNAPSHOT-10.zip` from signed work `7628736a`, integrating
UP-044 / PR #1703 through `d7a0b53b` while retaining local IDEA 262 build support.
Unrelated workspace requests continue across cache changes, stale reports are
filtered, and active document-provider diagnostics survive workspace-provider
removal. Empty reports do not allocate caches for uncached, unopened files.

**97 LSP4IJ tests and three native FDE compatibility tests passed**, with no
failures/errors/skips. Archive validation and the prepared dependency pin passed.
FDE remains **0.8.6-dev**, retaining its existing ZIP. Install the new LSP4IJ ZIP
from the workspace `plugins/` folder.
[Build and validation receipt](LSP4IJ_BUILD10_2026-10-19.md).

# LSP4IJ build9 — diagnostic cache lifecycle fixes (2026-10-19)

Validated `lsp4ij-0.21.1-SNAPSHOT-9.zip` from signed work `a14983eb`, integrating
UP-044 / PR #1703 through `cbd1679a` while retaining local IDEA 262 build support.
Provider removal clears open/closed diagnostics; cache replacement invalidates
retained IDs and cancels active requests and pending matches before late reports
can populate the new cache. Production code matches the contribution exactly.

**92 LSP4IJ tests and three native FDE compatibility tests passed**, with no
failures/errors/skips. Archive validation and the prepared dependency pin passed.
FDE remains **0.8.6-dev**, retaining its existing ZIP. The installable LSP4IJ ZIP
is in the workspace `plugins/` folder. Internal builds use local validation;
CodeRabbit is reserved for upstream contribution branches.
[Build and validation receipt](LSP4IJ_BUILD9_2026-10-19.md).

# LSP4IJ build8 — upstream and cancellable workspace checks (2026-10-19)

Validated `lsp4ij-0.21.1-SNAPSHOT-8.zip` from signed work `0520d240`, rebuilt on
upstream/main `88b9ece3` and UP-044 `e534e0f0`. UP-055 is now supplied upstream.
All 70 selected LSP4IJ tests and three native FDE Problems/service-startup tests
pass. ZIP integrity/descriptor and prepared dependency pin are verified.
FDE remains 0.8.6-dev; its existing ZIPs and analyzer pin are unchanged.
[Build and validation receipt](LSP4IJ_BUILD8_2026-10-19.md).

# EmmyLua2 build181 — refresh stale standard-library resources (2026-10-18)

Analyzer pin 6a6d08d5 integrates independent UP-093 (ef3674de, work 80eedd82).
Resource caches now refresh when bundled declarations change within the same
analyzer version. Explicit paths and translated resources use matching cache
identities. This delivers UP-092's corrected pairs signatures to existing caches.

Standalone: 3 resource tests and 228 server tests pass; integrated: 3 resource
tests and all 306 server tests pass. Clippy/rustfmt and both forced native
IntelliJ tests pass. Packaged replay using a copy of the live LTN cache reproduces
the old unknown key on build180 and returns integer/ltn.FreeTrain on build181.
A second launch preserves correct hover and unchanged cache-file mtimes.
The full fixed-source diagnostic set remains six, zero in request_processor.lua.

Install EmmyLua2 0.30.0-181 from workspace plugins/. Cache refresh is automatic
on the next server start; no manual cache deletion is needed. Keep FDE 0.8.6-dev
and LSP4IJ 0.21.1-SNAPSHOT-7. Only macOS arm64 has the patched server. Archive
version/pin, binary identity and Unix0755 modes are verified. No push or PR.
[Full receipt](LTN_RESOURCE_CACHE_UPGRADE_2026-10-18.md).

# EmmyLua2 build180 — concrete iterator types (2026-10-18)

Analyzer pin 278036c3 integrates independent UP-091/092 on upstream/main
dd80bd92. Standard ipairs infers integer keys and concrete array/dictionary
values. Call-site hover retains collection generics and displays the selected
signature; iterator annotations retain all three factory returns.

All 2,908 combined tests pass across completed suites, Clippy/rustfmt pass,
and both forced native IntelliJ tests pass (2 tests, zero failures/errors/skips).
A formatter timing test missed 10 ms under parallel execution; the full server
suite passed serially without any source change or test being disabled.
Packaged replay of actual request_processor.lua583 shows integer/ltn.FreeTrain
for both pairs/ipairs hovers and loop variables. The same fixed current-mod
snapshot retains exactly six diagnostics, zero in request_processor.lua.

Install EmmyLua2 **0.30.0-180** from workspace plugins/. Keep FDE 0.8.6-dev and
LSP4IJ 0.21.1-SNAPSHOT-7; only FDE's development pin/documentation changes.
Archive version/pin, binary identity and Unix0755 modes are verified. Only
macOS arm64 contains the custom analyzer. All changes are signed/local; no
push, PR or IDE installation was requested.
[Full receipt](LTN_ITERATOR_HOVER_INVESTIGATION_2026-10-18.md).

# EmmyLua2 build179 — negative numeric literals (2026-10-17)

Analyzer pin 72e36621 integrates independent UP-090. Numeric unary minus now
negates constant values, and hover includes the sign of a direct negative numeral.
All 2,902 workspace tests, Clippy/rustfmt and two forced native IntelliJ API
integration tests pass. Packaged replay of actual LTN init.lua143 shows `-1`
from either sign or digit, with a range covering both. Frozen LTN diagnostics
remain identical (104; request_processor.lua zero).

Install EmmyLua2 0.30.0-179 from workspace plugins/. Keep FDE 0.8.6-dev and
LSP4IJ 0.21.1-SNAPSHOT-7. Only FDE's development pin/documentation changes.
[Full receipt](LTN_NEGATIVE_LITERAL_HOVER_2026-10-17.md).

# EmmyLua2 build178 — contextual callback inference (2026-10-17)

Analyzer pin d69ba527 integrates independent UP-088/089. Dictionary callbacks
inherit declared parameter types; field annotations and table-constructor hover
context no longer leak into callback bodies. All 2,897 workspace tests,
Clippy/rustfmt and two forced native IntelliJ API integration tests pass.
Packaged-server replay verifies all 29 actual settings callbacks and corrected
member hovers, including individually annotated entries.

The frozen full LTN scan changes 79→104: restored callback typing exposes settings
assignment-contract warnings plus a valid always-truthy numeric guard. See the
receipt for their interpretation; original mods are unchanged.
Install EmmyLua2 0.30.0-178 from workspace plugins/. Keep FDE 0.8.6-dev and
LSP4IJ 0.21.1-SNAPSHOT-7. Only FDE's development pin/documentation changes.
[Full receipt](LTN_CONTEXTUAL_CALLBACKS_2026-10-17.md).

# EmmyLua2 build177 — optional hover presentation (2026-10-17)

Analyzer pin c31e503d integrates the UP-080 amendment and independent UP-087.
All 2,885 Rust workspace tests, Clippy/rustfmt and two forced native IntelliJ
checks pass. Packaged-server replay confirms cast-narrowed member hovers and
optional expanded fields; frozen LTN diagnostics remain identical (79 items).
The archive/version/pin, binary identity and Unix0755 modes are verified.
Install EmmyLua2 0.30.0-177 from workspace plugins/; retain FDE 0.8.6-dev and
LSP4IJ 0.21.1-SNAPSHOT-7. FDE's development pin only is updated.
[Full receipt](LTN_OPTIONAL_HOVER_2026-10-17.md).

# LSP4IJ build 7 — 2026-10-16

The development pin and prepared dependency now select
`lsp4ij-0.21.1-SNAPSHOT-7.zip`, built from signed work commit `7d11cfe1`.
This implements HANDOFF's complete-upstream-version naming convention, with
`pluginVersion=0.21.1-SNAPSHOT` and separate `pluginBuild=7`.
It includes UP-044 `08475429` and UP-055 `bc613d84` on upstream/main `cbe50d3d`:
all four completed workspace-diagnostic review fixes and both Javadoc updates.

All **57 LSP4IJ tests** pass with no skips, followed by successful `buildPlugin`.
ZIP/nested-JAR integrity, plugin ID/version/minimum IDE build and copied archive
hashes are verified. SHA-256:
`5eb99e8be54b82d3418577f477ffb9c2f6f0cf8624e0812d99bad25310e0c469`.

All **three FDE native smoke tests** pass against the new prepared package:
Problems counts/filtering/navigation and service startup/closed-file diagnostic
retention without editors. Evidence:
`build/investigations/lsp4ij-build7-20261016/platform/` and
`../upstream/lsp4ij/build/checkouts/patched/build/investigations/build7-20261016/`.
Prior build 6's broader compatibility results remain recorded separately; those
suites were not rerun for this packaging-only change. FDE remains 0.8.6-dev, all
existing FDE ZIP hashes are unchanged, and the analyzer/EmmyLua pin is untouched.
No interactive IDE installation. Install the LSP4IJ ZIP from workspace `plugins/`.

# LSP4IJ upstream and review refresh — patched5 (2026-10-16)

The development dependency is now
`0.21.1-SNAPSHOT-workspace-diagnostics-patched5`, built from signed LSP4IJ work
commit `fa76ff79`. It integrates freshly fetched upstream/main `cbe50d3d`,
UP-044 workspace diagnostics at `f18c78d0` and UP-055 diagnostic notifications
at `132d557b`. Both independent PR branches remain unchanged.

All 54 selected LSP4IJ tests pass, including provider-cleanup notifications and
the reviewed asynchronous matching/failure/cancellation paths. The ZIP's plugin
ID/version/minimum IDE build, nested JAR integrity and copied checksums pass.
`lsp4ij.lock` and the prepared dependency now select this archive.

FDE validation against patched5: 64 unit tests pass with one existing opt-in
test skipped; all eight selected native tests pass with no skips. Native checks
cover Problems counts/filters/navigation, file ownership, per-mod formatting,
unsaved cross-file workspace updates, combined Lua/FMTK diagnostics, wrapper
attachment during startup and services/closed-file diagnostics without editors.

Logs and XML: `build/investigations/lsp4ij-patched5-20261016/` (`unit`, `platform`).
Build provenance and archive hash:
`../upstream/memory/LSP4IJ_PATCHED5_2026-10-16.md` in the workspace.

Install only the new LSP4IJ ZIP from the workspace `plugins/` folder. FDE remains
0.8.6-dev; its existing distribution and all prior FDE ZIPs are byte-identical.
The analyzer/EmmyLua dependency is unchanged. No interactive IDE installation
or live-project validation was performed.

# Factorio Problems — 0.8.0-dev (2026-10-14)

Adds a native **Problems → Factorio** tab combining FDE-owned EmmyLua and FMTK
locale/changelog diagnostics. Select all modules or one, filter by severity/text,
and navigate to the reported location. The tab consumes cached notifications;
it does not start an analysis or another workspace diagnostic loop. The explicit
Start services button starts configured services, reusing running servers.

Install FDE 0.8.0-dev and LSP4IJ
`0.21.1-SNAPSHOT-workspace-diagnostics-patched4`. Both existing EmmyLua2 build158
variants work; the normal development analyzer pin remains `3c9cdfb4` and no
analyzer/EmmyLua archive was rebuilt. See [usage and coverage](PROBLEMS.md).

Validation:

- FDE unit suite: 65 tests, zero failures/errors, one existing opt-in game/DAP
  test skipped. Five new model tests cover independent providers, replacement,
  session retirement, module ownership (including newly nested roots), file
  deletion and duplicate/unchanged reports.
- Three native IntelliJ platform tests pass, none skipped. They cover tab
  registration, combined module/service results, filters, exact navigation,
  Lua workspace diagnostics for closed files, FMTK push diagnostics and edit
  clearing, removed-module cleanup and unsaved cross-file workspace updates.
- The real-server aggregation test also passes with the UP-008 build158
  comparison. Its prepared analyzer pin `9eac5d7d` was checked explicitly;
  the normal dependency-pin check was bypassed for that one comparison run.
- LSP4IJ's integrated work build passes all 27 selected diagnostic/wrapper/routing
  tests, including the new generic hook tests. No independent build of the
  standalone contribution branch is claimed.
- A native panel preview was rendered and inspected. No regular-IDE installation
  or interactive validation in the user's project was performed.

Logs: `build/logs/problems-final-package.log`, `problems-final-platform.log`,
`problems-up008-platform.log`. Preserved XML is under
`build/test-results/problems-final-unit`, `problems-final-platform` and
`problems-up008-platform`. LSP4IJ log:
`../upstream/lsp4ij/build/checkouts/patched/build/logs/diagnostic-hook-package.log`.

Coverage limit: FMTK publishes locale/changelog diagnostics for opened/edited
files and clears them on close. The tab does not claim to validate all closed
locale/changelog files. Lua closed-file coverage uses existing workspace reports;
service startup and diagnostic scheduling behavior are unchanged. Empty means
no received problems, not proof that every file has been checked.

The independent LSP4IJ contribution is UP-055, `feat/diagnostic-update-hook`
(`5e3848b9`, `6dc69807`), based on upstream/main `12703a33`. Work integration
`9e48c797`/`c9a0a23b` and packaging `3d389532` are signed. No push or PR.
Complete artifact hashes and handoff: workspace
`upstream/memory/FACTORIO_PROBLEMS_2026-10-14.md`.

## Request/update ordering — EmmyLua2 build158 (2026-10-14)

Development analyzer pin: `3c9cdfb4ce4cd42f710f49f41115c8f3053e06e2`.
UP-054 makes request handlers wait for preceding queued updates, preventing stale
semantic highlighting and completions immediately after editing. UP-045 remains
the normal scheduler, as selected by the user. UP-008 stays a build157 comparison.
FDE remains 0.7.9-dev, its existing archive unchanged. LSP4IJ remains
workspace-diagnostics-patched3; install only the new EmmyLua2 package.

Six forced platform tests pass with no skips. The new test sends twenty changes
through the real LSP4IJ connection, immediately requests semantic tokens without
retry/sleep/diagnostic synchronization, and checks the current annotation's
keyword, variable and operator ranges. Existing generated API completion,
asymmetric attributes, ownership, cross-file workspace diagnostics and Lua version
checks also pass. This verifies protocol behavior, not a visual popup/color check.
Log: `build/logs/ordering158-platform.log`; archived XML:
`build/test-results/ordering158-platform/`.

Five deterministic Rust request-ordering regressions cover preceding edits,
cancellation, later edits, concurrent requests and close; three fail before the
standalone fix. All 229 standalone and 260 integrated server tests, Clippy/fmt,
and seven UP-045 workspace protocol scenarios pass. The packaged server returns
current semantic tokens at all seven edit stages and correct API completions on
30 immediate requests with a pending workspace pull. Frozen LTN request_processor
and interface files retain zero diagnostics. The fix preserves freshness; full
workspace contention may still delay responses. See workspace
`upstream/memory/REQUEST_ORDERING_2026-10-14.md` for branch and artifact provenance.

## Annotation type completion — EmmyLua2 build157 (2026-10-14)

Development analyzer pin: `f44bc15020e7c9bfc0c0b73dfadc49550146fc1e`.
UP-053 restores visible library/metadata types and qualified annotation completion.
The normal build157 retains UP-045; the matching one-off `-up008` build contains
the same completion fix and existing analyzer patches with UP-008 instead.
FDE remains **0.7.9-dev** with its existing archive unchanged; LSP4IJ remains
workspace-diagnostics-patched3. Only EmmyLua2 needs replacing for this fix.

Five forced platform tests passed, none skipped: generated API workspaces,
asymmetric attributes, workspace ownership, cross-file workspace diagnostics and
Lua language levels. The generated-API test now requests `---@type data.La` in
both module servers, checks `LampPrototype`/its full filter text, and applies the
returned replacement edit to obtain exactly `---@type data.LampPrototype`.
This exercises real packaged servers through LSP4IJ; it is not a visual popup test.
Logs: `build/logs/doc-type157-platform.log`; archived XML results:
`build/test-results/doc-type157-platform/`.

Both packaged analyzers pass five minimal library/metadata/qualified completion
cases and twelve completion requests after changes to frozen entities.lua. All
returned edits insert the complete name without duplicating the namespace.
Frozen request_processor.lua and interface.lua retain zero diagnostics.
Completion requests wait 600ms after edits to isolate this provider fix from the
known update-queue race; no claim is made that diagnostic contention is repaired.
Package hashes and complete evidence: workspace
`upstream/memory/DOC_TYPE_COMPLETION_2026-10-14.md`.

## Analyzer build156 and UP-008 comparison (2026-10-14)

Development analyzer pin: `54b5a910887ae4f880d5c1e8b5b17df0e3e2d796`.
Normal EmmyLua2 build156 includes UP-051 callable-class diagnostics and UP-052
constructor call alignment/overload selection, retaining UP-045. An isolated
build156 `-up008` comparison package replaces UP-045 with UP-008 and otherwise
contains the same analyzer fixes. FDE stays **0.7.9-dev** and its existing ZIP
is unchanged; the pin is for development validation, not runtime server selection.

The normal prepared dependency remains `upstream/Intellij-EmmyLua2/build/prepared`.
The alternative has its own `build/prepared-up008` directory. Install one EmmyLua2
ZIP at a time, keep LSP4IJ workspace-diagnostics-patched3, and restart the IDE.
Five forced platform tests pass: generated APIs, asymmetric fields, workspace
ownership, automatic cross-file diagnostics and Lua language levels. Evidence is
under `build/logs/comparison156-platform.log` and
`build/test-results/comparison156-platform/`. Current completion-provider bugs are
deliberately unchanged in both packages.
See workspace `upstream/memory/COMPLETION_COMPARISON_2026-10-14.md` for exact package hashes,
protocol/real-client evidence and the remaining completion work.

# data-util analyzer fixes — EmmyLua2 build155 (2026-10-14)

Development analyzer pin is `fb7a3502ae2c69aba522e4caed5860a40a23603e`.
Install EmmyLua2 `IntelliJ-EmmyLua2-0.30.0-155-IDEA262-patched-modules.zip`.
FDE remains 0.7.9-dev with its existing archive; LSP4IJ remains
workspace-diagnostics-patched3. Only macOS arm64 contains the local analyzer fixes.

UP-049 restores bare-table reads and member guards, including the guarded generic
copy in LTN data-util.lua. UP-050 resolves constructor parents in their declaring
namespace. The final packaged-server probe removes the three false condition
warnings and inherited Sprite field errors. Four legitimate mod-annotation
warnings remain (Sprite versus SpritePrototype, and runtime versus pixel types).
Frozen request_processor.lua and interface.lua still have zero diagnostics.
Original mod files were not changed.

All four real-server platform checks executed and passed with the final binary:
generated API workspaces, asymmetric read/write attributes, default-server root
ownership/release, and Lua language-version selection. Log:
`build/logs/data-util-final-platform-forced.log`; preserved JUnit XML:
`build/test-results/data-util-final-platform`. Use `test --rerun` when changing
only the native analyzer: Gradle can otherwise consider tests up-to-date because
the dependency JARs have not changed. No interactive regular-IDE check was run.

All 2,645 combined Rust tests, standalone suites (1,474/1,475), Clippy and rustfmt
pass. Package provenance and branch details are recorded in workspace
`upstream/memory/DATA_UTIL_FIXES_2026-10-14.md` and `upstream/FIX_INVENTORY.md`.
FDE ZIP SHA-256 remains
`52ba714fb67065d488554a642dc1e754ed2fe921235fb424984c5c27c863f2c3`.

# Workspace ownership — 0.7.9-dev (2026-10-14)

Install FDE `intellij-factorio-0.7.9-dev.zip` and EmmyLua2
`IntelliJ-EmmyLua2-0.30.0-154-IDEA262-patched-modules.zip`; keep LSP4IJ
workspace-diagnostics-patched3. FDE advertises reserved module/library roots,
and EmmyLua2 excludes them from its default automatically discovered workspace.
Ordinary Lua files remain supported; module removal and disabling services
release ownership. Explicit workspace/library/package entries remain intentional
opt-ins. Native configuration files are unchanged.

Seven isolated IDE tests pass with real child servers: nested ownership and
release (including native dotted exclusions and explicit imports), module
removal with independent Lua/locale servers, registry EDT lifecycle, formatting,
unsaved cross-file diagnostic updates, generated API separation and Lua version
selection. Logs: `build/logs/ownership-platform.log`; preserved JUnit results:
`build/test-results/ownership-platform`. The native dotted-configuration case
failed before the independent analyzer fix UP-048 and passes afterward.
FDE unit suite: 59 passed, one opt-in DAP test skipped. Unit/build log:
`build/logs/ownership-unit-build.log`.

EmmyLua2 has 30 passing tests; UP-048 has 1,472 standalone analysis tests and
1,640 combined analysis tests. The packaged analyzer preserves zero diagnostics
for frozen LTN request_processor.lua and interface.lua. The full historical Rust
suite was not repeated for this bounded configuration change. No interactive
regular-IDE check or installation was performed. Original mods remain unchanged.

FDE archive SHA-256:
`52ba714fb67065d488554a642dc1e754ed2fe921235fb424984c5c27c863f2c3`.
Source branches, package provenance and dependency relationships are recorded in
workspace `upstream/memory/WORKSPACE_OWNERSHIP_2026-10-14.md` and FIX_INVENTORY.md.

# Multi-root duplicate class and diagnostic routing — 2026-10-14

Development dependencies are EmmyLua2 build153 (analyzer `0f4d0c10`) and LSP4IJ
workspace-diagnostics-patched3 (`e6f9f35e`). FDE remains 0.7.8-dev; its existing
ZIP is unchanged (SHA-256 `97f14b6051ebd3ef1565b6b085863a1579b7002abe932c0a054790978127f90b`).

The generic EmmyLua server can start for an external Lua file and scan all eight
project roots. An upstream analyzer bug aggregated MAIN repeatedly, falsely
reporting ltn.Metrics as duplicate. UP-046 fixes that aggregation and preserves
real same-name declarations when another file is edited. Separately, UP-044 now
checks synchronous/asynchronous DocumentMatchers for workspace diagnostics, so
the generic server's reports cannot leak into mod files owned by FDE servers.

Both new LSP4IJ regression tests failed before the matcher fix; all 26 selected
LSP4IJ tests pass afterward. Four FDE platform tests pass against the new packages:
separate generated API workspaces, asymmetric attributes, Lua language level,
and automatic open/closed dependent-file diagnostics after unsaved type edits.
Log: `build/logs/duplicate-metrics-platform.log`.

The packaged analyzer removes duplicate-type from metrics.lua in the real
multi-root setup. A separate assignment mismatch at metrics.lua:44 remains and
is not part of this fix. The frozen request_processor.lua/interface.lua baseline
still has zero diagnostics. Package identity, pins and executable modes are
verified. See workspace `upstream/memory/DUPLICATE_METRICS_2026-10-14.md` for analyzer
suite results and before/after protocol evidence.

Install the two new upstream plugin ZIPs; FDE does not need reinstalling. The
regular IDE profile and original mod files were not changed. No push or PR.

# Analyzer workspace diagnostic replacement — 2026-10-14

EmmyLua2 build152 packages analyzer `a8307e66`. UP-045, standalone
`fix/workspace-diagnostic-scheduling` (`7306538d`), replaces UP-008's per-edit
refresh workaround in the development branch. LSP4IJ remains workspace-diagnostics-patched2.
UP-008 and analyzer backup `backup/intellij-modules-before-workspace-diagnostics-20261014`
are retained; EmmyLua2 build151 remains available for installation rollback.

Four platform tests pass against the packaged analyzer and real LSP4IJ client:

- Unsaved type-file edits automatically add/clear missing-fields warnings in
  dependent files, both closed and open in the editor. The test observes the
  client's diagnostic cache and does not issue dependent-file diagnostic pulls.
- Generated API definitions remain isolated across module workspaces.
- Asymmetric API attribute types remain correct.
- Lua version selection remains correct.

All 2,627 combined Rust tests, Clippy and formatting pass. Seven packaged-server
protocol scenarios cover edits, file events, close, save, reload capability
gating and cancellation/shutdown. The frozen LTN request_processor.lua and
interface.lua still report zero diagnostics using the original configuration.
The standalone server's 226 tests pass; the unsaved-edit protocol case fails on
unpatched upstream, establishing the scheduler regression.

Evidence: `build/logs/workspace-diagnostic-platform.log` and analyzer
`build/investigations/workspace-diagnostic-scheduling/verification.json` (includes
preserved platform test XML). New integration coverage and the development pin
are the only FDE changes. FDE stays 0.7.8-dev; its existing ZIP remains byte-identical
(SHA-256 `97f14b6051ebd3ef1565b6b085863a1579b7002abe932c0a054790978127f90b`).
Install EmmyLua2 build152; retain/install LSP4IJ patched2. No regular-IDE
installation, interactive UI validation, new upstream PR or push was performed.

# LSP4IJ workspace diagnostics — 2026-10-14

Development now uses `lsp4ij-0.21.1-SNAPSHOT-workspace-diagnostics-patched2.zip`
from signed work revision `5e442af4`, replacing the official nightly. The feature
branch is `feat/workspace-diagnostics` at `5b430e28`, based on upstream/main
`f3825955`; local IDEA 262 build changes remain only on `work/factorio-build`.
The archive and prepared dependency match the SHA-256 in `lsp4ij.lock`.
The patched2 refinement publishes the closed-file diagnostic list and its error
status as one immutable snapshot; provider updates remain synchronized.

All 24 selected LSP4IJ tests pass again on patched2, including the extended
provider-cache test for error status and retained diagnostic lists. Build/test log:
`../upstream/lsp4ij/build/checkouts/patched/build/logs/workspace-snapshot-build.log`.
The sandboxed test JVM aborted during macOS AWT application registration; rerunning
with application-service access passed. FDE's unit suite was rerun with the new
prepared archive: 59 passed, one skipped; log: `build/logs/lsp4ij-snapshot-unit.log`.
Its process-cleanup tests require process-enumeration access outside the sandbox.

The initial patched1 validation established that all five new transport/IDE tests
fail on unpatched upstream because no workspace request is sent. Four FDE platform
tests also passed then: separate API workspaces, asymmetric API fields, Lua version
and formatting isolation (`build/logs/lsp4ij-workspace-platform.log`). Those four
FDE platform tests were not rerun for the snapshot-only refinement.

Install the LSP4IJ ZIP from `upstream/lsp4ij/build/distributions/`. FDE remains
0.7.8-dev; its existing archive is unchanged (SHA-256
`97f14b6051ebd3ef1565b6b085863a1579b7002abe932c0a054790978127f90b`).
EmmyLua2 build151 and analyzer UP-008 remain unchanged. This implements the
client half of workspace diagnostics; analyzer scheduling still needs separate
investigation. No regular-IDE installation or interactive validation was performed.
No contribution PR was created.

# Overnight analyzer refresh — 2026-10-14

EmmyLua2 build151 packages analyzer `df28f68a`, based on upstream/main 7096fef5.
Upstream supplies merged #1285/#1289/#1291; the remaining 27 contribution branches
and work-only compatibility changes are rebased. The production source and tests
are unchanged from build150. PR1290 was closed as superseded; PR1283 was closed
unmerged by upstream and its refresh implementation remains a local patch.

All 2,629 combined tests, Clippy and formatting pass. Packaged-server replay has
zero diagnostics for the frozen LTN request_processor.lua and interface.lua,
using the original module configuration and no additional suppressions.
Generated API, asymmetric attributes and Lua-version platform tests pass (three
tests). buildPlugin completed up to date; FDE stays 0.7.8-dev and its archive
hash/mtime are unchanged. Install only the new EmmyLua2 archive.

Full contribution validation/publication is recorded in workspace
upstream/memory/ANALYZER_REFRESH_2026-10-14.md. Package and integration evidence is in
analyzer build/investigations/analyzer-refresh-20261014/package-validation.json.
No interactive IDE test or regular-profile installation was performed. The older
file-event/RPC timeout cases remain outside this validation.

# Analyzer refresh and clean LTN baseline — 2026-10-13

EmmyLua2 build 150 packages analyzer `5ff43630`, reconstructed on upstream/main
`a0ce1512` with thirty retained contribution branches and internal integration
changes. The obsolete inline-assertion scope implementation is supplied by
upstream; its twelve regression cases remain in our work suite. All 2,629 combined
workspace/all-feature tests, Clippy and formatting checks pass. Each retained
contribution branch also passed its standalone suite and checks.

Packaged-server replay reports zero diagnostics for the frozen LTN
`script/request_processor.lua` and `script/interface.lua`, using the original
module configuration (only its existing unnecessary-assert suppression). No mod
source or suppression was changed. This frozen file is the new baseline.

Three platform tests pass with build 150: generated API in separate workspaces,
asymmetric API fields and Lua version selection. The requested buildPlugin task
completed up to date; FDE remains 0.7.8-dev and its ZIP checksum and modification
time are unchanged. This dependency update requires installing EmmyLua2 only.
The two older file-event/RPC timeout checks were not retested or fixed; no
interactive IDE validation or regular-profile installation was performed.

Full report: workspace `upstream/memory/ANALYZER_REFRESH_2026-10-13.md`.
Evidence: analyzer `build/investigations/analyzer-refresh-20261013/final-validation.json`.

# Analyzer baseline before full rebase — 2026-10-13

EmmyLua2 build 149 packages analyzer work `1bdab7f2`, integrating standalone
UP-042/UP-043. All 2,602 combined workspace tests pass. Packaged LTN replay
reports zero diagnostics in request_processor.lua and interface.lua with the
module's existing diagnostics settings. The generated-API, asymmetric-field
and Lua-version platform tests pass (three tests); buildPlugin is up to date.
FDE version remains 0.7.8-dev. No interactive IDE validation. The full analyzer
branch audit/rebase and final rebuilt dependency will follow this baseline.

# Official LSP4IJ nightly — 2026-10-13

Current dependency follow-up: EmmyLua2 build 148 contains analyzer `c35d8ae4`.
UP-041 fixes named union parameter aliases, clearing both false custom-event
argument warnings at LTN request_processor.lua:811 and :910. Packaged-server
replay of the fixed mod snapshot removes exactly those two diagnostics; three
unrelated diagnostics remain and none are added. The standalone analyzer suite
passes 2,417 tests; the combined work suite passes 2,596, plus Clippy/formatting.

Three relevant platform checks passed with build 148 and this nightly: generated
API definitions in separate workspaces, asymmetric API fields and Lua version
selection. All 23 existing FDE archives retain their hashes and modification
times. This is an analyzer dependency update only; FDE stays at 0.7.8-dev.
The broader results below apply to build 145. Two file-event/RPC timeout checks
observed with build 146 were not retested or fixed. No interactive IDE validation
was performed. Evidence: analyzer
`build/investigations/event-type-union-20261013/package-verification.json` and
`diagnostic-diff.json`, plus FDE `build/logs/` and `build/test-results/test/`.

Development now uses official Marketplace nightly `0.21.1-20261011-014957`
(update `1191193`) instead of `0.21.1-SNAPSHOT-factorio-formatting-patched2`.
The successful upstream publishing run `38103129629` built `f3825955`, which
contains both contributed fixes: breakpoint removal (#1679) and file-specific
server selection/formatting (#1688, merge `baf0413c`). Later scheduled runs skipped
publishing because that source revision was unchanged.

`lsp4ij.lock` pins the immutable Marketplace archive URL and SHA-256
`178efd01e7023099fda4707c98aa6e9edd25e3f83371bd1372be04c77c48905f`.
`scripts/build-lsp4ij.sh` verified the archive, plugin ID/version and prepared
`dev/plugins/lsp4ij` using its existing official-download path. No source patch
or script change was needed. The local LSP4IJ work branch remains for history.

Validation on IDEA 262 with EmmyLua2 build 145:

- All 22 EmmyLua2 client tests passed using the established routing test harness.
- FDE unit tests: 59 passed, one optional native-game test skipped.
- All 22 selected IntelliJ platform tests passed: eight per-module language
  service/formatting checks, breakpoint removal, seven stop cases, restart and
  five REPL/completion/trace/address-display cases. Real mod navigation uses
  copies of `inventory-sensor-improved` and `logistics-sensor`.
- FDE 0.7.8-dev and EmmyLua2 build 145 ZIP checksums and modification times are
  unchanged. Neither archive needs rebuilding for this dependency replacement.

The first restricted unit run could not inspect test subprocesses (`sysctl`);
rerunning with normal process access passed. An initial direct EmmyLua2 test
invocation hit its known old Gradle-plugin SDK descriptor issue; the documented
test harness passed with its existing Gradle-plugin override. No test or product
source was changed to address either environment issue.

Install only `../upstream/lsp4ij/build/distributions/lsp4ij-0.21.1-20261011-014957.zip`
and restart IntelliJ. Alternatively, use the upstream nightly Marketplace
repository. The regular IDE profile was not modified or tested interactively.
Evidence is in `build/logs/lsp4ij-nightly-20261013/`; EmmyLua2's test log is also
retained under its worktree's `build/logs/`.

# Toolchain check correction — 2026-09-28

Version 0.2.4 checks FMTK with `--help`, which includes its version and exits
successfully. FMTK has no `--version` option; its `version` subcommand increments
a mod's version and is not a diagnostic command. Node/Factorio `--version` and
Factorio `--help`/`--dap` validation are unchanged. The four diagnostic commands
were verified directly with the installed tools; the Tools menu was not exercised
interactively for this fix.

# Development tree relocation — 2026-09-28

Active scripts now use `dev/` and repository-local `build/` paths. Historical
paths in the older results below remain unchanged. See
[DEVELOPMENT_LAYOUT.md](DEVELOPMENT_LAYOUT.md) for the directory map.

Validated after relocation: analyzer release build and EmmyLua2 package/hash/pin
checks, 30 Factorio unit tests, five Factorio platform tests using real-mod copies,
five EmmyLua2 routing tests, language/module protocol probes, package metadata
and mock-portal publishing checks. The relocated debugger fixture also passed
three launch/breakpoint/inspect/evaluate/step/dependency-breakpoint/disconnect
cycles, with exit code zero each time. Build logs are now automatically captured under
each repository's `build/logs/`. The isolated IDE profile was prepared at
`dev/ide`; it was not opened for interactive UI acceptance. Preparation replaces
the Factorio plugin directory before extracting its ZIP so obsolete versioned
JARs cannot remain alongside the current JAR.

# Exclusion path correction — 2026-09-28

Version 0.2.3 removes the erroneous `base/scripts/` entries from IntelliJ defaults.
Only `base/script/` is valid. The seven typo entries saved by 0.2.2 are also removed
when settings load; unrelated custom exclusions are preserved. The upstream
VS Code correction remains on its separate PR branch.

# Filtered Factorio data library — 2026-09-28

Version 0.2.2 applies the VS Code FMTK's data-library `ignoreDir`/`ignoreGlobs`
defaults, plus the stateful story helper and current `base/script` scenario
helpers (the upstream defaults use `base/scripts`). Exclusions can be edited
and restored in Configure Factorio Project → Factorio data library → Edit
exclusions. They apply to the installed game library only; FMTK's helper stubs
and the mod's own files remain indexed.

All five real-process platform tests pass. The generated-API regression verifies
that storage contains the mod's `sensor_data` without scenario fields, and that
`util.table.deepcopy` navigates to FMTK's stub. The actual-mod regression now
loads the complete generated API and filtered game library into copies of both
mods, confirms local `This:storage()` navigation, and checks storage hover in
`lib/this.lua`, including `sensor_data` in logistics-sensor. No original mod
files were changed. The new exclusions dialog has not been exercised interactively.

Install `build/distributions/intellij-factorio-0.2.2-dev.zip` and restart IDEA.
The previous patched EmmyLua2 build remains suitable.

# EDT lifecycle fix — 2026-09-28

Version 0.2.1 fixes the reported `LanguageServerExplorer.handleAdded` EDT assertion.
Background module reconciliation previously registered server definitions directly;
LSP4IJ then updated its Swing tree on that same background thread. Registration,
replacement, removal and restart now run on the EDT. Background disposal deactivates
servers immediately and schedules registry cleanup; pending configuration cannot
recreate disposed definitions. Generation and dependency buffer work stay in the
background.

All five platform tests pass. The new regression observes real registry callbacks during background
configuration, replacement, module removal and disposal, asserting that every
notification arrives on the EDT. It also tests configuration queued around disposal.
The generated-API background configuration test and existing real-mod navigation,
locale, dependency update and restart tests are retained. This is automated platform
validation; the user's running IDE was not modified or exercised interactively.
Install `build/distributions/intellij-factorio-0.2.1-dev.zip`; the patched EmmyLua2
build from the previous installation remains suitable.

# Per-mod manager update — 2026-09-27

The 0.2.0 development build uses one EmmyLua and one FMTK instance per mod.
See [PER_MOD_SERVERS.md](PER_MOD_SERVERS.md) for installation prerequisites,
configuration, automated coverage and the remaining importer-type refresh
limitation. All 28 unit tests and four real-process IDE platform tests pass, including generated API
hover and `This:storage()` navigation in copies of the two reported mods.
No everyday IDE installation or interactive UI acceptance was performed for this
change. Earlier UI results below describe earlier builds.

Plugin Verifier now runs offline against the exact patched client dependencies.
It reports **Compatible** with IU-262.10968.63: no unresolved classes or binary
compatibility problems. Its strict Gradle task still exits unsuccessfully for
seven internal API usages (including existing completion-cache/`Toolkit` access
and the manager's editor refresh), with eight deprecated and 26 experimental API
usages also reported. Keep LSP4IJ at the validated 0.21.0 until revalidated.

# Development acceptance — 2026-09-25

The original single-mod core workflows pass in the isolated IDEA 262 environment. This remains a
development build with the limitations and untested edge cases listed below.

## Verified

- Java package, Gradle group and plugin ID: `de.softwareforge.factorio`.
- Java compilation, plugin ZIP construction, and 22 unit tests pass.
- Unit tests cover preserving user EmmyLua settings, idempotent generation,
  ZIP traversal rejection, versioned dependency extraction, credential redaction, per-directory operation
  locking, failed process reporting, owned-child cancellation, staged settings,
  graceful debugger stop and its bounded force-kill fallback.
- JetBrains Plugin Verifier reports **Compatible** with IU-262.10968.63.
  It reports experimental LSP4IJ DAP APIs and internal completion-cache access;
  upgrades of those dependencies require revalidation. The verifier resolves the
  marketplace EmmyLua2 dependency; the isolated runtime uses our patched build.
- IntelliJ's isolated startup log confirms the plugin loads alongside EmmyLua2
  and LSP4IJ. No plugin startup exception was recorded in that run.
- FMTK typechecking and all 35 existing LSP tests pass. Lint of publish.ts
  still reports two pre-existing `prefer-promise-reject-errors` findings unrelated
  to the one-line publish-precondition fix.
- The bundled CLI passes local package/publish tests: archive contents,
  compile hooks, dirty-tree/wrong-branch rejection, release commits/tag/local push,
  version/changelog updates, mock upload/details, invalid credentials, hook
  failure, network failure and process-group cancellation. No live portal request.
- Native Factorio DAP protocol passes three launch/stop cycles with variables,
  evaluation, stepping, probe/dependency breakpoints and clean exit codes.
- API/prototype/event assistance, imports, locale close/reopen behavior, watcher
  registration and changelog protocol checks pass. Ordinary dependency edits
  propagate after the dependency's didOpen has completed.

## New isolated IDE evidence

After the desktop was unlocked, actual interaction with this plugin established:

- The regeneration action produced 1,168 Factorio 2.1.20 API files and updated
  EmmyLua libraries. Quick Documentation identifies `event.tick` as `MapTick`
  in `EventData.on_tick` without an explicit callback annotation.
- A standard Toggle Line Breakpoint on control.lua:13 selected the plugin's
  breakpoint. Debug launched Factorio and stopped at that source line.
- Variables showed `count = 41`, the nested table and `LuaSurface: nauvis`.
  Expanding the nested table displayed its inner table containing `value = 41`.
  The evaluation editor returned `42` for `count + 1` and `"nauvis"` for
  `game.surfaces[1].name`.
- Step Into entered helper.lua:6; Step Over reached line 7 with `sum = 42`;
  Step Out returned to control.lua:14 with `result = 42`. Another Step Into
  entered the copied LTN metrics.lua:66 with `key = "probe"`.
- Three launches hit the persisted probe breakpoint. The third session also
  hit a breakpoint in LTN metrics.lua:66 after its registration settled.
  Stop ended each process without an orphan. Those initial UI stops used
  SIGKILL; the September 25 fixes and two later clean UI stops supersede that
  shutdown limitation (see below).
- Build Mod ZIP completed and produced the probe archive. The publishing
  preview displayed the mod/version, destination and release effects; Cancel
  exited without supplying credentials or contacting the portal.
- Go to Declaration on the Lua locale key navigated to probe.cfg:2.
- The final build completed `game.get_sur` to `game.get_surface`,
  `item.stack_si` to `item.stack_size`, and `fmtk-probe.re` to
  `fmtk-probe.ready`. Prototype Quick Documentation showed the generated
  `data.ItemPrototype` field type and documentation.
- Local helper and cross-mod LTN calls navigated to their definitions. Helper
  documentation showed the integer parameters/return type. Adding `ui_added`
  to the copied dependency propagated to its consumer's completion after refresh.
- External locale creation, change, rename and deletion passed after IDE
  Refresh. With an unchanged Lua document/caret, replacing `fresh` with
  `fresher` in the locale file changed the next completion to `fresher`.
  Navigation followed the renamed file and reported no declaration after deletion.
- A duplicate locale key produced `Duplicate Key`; editing its name cleared
  that diagnostic before the explicit save. A malformed changelog separator
  produced `Category line prefix incorrect. Missing separator.`
- The settings page displayed the persisted executable paths, active mod and
  dependency. Increment Mod Version changed the copied mod from 0.1.0 to 0.1.1.
  Run Package Script executed a harmless fixture script and wrote its expected
  result beneath the copied mod.
- Reopening the project started one EmmyLua server and one FMTK server, using
  the persisted project settings. The previous servers exited with their IDE.

Temporary completion diagnostics were removed, and insertion checks were
repeated on the final build. The automation did not capture completion popups;
the evidence records the inserted text. The cache-reset contributor explicitly
precedes `LSPCompletionContributor`, and the same-caret locale update passed.

## Remaining acceptance and limitations

UI access intermittently returned `cgWindowNotFound` but recovered for the
checks above. The service checkbox and locale discard workflow subsequently
passed the September 25 checks below.
Real publishing and credential storage against a live portal are intentionally
outside acceptance; publishing execution uses the loopback harness.

The plugin suppresses raw stdio protocol output in its console, avoiding
LSP4IJ 0.21.0's fragmented-message filtering issue. Decoded DAP output events,
stderr and IDE status remain visible. Stop explicitly requests disconnect with
`terminateDebuggee: true`, waits up to five seconds off the UI thread, and
falls back to process-tree termination if the adapter does not exit.

EmmyLua 0.24 dispatches didOpen asynchronously while didChange is synchronous.
Sending an edit immediately after opening a dependency can let the open handler
overwrite the new buffer contents. The original rapid-open/edit probe failed;
waiting one second for opening to settle passed. A diagnostic-barrier variant
was also attempted, but library diagnostics are not reliably emitted. No upstream Rust server patch is bundled.

The IDE logged a recovered VFS `FileDeletedException` during the external
deletion test; the subsequent navigation result correctly reflected deletion.

## September 25 edge-case validation

- Disabled services through the settings checkbox: FMTK exited while the same
  EmmyLua process stayed alive. Reopening Configure now leaves the checkbox
  disabled; previously the action silently enabled services before Apply.
  Re-enabled services and restarted the IDE: one FMTK and one EmmyLua server
  ran using the persisted settings. Suggested mod roots are staged in the form
  rather than written when opening settings; the unit test covers cancellation.
- Added a locale key without saving; verified the disk file was unchanged and
  Lua completion inserted the unsaved key. Undid the locale edit, closed and
  reopened the locale file: the removed key yielded `No suggestions`, while the
  persisted key still completed. This UI check uses Undo to discard; the protocol
  harness separately covers didClose with an outstanding unsaved buffer.
- Two successive debug launches hit control.lua:13, displayed variables, and
  stopped with exit code 0. Factorio logged `Goodbye`; no Factorio process was
  left behind. Game output remained visible with no raw DAP fragments.
- Unit tests cover Stop initiating disconnect with stdin still open and an
  unresponsive adapter being killed within the bounded fallback.
- Plugin Verifier remains Compatible (8 experimental and 4 internal API uses).

## Evidence locations

Under `../spike/`:

- `plugin-final-build.log`, `plugin-verification.log`, `plugin-toolkit-tests.log`
- `plugin-final-publishing.log`, `plugin-publishing-tests/run-*/results.json`
- `plugin-protocol/evidence/` and its named run logs (retain failed runs)
- `plugin-ide/log/idea.log`
- `plugin-ui-evidence/` (individual accessibility captures, including failed
  completion attempts; only the checks described above are accepted)
- `plugin-ui-final-build.log`
- `plugin-edge-build.log`, `plugin-edge-tests.log`, `plugin-edge-verifier.log`
- `plugin-ui-evidence/edge-*` (settings, unsaved locale and clean DAP stop captures)

Gradle test and verifier reports are under `build/reports/`.

After acceptance, the isolated IDE and both language servers were stopped; no
Factorio process remained. Disposable probes and changed mod metadata were
preserved under `plugin-ui-evidence/fixture-final/`, then the copied mod's
metadata and LTN source were restored. The everyday IDE profile was not changed.

## Project/module follow-up

Tested with IDEA 2026.2.3 (IU-262.10968.63), macOS 27 on Apple M2 Max,
Factorio 2.1.20, patched EmmyLua2 0.24.0-115 and LSP4IJ 0.21.0.

- New Project and New Module both expose **Factorio Mod** and create the seven
  requested files plus prototypes/scripts/graphics directories. The generated
  mod loaded successfully in Factorio while creating a disposable save.
- Existing-sources import attached an external mod through the native importer.
  Hash comparison confirmed every imported mod file was unchanged. Its `.iml`
  was placed under the IDE project's `.idea/modules` directory.
- Fresh-project API generation and startup of EmmyLua/FMTK services were
  automatic. Reopening the multi-module project retained its modules.
- Settings listed imported/generated mods and the legacy configured root.
- Packaging from each external module's editor produced that mod's ZIP.
  A regression test verifies default metadata exclusions, user ignores, and
  explicit package extras against the updated FMTK CLI.
- A module-associated Factorio launch stopped at control.lua:13 with count=41;
  Stop exited with code 0 and disconnected successfully.
- Unit coverage includes invalid/duplicate identities, ambiguous roots,
  canonical symlink deduplication, module removal and metadata repair,
  nonempty destinations, metadata preservation, and legacy service migration.

Evidence: `../spike/module-ui/evidence`, `../spike/module-ui/load-test/output.log`,
`../spike/package-metadata-test/results.json` (paths relative to the repository).

**Original failure, resolved by the follow-up below:** `test-module-services.py` reproduced wrong short-import
resolution and failed named cross-mod imports with two attached external roots.
EmmyLua indexes a single global module path; identical helper.lua names collide,
and root stripping prevents the generated named module maps from matching.
FMTK locale completion and watched-file creation/deletion work in both roots. This result limits the new
multi-module Lua workflow and does not invalidate the earlier single-mod tests.
At that checkpoint no additional EmmyLua server patch was bundled. The previously documented
rapid-open/edit race also remains.

Removal acceptance also passed in the final isolated build: with all modules
removed, FMTK stopped and plugin-owned API libraries, roots and maps disappeared.
Pre-existing user roots/maps/libraries and diagnostics remained unchanged.
Evidence: `../spike/module-ui/evidence/removed-module-config.json`. The original
test modules were restored after closing the IDE. Final build/test/verifier log:
`../spike/plugin-modules-final-build.log` (22 tests, Compatible; four deprecated,
20 experimental and four internal API usages).

## EmmyLua multi-root fix follow-up

Configuration experiments (roots, libraries, packages, strict roots) could not
make both local and named imports correct. Evidence:
`../spike/emmy-config-tests/results.json`. Upstream main retained the same index.

The generic Rust fix is signed commit `966a16d` on
`fix/workspace-relative-module-resolution`, based on upstream `aaaca684`.
Development uses its signed backport `7562964` on `work/intellij-modules`, based
on 0.24.0, and EmmyLua2 `0.24.0-115-IDEA262-patched-modules`. Only the macOS arm64
server in that development ZIP is patched. Both repositories remain separate;
the upstream PR branch contains no local packaging or Factorio-specific logic.

- Upstream: 1,096 analysis tests and 213 server tests passed, one ignored server
  test. Clippy completed with warnings only in unchanged files.
- 0.24.0 development backport: 1,082 analysis tests and 213 server tests passed,
  one ignored server test. Release build and EmmyLua2 packaging passed.
- Multi-module definition, inferred member completion, named cross-mod imports,
  and locale completion/create/delete checks all pass. Existing single-mod API,
  event, dependency-edit and locale lifecycle protocol checks also pass.
- Actual IDE: wizard-probe imported its own `wizard_marker`; import-probe imported
  its own `import_marker`; the named cross-mod import completed `import_marker`
  and navigated to import-probe/helper.lua. Local import navigation selected the
  correct helper in both modules.
- Empty-prefix completion did not consistently display in the client even when
  the captured server response was correct. Typing a member prefix and invoking
  completion worked. The earlier rapid-open/edit race remains outside this fix.
- Development preparation now replaces owned dependency directories instead of
  leaving old versioned JARs beside the new ones. Startup confirms the modules
  build; the temporary protocol wrapper was removed after validation.
- Factorio plugin: 22 tests pass and Plugin Verifier reports Compatible against
  the new development dependency (same dependency API warnings).

Evidence: `../spike/emmy-{upstream,development}-protocol.log`,
`../spike/emmy-development-single-mod.log`, `../spike/emmy-module-ui-evidence`,
`../spike/emmy-{patch-test,upstream-ls-tests,development-tests,upstream-clippy}.log`,
`../spike/emmylua2-module-build.log`, `../spike/factorio-emmy-module-build.log`.


## September 27: main-based analyzer and relocated repositories

`emmy-analyzer.lock` now pins `34b9c1071b5bc9b075c851deaf259657de775acf`,
the main-based analyzer development merge (0.25.1). EmmyLua2 packaging commit
`47bfa05` on `work/patched-build` produces
`IntelliJ-EmmyLua2-0.25.1-115-IDEA262-patched-modules.zip`. Both upstream
repositories, plus `vscode-factoriomod-debug`, now live under `../upstream/`.
Build, license collection, and packaging test paths have been updated. The FMTK
source pin remains `6dc3400fafbeb5f2c21702e06b7003e3027d4226`.

Validation against the new dependency:

- `scripts/build.sh test buildPlugin verifyPlugin` passed: 22 tests, no failures
  or skipped tests. Plugin Verifier reports Compatible with IDEA
  IU-262.10968.63; the existing four deprecated, 20 experimental, and four
  internal API usages remain.
- All 10 single-module and 12 multi-module language-service checks passed with
  the packaged arm64 analyzer and rebuilt FMTK bundle. Single-module tests used
  a fresh copy of the existing fixture, with absolute library paths updated.
- Packaging metadata and simulated publishing regressions passed after their
  FMTK paths were updated. Publishing used fake credentials, temporary Git
  repositories, and a loopback-only portal; no real publication occurred.
- The Factorio ZIP's FMTK source stamp matches `toolkit.lock`, and its CLI
  matches the tested bundle. The EmmyLua2 package's embedded analyzer pin and
  native binary hash were checked during its build.

Evidence is in `build/evidence/emmy-0.25.1/` (build, protocol, packaging and
simulated-publishing logs; single/modules JSON results). The new artifact is
`build/distributions/intellij-factorio-0.1.0-dev.zip`.

`test-language-services.py` now accepts `EMMY_LS` and resolves tool paths from
this repository, independently of `FACTORIO_TEST_ROOT`. This permits testing a
new analyzer with fresh fixtures without updating the isolated IDE installation.
Neither IDE installation was changed, and actual IDE UI/debug acceptance was
not rerun. The earlier completion-display and rapid-open/edit limitations remain.
Only macOS arm64 includes the local analyzer patch; other servers in the
EmmyLua2 package are upstream 0.25.1 binaries.

## Separate runtime attribute read/write types — 2026-09-30

Implemented and validated on macOS arm64 with Factorio 2.1.20. FMTK's optional
`docs --target emmylua` emits complementary `@field (read)` / `@field (write)`
definitions. The plugin requests that format and includes its target/revision in
the definition cache key. Existing FMTK output remains the default.

The analyzer keeps getter inference separate from setter checking, including
nilability, inherited/generic fields, assigned callback parameters, table input
context, completion, hover, and definition navigation. Writes invalidate prior
getter narrowing without replacing the getter type with the assigned value.
Read-only/write-only restrictions and directional index operators are deferred.

Source revisions and review branches:

- FMTK development `63181fb`, review `fix/asymmetric-api-attributes` at
  `fe2636b` (based on `upstream/next`). The review worktree is
  `upstream/vscode-factoriomod-debug-worktrees/asymmetric-api-attributes`.
- Analyzer development `b7b7045a`, review `fix/asymmetric-field-types` at
  `384d9d35`, stacked on `fix/index-metamethod-presentation`. The review worktree
  is `upstream/emmylua-analyzer-rust-worktrees/asymmetric-field-types`.
- EmmyLua2 build `0.25.1-127-IDEA262-patched-modules`, packaging commit `1ca4499`.
  Shared build paths now also work from the linked patched-build worktree.

Validation:

- FMTK typecheck, changed-file lint, and two CLI generation tests passed.
- Analyzer development: 1,127 analysis tests, 239 LSP tests (one pre-existing
  ignored test), and 191 parser tests passed. Nine focused tests also passed on
  the independent analyzer review branch.
- The packaged analyzer passed `python3 scripts/test-asymmetric-api.py` against
  all 17 asymmetric attributes in the installed API: getter assertions before
  and after writes, valid setter input, deliberately invalid assignments, burner
  hover, and getter-member completion after assigning a string identifier.
- Factorio plugin: 35 unit tests and the complete 17-test IntelliJ platform suite
  passed, including `testAsymmetricApiAttributes`, regeneration, per-mod services,
  and navigation using copies of real mods. EmmyLua2's 22 plugin tests passed.
- Platform command: `bash scripts/build.sh
  -Porg.jetbrains.intellij.platform.useCacheRedirector=false -PplatformTests
  -PrealMods=/Users/henning/factorio/mods_21 test buildPlugin`.
- An initial platform run lacked the existing real-mod test input; a later run
  caught a hover assertion that assumed one alias rendering. The final full run
  passed after supplying the fixture and accepting equivalent named/expanded
  write types.

Evidence is in `build/logs/asymmetric-*.log` and
`build/test-work/asymmetric-api/results.json`; analyzer suite logs are in its
active development worktree's `build/` directory. The platform test uses isolated
IDE processes. No interactive desktop acceptance or regular-profile installation
was performed. Only the macOS arm64 bundled server includes these patches.

The Factorio plugin version is `0.4.0-dev` for this feature, which requires the
matching patched EmmyLua2 build below. The version-only change passed
`buildPlugin`, and the packaged plugin descriptor was verified as `0.4.0-dev`.
The build log is `build/logs/version-0.4.0-dev-package.log`.

Installable archives:

- `intellij-factorio/build/distributions/intellij-factorio-0.4.0-dev.zip`
- `upstream/Intellij-EmmyLua2-worktrees/patched-build/build/distributions/IntelliJ-EmmyLua2-0.25.1-127-IDEA262-patched-modules.zip`

Install both matching archives and regenerate the Factorio API definitions to
use the feature in an existing IDE installation.

## DAP tracing controls (2026-09-30)

Factorio run configurations now persist verbose console tracing, optional
DAP-only file logging, and an output folder. A bounded background writer creates
a unique UTF-8 `.jsonl` file for every session. Each line is a compact DAP
envelope with sequence IDs, command/event, and payload, serialized with LSP4J's
DAP serializer. Console-only tracing remains human-readable and verbose.
Logging failures disable only file logging.
When saving to file, protocol traces are excluded from the console; normal game
output and debugger errors remain visible. File failures do not enable console
tracing as a fallback.
The default folder is `factorio/dap` beneath IntelliJ's log directory; the debug
console reports the actual filename. No LSP4IJ patch or dependency update is needed.

Validation:

- 42 unit tests passed; the opt-in real-game test is skipped in the normal suite.
  Coverage includes both message directions, console-only/file-only trace routing,
  continued protocol output/error delivery, numeric envelope IDs, successful and
  failed responses, escaped multiline strings, UTF-8 payloads, concurrent sessions,
  ordered draining, startup disposal, file
  creation/write failures and queue overflow.
- Three IntelliJ UI tests and the existing breakpoint regression test passed.
  Logging controls were checked for enabled states, staging, XML persistence,
  cloning and legacy defaults. The rendered form was visually inspected at
  `build/reports/ui/run-configuration.png`.
- The opt-in Java/LSP4J protocol test launched Factorio twice using the disposable
  fixture, hit a breakpoint, read scopes/variables, evaluated `count + 1`, stepped
  in/out/over, and disconnected. Both sessions exited successfully and produced
  distinct files containing bidirectional requests/responses and stopped events.
  Every line parsed as compact JSON, response `request_seq` values matched request
  `seq` values, and output/evaluation payloads were preserved;
  no protocol traces reached the console, and DAP output delivery remained active.
- `test buildPlugin` passed. An initial sandboxed run failed three existing
  process-management tests because macOS process inspection was denied; the suite
  passed with that access enabled.

Preserved results are in `build/reports/dap-jsonl-results/` and
`build/reports/dap-platform-results/`; actual game traces are under
`build/test-work/dap-protocol/`. Build invocation logs are in `build/logs/`.
To repeat the opt-in protocol test, prepare the fixture through `scripts/protocol.py`,
then run:

```sh
FACTORIO_DAP_FIXTURE="$PWD/build/test-work/protocol/fixture" \
  bash scripts/build.sh -Porg.jetbrains.intellij.platform.useCacheRedirector=false \
  test --tests 'de.softwareforge.factorio.FactorioDap*'
```

`FACTORIO_EXECUTABLE` optionally overrides the macOS Factorio executable. The
fixture must use a separate write-data directory. These checks did not install
into or alter the regular IDE profile, and did not exercise an interactive IDE
debug session. This feature bumps the plugin to `0.4.1-dev`; its archive is
`build/distributions/intellij-factorio-0.4.1-dev.zip`.

## Game-requested debugger restart (2026-09-30)

Factorio 2.1.20 sends `terminated.body.restart.relaunchArgs` after applying a
changed mod selection, then exits. LSP4IJ 0.21.1's default `DAPClient.terminated`
ignores the restart field. The Factorio descriptor now handles that event,
waits up to 15 seconds for the old process handler to finish, and asks IntelliJ
to restart the run profile on the EDT. The next launch receives the original
restart value as `__restart`, following the
[DAP terminated-event contract](https://github.com/microsoft/debug-adapter-protocol/blob/main/debugAdapterProtocol.json).
This is session-only data, consumed from the execution environment without
editing or persisting the run configuration. No upstream patch is required.

Duplicate events cannot launch multiple replacements. Stop cancels a pending
restart synchronously; normal termination, project disposal, closed debug tabs,
and a process that fails to exit do not launch a replacement. The new session
performs initialization and breakpoint registration again, and gets its own DAP
log when file tracing is enabled.

Validation:

- The real game's restart event was captured after the user toggled the test
  mod in an isolated Factorio instance. Its unmodified payload was replayed in
  a new native `factorio --dap` connection: initialization/launch completed and
  disconnect exited with code 0. Evidence: `build/test-work/restart-probe/evidence/`
  and `build/logs/restart-relaunch.log`. A first replay under the restricted
  process sandbox crashed in macOS graphics initialization; the replay succeeded
  with normal app runtime access.
- The IntelliJ platform regression runs the real run-profile runner, LSP4IJ
  clients and breakpoint registration against a controllable adapter. It checks
  two successive automatic restarts (including immediate process exit without a
  disconnect response), opaque payload transfer, duplicate events, restored
  breakpoints, normal quit, a clean manual rerun, and Stop during pending restart.
  It and the existing three configuration UI tests and breakpoint regression
  passed: five tests total. Results: `build/reports/restart-platform-results/`.
  The test keeps background progress tasks asynchronous, as in a running IDE;
  IntelliJ's default synchronous headless behavior deadlocks LSP4IJ startup.
- Unit coverage exercises restart values, single-use payload consumption,
  duplicate suppression, and cancellation before/after the request.
- `test buildPlugin` passed all 47 unit/protocol tests, including the opt-in
  real-game test's two launches, breakpoint hits, variable inspection, evaluation,
  stepping and clean disconnects. Preserved XML: `build/reports/restart-unit-results/`.

Repeat the platform checks with:

```sh
bash scripts/build.sh -Porg.jetbrains.intellij.platform.useCacheRedirector=false \
  -PplatformTests test --tests de.softwareforge.factorio.FactorioRestartTest \
  --tests de.softwareforge.factorio.FactorioBreakpointTest \
  --tests de.softwareforge.factorio.FactorioUiTest
```

The user installed `0.4.2-dev` and confirmed that changing the mod configuration
in the game now restarts Factorio with the debugger in their running IDE.
This completes interactive acceptance alongside the protocol and platform tests.
The build is `build/distributions/intellij-factorio-0.4.2-dev.zip`.


## Nullable dictionary lookups, 0.5.0-dev (2026-10-01)

This minor development release pins analyzer `772ec76d` and uses patched EmmyLua2
`0.25.1-128-IDEA262-patched-modules`. The independent analyzer change is
`fix/nullable-table-index` (`3548b7f5`), merged into `work/intellij-modules`.
Set `"strict": {"tableIndex": true}` in the mod's `.luarc.json` or `.emmyrc.json`
to treat missing dictionary entries as `nil`. The option is off by default.
No managed configuration override or annotation change is required. Required
named fields, explicit `__index` function returns, and iteration value types
remain unchanged. No production glue with the read/write patch was needed;
combined regression coverage lives on the analyzer work branch.

Validation:

- Independent analyzer: 1,101 analysis, 213 LSP, 191 parser tests passed.
  Combined analyzer: 1,139 analysis, 239 LSP, 191 parser tests passed. Each LSP
  suite has one existing ignored test. These source checks preceded packaging.
- EmmyLua2 release packaging and all 22 plugin tests passed. The ZIP's descriptor,
  analyzer source pin, executable hash, and Unix server modes (`0755`) were
  verified. System unzip preserved executable permission without correction.
- Factorio `test buildPlugin` passed: 46 unit tests passed, with the opt-in
  real-game DAP test skipped (47 total). Existing native module configuration/VFS
  reload, asymmetric API attributes, and Lua language-level platform tests all
  passed: three platform tests against the newly prepared dependency.
- A real stdio LSP probe ran the extracted release analyzer with FMTK's actual
  `mods.lua` annotation and a module-local `.luarc.json`. With `tableIndex` off,
  `mods["nullius"]` retained `string` and the original `unnecessary-if` warning.
  With it on, hover reported `string?` and that warning disappeared. The required
  field positive control still warned in both cases.

Evidence is under `build/logs/nullable-index-*`,
`build/reports/nullable-index-unit-results/`,
`build/reports/nullable-index-platform-results/`,
`build/reports/nullable-index-artifacts.json`, and
`build/test-work/table-index-package/`. EmmyLua2 build/test logs are in its worktree's
`build/logs/`. Automated checks did not modify the regular IDE profile or user
mod files. On 2026-10-01, the user confirmed that the rebuilt patch works in
their running IntelliJ instance, completing live IDE acceptance.

Install both archives, retained beside previous releases:

- `build/distributions/intellij-factorio-0.5.0-dev.zip`
- `../upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.25.1-128-IDEA262-patched-modules.zip`

The EmmyLua2 packaging script now also copies and verifies worktree-built ZIPs in
that main-repository distribution folder. Only the macOS arm64 analyzer carries
the local patches; other platform binaries remain upstream 0.25.1.

## Optional dictionary keys, 0.5.1-dev (2026-10-01)

This patch release pins analyzer `e7ffd3b5` and uses patched EmmyLua2
`0.25.1-129-IDEA262-patched-modules`. The independent branch
`fix/optional-dictionary-keys` contains signed commits `e3d5b79e` and `8dcd6c95`;
the latter addresses the review findings. Signed merge `e7ffd3b5` integrates
them into `work/intellij-modules` with strict/read-write compatibility coverage.

Indexing `table<uint64, ProcInfo>` with `uint64?` now yields `ProcInfo?`, avoiding
the false always-falsy warning on the following guard. The fix works with
`strict.tableIndex` off or on. Literal and instantiated generic aliases retain
their key types, and exact matching key aliases reuse a lookup while preserving
nil branches. Required named-field overrides remain intact. The original bug
predates `strict.tableIndex`; this release does not change that option's default.

Validation:

- Independent analyzer: 1,106 analysis, 213 LSP and 191 parser tests passed.
  Combined work branch: 1,157 analysis, 239 LSP and 191 parser tests passed.
  Each LSP suite retains one ignored test. Fifteen focused regression tests
  cover alias forms, required fields, recursive aliases and large key unions.
  The 8,192-member matching-alias cases take about 6 ms in debug tests instead
  of seconds; these are not release-server latency measurements.
- EmmyLua2 release packaging and all 22 plugin tests passed. Archive versions,
  source pins, binary hashes and executable modes (`0755`) were verified;
  system extraction preserves the executable bit without a repair step.
- Factorio `test buildPlugin` passed: 46 unit tests passed and one opt-in game
  test was skipped. The native module configuration/VFS reload, asymmetric API
  attributes and Lua language-level platform tests all passed (three tests).
- A stdio LSP probe exercised the packaged release server with both strict flag
  values. The original optional-key hover is `ProcInfo?`, its guard has no false
  warning, and guarded hover retains `ProcInfo`. Asserted keys retain the existing
  strict-option behavior. Optional literal and generic alias cases both yield
  `string?` without false warnings. The required-field positive control still
  warns in both cases.

Evidence: `build/logs/optional-key-*`,
`build/reports/optional-key-unit-results/`,
`build/reports/optional-key-platform-results/`,
`build/reports/optional-key-artifacts.json`, and
`build/test-work/optional-key-package/`. EmmyLua2 build/test logs are in its
worktree's `build/logs/`; analyzer logs are in each analyzer worktree's `build/`.

Install both archives from the usual distribution folders:

- `build/distributions/intellij-factorio-0.5.1-dev.zip`
- `../upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.25.1-129-IDEA262-patched-modules.zip`

Only the macOS arm64 analyzer contains local patches. No regular IDE profile or
user mod files were modified. Manual IDE acceptance remains pending.

## Imported function calls in assignment targets, 0.5.2-dev (2026-10-02)

This patch release pins analyzer `a7ea9de6` and uses EmmyLua2
`0.25.1-130-IDEA262-patched-modules`. The independent analyzer fix is signed
`3ac513d3` on `fix/duplicate-field-index-calls`, based on upstream main `aaaca684`;
it was merged into `work/intellij-modules` without conflicts or compatibility glue.

The upstream duplicate-field checker mistook calls in assignment targets, such as
`inventory[tools.createItemIdentifier(item)] = item`, for overwrites of the imported
function. The check now compares the reference with the complete assignment
target. References in its key or prefix are reads, and direct writes still warn.
This reproduces in both official analyzer 0.25.1 and our previous build 129.

Validation:

- Two new analyzer tests cover eight read-only expressions and five genuine
  redefinitions. The read-only test fails before the fix. Cases include dot and
  bracket syntax, function-valued keys/right-hand sides, multiple assignments,
  calls returning assignment prefixes, and function declarations.
- Independent analyzer: 1,093 analysis, 213 LSP, 191 parser tests passed.
  Combined work branch: 1,159 analysis, 239 LSP, 191 parser tests passed.
  Each LSP suite retains one existing ignored test. Formatting and whitespace
  checks passed.
- EmmyLua2: all 22 plugin tests and release packaging passed.
- Factorio: `test buildPlugin` passed, with 46 unit tests passing and one opt-in
  game test skipped. The three native module configuration/VFS reload,
  asymmetric API attributes and Lua language-level platform tests passed.
- The packaged release server passed a stdio LSP check: the inline call and
  temporary-key variant produce no duplicate diagnostic; direct reassignment
  still reports `duplicate-set-field` on the assigned member.
- Archive plugin IDs/versions, analyzer pin, binary hashes and `0755` Unix server
  permissions were verified. The main-repository and worktree Emmy ZIPs match.

Evidence is in `build/logs/duplicate-field-*`,
`build/reports/duplicate-field-unit-results/`,
`build/reports/duplicate-field-platform-results/`,
`build/reports/duplicate-field-artifacts.json`, and
`build/test-work/duplicate-index-call-package/`. The before-fix and official-server
comparisons are in `build/test-work/duplicate-index-call/` and
`build/test-work/duplicate-index-call-upstream/`, with matching protocol logs under
`build/logs/`. Analyzer and EmmyLua2 build/test logs remain in their worktrees.

Install both archives, retained beside previous releases:

- `build/distributions/intellij-factorio-0.5.2-dev.zip`
- `../upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.25.1-130-IDEA262-patched-modules.zip`

Only macOS arm64 includes the analyzer patch. The official LSP4IJ dependency is
unchanged. No regular IDE profile or user mod files were modified; manual IDE
acceptance remains pending.

## Formatting with multiple module servers, 0.5.3-dev (2026-10-07)

Reformat could select another mod's EmmyLua server because LSP4IJ's started-server
selection checked the shared Lua mapping without checking file enablement. That
server did not index the requested file and returned no edits. This is independent
of our upstream DAP breakpoint contribution; the formatter-selection code predates
it. Module-local `.luafmt.toml` works when the owning server receives the request.

Factorio now enforces module ownership in its formatting feature as well as its
client features. LSP4IJ's separate `fix/file-scoped-formatting` branch contains
signed commit `a0b68b10`, based directly on upstream main `4796cf99`. It adds the
file-enablement check to `hasAny` and `processLanguageServers` and includes four
regression tests. Signed merge `9191439a` integrates it into `work/factorio-build`;
work-only build commit `bce37200` packages the IDEA 262 version.

The release pins `0.21.1-SNAPSHOT-factorio-formatting-patched` by source revision
and ZIP checksum in `lsp4ij.lock`. `scripts/build-lsp4ij.sh` prepares that local
build and retains support for official archives pinned by URL/checksum. EmmyLua2
build 131 is rebuilt against it; analyzer pin `a7ea9de6` is unchanged.

Validation:

- All four independent LSP4IJ regression tests fail before the fix and pass
  after it: both shared helpers, whole-file formatting, and selected-range
  formatting. Tests include two servers with identical mappings but different
  file owners, plus changes to file enablement.
- The broader LSP4IJ comparison ran 66 tests: 29 failures without the fix,
  25 with it. All 25 remaining failures are the same pre-existing typing and
  automatic indentation failures on the local IDEA 262 SDK; no new failures.
  The release's 18 selected tests pass, covering the fix, existing formatting,
  server lifecycle, DAP breakpoints and upstream read/write usage handling.
- Factorio's new real-server test passes with the previous official LSP4IJ
  nightly, proving the local guard independently. Both mods honor their
  `.luafmt.toml` for whole-file and selection formatting; selection formatting
  leaves the unselected line unchanged.
- EmmyLua2's 22 plugin tests pass. Factorio's 46 unit tests pass, with one
  opt-in game test skipped. Ten self-contained IntelliJ platform tests pass:
  formatting, registry thread/lifecycle handling, independent Lua/locale
  servers, unsaved dependencies, native configuration/VFS reload, API isolation,
  asymmetric API attributes, Lua language level, breakpoint removal and restart.
  An initial broader run also selected the optional real-mod navigation test
  without `-PrealMods`; its missing-prerequisite assumption was reported as a
  failure by the platform harness. The release selection excludes that test.
- All three archive plugin IDs and versions were verified. LSP4IJ's SHA-256
  matches its source pin; the FMTK metadata and analyzer pin match the lock
  files. EmmyLua2's worktree/shared archives and prepared server bytes match,
  with Unix executable permissions preserved as `0755`.

Evidence: `build/logs/file-scoped-*`, `build/reports/file-scoped-unit-results/`,
`build/reports/file-scoped-platform-results/`,
`build/reports/file-scoped-official-factorio/`, and
`build/reports/file-scoped-artifacts.json`. Independent LSP4IJ comparison results
are in its fix worktree's `build/reports/file-scoped-comparison.json`; release
tests/build logs are in its build worktree. EmmyLua2 logs are
`build/logs/file-scoped-131-{tests,build}.log` in its worktree.

Install all three archives from their usual distribution directories:

- `build/distributions/intellij-factorio-0.5.3-dev.zip`
- `../upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.25.1-131-IDEA262-patched-modules.zip`
- `../upstream/lsp4ij/build/distributions/lsp4ij-0.21.1-SNAPSHOT-factorio-formatting-patched.zip`

Automated checks did not modify user mod files or the regular IDE profile.
On 2026-10-07, the user confirmed that formatting works in their running IDE,
completing live acceptance of this release.

## Reviewed formatting selection, 0.5.4-dev (2026-10-08)

This patch release updates LSP4IJ to
`0.21.1-SNAPSHOT-factorio-formatting-patched2` and rebuilds EmmyLua2 as
`0.25.1-132-IDEA262-patched-modules`. Factorio's ownership guard and the analyzer
and FMTK source pins are unchanged.

The review of [LSP4IJ PR #1688](https://github.com/redhat-developer/lsp4ij/pull/1688)
requested a shared matching predicate and an explicit null check for the PSI
file's virtual file. Signed follow-up `4ef6aa5c` implements both; its filter is
non-null, and the processor path supplies an accepting predicate. It adds a
nonphysical-file test and checks that an explicit rejecting filter stays effective.
The follow-up was pushed to `fix/file-scoped-formatting`, merged with signed
`8b9b8abb` into `work/factorio-build`, and packaged by `d96484ea`.

All 19 selected LSP4IJ tests pass on both the independent and development
branches, including five file-enablement regressions, existing formatting,
server lifecycle, breakpoint handling and read/write usage tests. These checks
use the installed IDEA 262 SDK. The broader suite's previously documented
baseline comparison was not repeated for this refactoring.

EmmyLua2's 22 plugin tests passed. Factorio's unit suite passed 46 tests with
one opt-in real-game test skipped; all ten selected platform tests passed,
including two-mod formatting with `.luafmt.toml`, module/service isolation and
reload, API typing, breakpoint removal and debugger restart. All three archives'
IDs, versions and pins were verified. The analyzer bytes are unchanged from
build 131; Unix server modes remain `0755`, and the shared/worktree EmmyLua2
archives match.

Logs and reports use the `file-scoped-review-*` prefix under each repository's
`build/`. Factorio's release evidence includes
`build/reports/file-scoped-review-unit-results/`,
`build/reports/file-scoped-review-platform-results/`, and
`build/reports/file-scoped-review-artifacts.json`. The updated PR's Windows CI
and archive build passed; Linux CI still failed before compilation while trying
to provision JetBrains Runtime 21. Its log is retained in the LSP4IJ fix worktree
at `build/logs/pr-1688/review-ubuntu.log`.

Rebuilt archives, retained beside the previous release:

- `build/distributions/intellij-factorio-0.5.4-dev.zip`
- `../upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.25.1-132-IDEA262-patched-modules.zip`
- `../upstream/lsp4ij/build/distributions/lsp4ij-0.21.1-SNAPSHOT-factorio-formatting-patched2.zip`

No regular IDE profile or user mod files were modified. The user accepted the
original formatting feature in 0.5.3-dev; these rebuilt packages have automated
validation only so far.

## Graceful debugger shutdown, 0.5.5-dev (2026-10-08)

Stop previously sent `disconnect` immediately and disposed the client when that
request completed. Disposal closed Factorio's stdin and the DAP reader while the
game could still be shutting down. The IDE log contained repeated `Pipe closed`
errors from late stdout. The user reported game crashes when stopping at a
breakpoint; the precise native crash mechanism was not established.

The Factorio client now follows the sequence used by VS Code: send `terminate`
when supported, wait for `terminated`, then send `disconnect`. A successful
terminate response is only an acknowledgement; it does not close the transport.
Factorio does not advertise `supportTerminateDebuggee`, so that optional
disconnect argument is omitted, as it is in VS Code. Game-requested restarts
still use `disconnect(restart=true)` and retain the existing relaunch payload.
Stop cancels pending restarts, including a restart event arriving during Stop.

Client disposal waits for process termination, IntelliJ's output readers, and
the DAP parser to finish, preserving final protocol events and file logs. On
macOS/Linux, adapter cleanup sends SIGTERM through `ProcessHandle.destroy()`;
unlike `Process.destroy()`, this does not close the Java stdio streams. Windows
retains process-tree termination, like VS Code. Recovery remains bounded: five
seconds for termination, two for disconnect, and five after SIGTERM before a
forced process-tree kill. These automatic timeouts are our recovery policy;
VS Code's first terminate request can wait for another user Stop instead.

Sources compared against the installed VS Code 1.141.0 revision:

- [Stop request selection](https://github.com/microsoft/vscode/blob/2a59476c9bfcb90b3ddc372c36762471b7dfad1c/src/vs/workbench/contrib/debug/browser/debugSession.ts#L426)
- [Disconnect and adapter shutdown](https://github.com/microsoft/vscode/blob/2a59476c9bfcb90b3ddc372c36762471b7dfad1c/src/vs/workbench/contrib/debug/browser/rawDebugSession.ts#L592)
- [Executable adapter signals](https://github.com/microsoft/vscode/blob/2a59476c9bfcb90b3ddc372c36762471b7dfad1c/src/vs/workbench/contrib/debug/node/debugAdapter.ts#L344)

Validation uses the actual IntelliJ runner and LSP4IJ client with a controllable
paused adapter. It covers delayed output after both acknowledgements, stdin
remaining open, exact terminate/disconnect ordering, unsupported and rejected
terminate requests, timeouts, SIGTERM recovery, forced fallback, and process exit
without a terminated event. The existing restart test also covers duplicate
events, immediate exit, breakpoint restoration and Stop cancelling a restart.
The unit process test independently checks final stdout and open stdin while
handling SIGTERM.

Final results: 46 unit tests passed (the opt-in native test skipped in that run),
all seven new shutdown platform tests passed, and the existing restart platform
test passed. The new paused-shutdown regression was also run against HEAD's old
implementation and failed specifically because stdin closed before cleanup;
the fixed sources were restored before the final passing run and archive build.
The final platform log contains no `Pipe closed` errors.

The opt-in native protocol test ran two full Factorio 2.1.21 sessions against
the isolated fixture: breakpoint, variables, evaluation, step into/out/over,
then the production shutdown coordinator while paused. Both sessions exited
with code 0, emitted `Goodbye`, and preserved the final `terminated` event in
their JSON Lines logs. This is protocol and platform-test validation, not a
manual test of the installed plugin in the user's project. Windows was not run.

Evidence uses `build/logs/dap-shutdown-*`, `build/reports/dap-shutdown-*`,
`build/test-work/shutdown-baseline/`, and native session
`build/test-work/dap-protocol/session-5095530084702815587/`.
The first sandboxed platform JVM aborted before tests; the runtime-access retry
worked. A unit fixture initially mistook the echoed command for child stdout;
its readiness check was corrected to accept only stdout events.

Installable archive: `build/distributions/intellij-factorio-0.5.5-dev.zip`.
LSP4IJ, EmmyLua2, analyzer and FMTK pins are unchanged. No regular IDE profile
or user mod files were modified.

## Factorio Development Environment branding, 0.5.6-dev (2026-10-08)

The IntelliJ plugin is now **Factorio Development Environment (FDE)**. Its plugin
descriptor, Gradle metadata and settings page use the full name. FMTK task
titles and plugin-generated operation/error messages use FDE. The CLI field
identifies the bundled FMTK in its tooltip.
The plugin description and README credit and link **Factorio Modding Tool Kit
(FMTK)** for API definitions, language services and packaging/publishing.
References to the actual FMTK CLI, schemas, configuration formats, environment
variables and dependency paths retain the upstream name. The plugin ID and
settings identifiers remain stable so this archive updates the existing plugin.

Added `META-INF/pluginIcon.svg` for the Plugins page. Its explicit 40×40 viewport
embeds the original 144×144 Factorio thumbnail from
`/Applications/factorio.app/Contents/data/base/thumbnail.png`, retaining the
supplied artwork and transparent padding. The image bytes are unchanged; the
SVG viewport controls display size. This preserves the original raster artwork
rather than tracing it into vector shapes. The existing 16×16 and 32×32 PNGs
remain the in-product file/action icons. The logo is credited to Wube Software.

The [JetBrains plugin-logo specification](https://plugins.jetbrains.com/docs/intellij/plugin-icon-file.html)
requires `META-INF/pluginIcon.svg` and a 40-pixel nominal size; plugin lists and
details use different display scales. Rendered the new resource with the
installed IDEA 262 SVG renderer at 40×40, 80×80 and 160×160 and visually inspected
the results. The 40-pixel rendering has visible bounds x=2..37, y=3..36, preserving
the required transparent perimeter. The same artwork works on light and dark
backgrounds, so no duplicate dark-theme resource is needed. The embedded source
keeps the SVG around 34 KB, larger than JetBrains' ideal 2–3 KB vector logo size.

`test buildPlugin` passed: 46 unit tests passed, one opt-in native game test was
skipped. Inspected the built JAR inside the distribution ZIP: the plugin name,
version, settings display name and FMTK acknowledgement match; the plugin logo
resource is packaged and embeds the original image bytes. The small PNGs and
FMTK source pin also match the existing assets and lock file. Light/dark
render previews are in `build/test-work/branding/logo-themes.png`. Manual
verification in the user's Plugins page has not been performed.

Evidence: `build/logs/fde-branding-build.log`, `build/test-work/branding/`, and
`build/reports/fde-branding-*`. Installable archive:
`build/distributions/intellij-factorio-0.5.6-dev.zip`.
No runtime dependency pins or user IDE profiles were changed.

## Lua debug REPL and evaluation errors, 0.6.0-dev (2026-10-09)

The user's red, bare `error` lines were failed watch evaluations, not shutdown
failures. Factorio returns `message: "error"` with the useful Lua diagnostic in
`body.error.format`. FDE now decodes that detail (including format variables) for
watch, hover and interactive evaluation failures. Evaluation errors stay next to
the expression; other failed DAP requests and genuine game stderr still appear in
the game console. File traces preserve the original DAP envelopes and error body.
Console-only traces retain the existing human-readable format.

Nested evaluation exception stops were caused by FDE forcing
`hookDebugConsole: true`. Factorio documents that flag as enabling error hooks
inside REPL evaluation; both Factorio and VS Code default it to false. FDE now
sends false, including for previously saved launch configurations. No synthetic
continue or step-out requests are needed, and evaluation context remains `repl`.
Normal game exception filters are unchanged.

Added a **Lua REPL** debugger tab using IntelliJ's expression history editor and
value tree. Enter/Evaluate sends an expression or statement with the currently
selected DAP frame. Results are expandable, including nested tables and Factorio
objects. The game console is read-only so input cannot corrupt protocol stdin.
One REPL evaluation runs at a time; up to 100 results are retained while paused.
Resuming/stepping/stopping expires the results and ignores late responses;
command history is retained. This release requires a suspended Lua frame and has
no REPL completion: Factorio 2.1.21 does not advertise `supportsCompletionsRequest`.
No upstream dependency changes were needed.

Validation:

- 50 unit/native tests passed, including two isolated Factorio 2.1.21 sessions.
  With all three exception filters enabled, Lua errors, an invalid native API
  argument, a nil member and a syntax error returned failed evaluation responses
  without a nested stop or changed stack/frame/line. Assignment persisted, table
  results expanded, stepping worked, and both sessions terminated with Goodbye
  and exit code 0.
- 11 IntelliJ platform tests passed: three new REPL tests plus seven shutdown
  cases and the existing restart test. REPL tests cover file/console/no tracing,
  selection of the correct frame and `repl` context, command history, nested
  expansion, detailed watch errors, old saved launch options, preserved stderr,
  duplicate submission prevention and late responses after resuming.
- The first sandbox-only unit run hit the existing macOS `sysctl` restriction in
  process tests; the runtime-enabled run passed. The first native run exposed a
  test assertion expecting unquoted member names; Factorio returns `"inner"`.
  Corrected that assertion and reran successfully.

Evidence: `build/logs/dap-repl-*`, `build/reports/dap-repl-native/`,
`build/reports/dap-repl-platform/`, and native session protocol traces under
`build/test-work/dap-protocol/session-767838598632461332/`.
Archive: `build/distributions/intellij-factorio-0.6.0-dev.zip`.

Live UI validation also passed in the isolated IntelliJ IDEA 2026.2.3 profile.
Enter evaluated `nested`; expanding its table and `inner` child displayed `value`
as 41. `surface.get_tile(nil)` showed the full red diagnostic beside that REPL
entry while the game stayed at control.lua:13, without extra exception frames.
Keyboard history selected prior commands and Enter ran the recalled expression.
The final layout has a Lua REPL tab beside Console. Stop logged Goodbye, successful
disconnect and exit code 0; the isolated IDE was then closed. No new IDE ERROR
records were logged. Screenshots are in `build/reports/dap-repl-ui/`. The three
REPL platform tests were rerun successfully after the tab placement refinement.
The regular IDE profile and user mod sources were not changed.

## Runtime REPL completion, 0.6.1-dev (2026-10-09)

The 0.6.0-dev REPL/evaluation work was committed first as signed `43f3748`.
This feature builds on that clean baseline; no dependency pins or upstream
repositories changed.

The Lua REPL uses IntelliJ's completion popup on a private plain-text PSI document.
Invoke Basic Completion (Ctrl+Space in the tested macOS keymap). Suggestions read
DAP scopes and variables from the selected paused frame, without `evaluate`
requests. Locals shadow upvalues/globals; later local slots win. Mod storage is
not flattened into the lexical scope. Simple dot/colon members and literal
string/integer index chains are supported, including Factorio's `[1] nauvis`
labels for LuaCustomTable entries. Quoted keys receive closing delimiters, and
completion in the middle of a name replaces its remaining suffix.

Caches are scoped to one paused frame and discarded on REPL evaluation, frame
change, resume/step/stop or disposal. Late replies cannot refill a stale popup.
Requests have a three-second deadline; waiting is cancellable. Failed requests
can be retried. Enter accepts a popup item before a subsequent Enter evaluates it.
The existing command history and expandable result tree remain in place.

Limits: up to 1,000 entries per scope/table and 16 path components; no computed
indices, call results, metatable lookup, virtual debugger nodes or lazy values.
Factorio 2.1.21 does not advertise DAP completion. Its variable responses expose
API attributes but omit most API methods; those methods and annotation-only/nil
fields are not suggested. Adding API/LSP completion remains separate work.

Validation:

- 55 unit/native tests passed, none skipped. New cases cover safe path parsing,
  escaping, shadowing, storage isolation, cached reads, stale replies, size limits,
  failed-request retry and lazy/virtual exclusion. Native acceptance launched two
  real Factorio sessions and completed local names, nested/quoted members, API
  attributes and `game.surfaces[1].na`; evaluation error, stepping and shutdown
  checks continued to pass. Initial native probes exposed omitted API methods
  and labeled numeric keys; expectations/handling were corrected and rerun.
- Four REPL platform tests passed. The completion test exercises the actual
  IntelliJ popup and insertion, including middle-of-name and quoted-key edits,
  while asserting that completion sends no evaluation requests. A follow-up
  focused test passed after changing it to edit the initialized input document,
  matching normal typing. The final four-test platform run and build also passed
  after removing temporary diagnostics (`repl-completion-final-build.log`).
- Live isolated IDEA 2026.2.3 / Factorio 2.1.21 check passed: `nes` became `nested`
  on the first Enter with no result added; the next Enter evaluated the table.
  `nested.in` became `nested.inner`; `nested['in` became `nested['inner']`.
  After evaluating `nested.added = 42`, fresh completion found `nested.added`.
  Stop reported Goodbye and exit 0. The app capture did not show the floating
  lookup window, but actual keyboard selection and resulting text were verified.
  Temporary diagnostic logging confirmed the returned candidates and was removed.
  No new IDE ERROR records appeared. The isolated IDE was closed afterward.

Evidence: `build/logs/repl-completion-*`, `build/reports/repl-completion-native/`,
`build/reports/repl-completion-platform/`, `build/reports/repl-completion-ui/`,
and native `build/test-work/dap-protocol/session-4033524401562006198/`.
Archive: `build/distributions/intellij-factorio-0.6.1-dev.zip`.

Final ZIP SHA-256: `7d9f743c192eb5e488f907823c2010560c55879973e183691213c48144de0b16`. Archive metadata reports `0.6.1-dev`;
the packaged completion classes contain no temporary diagnostic logging.

## Optional debugger address hiding, 0.6.2-dev (2026-10-09)

Added the project setting **Factorio Development Environment → Debugger → Hide
memory addresses in debugger values**, default off. It is staged until Apply and
persisted in project workspace settings. Changes affect newly rendered values,
including after stepping or re-evaluating; existing tree nodes are not forcibly
refreshed by the Settings dialog.

`FactorioDebugVariables` uses LSP4IJ's public variable-presentation hook for
Variables, watches, debug hovers and the Lua REPL. The same formatter supplies
REPL completion previews. Native reference suffixes such as `[table *0x1234]`,
`[C function *0x1234]` and `[Lua helper.lua:5 *0x1234]` are shortened while retaining
the type and function location. Native virtual `[address]` rows are omitted from
expanded tables. An FDE wrapper filters `variables` responses after protocol
logging, returning a new response without mutating the original. This applies to
all debugger trees and leaves other requests delegated to the original server.
Quoted string keys/values and values typed as strings are preserved, as are
ordinary hex numbers, variable names and unfamiliar formats. The underlying DAP
objects, expansion references, expressions and raw trace messages are unchanged.
No dependency pins or upstream sources changed.

Validation:

- `test buildPlugin` passed: 59 tests passed, one optional native Factorio test
  skipped. New tests cover native table/function previews, escaped quotes,
  literal strings, truncated/unrecognized values, virtual address identification,
  toggling and unchanged protocol data. Response-filter tests also cover empty
  tables, ordinary/virtual string fields named `[address]`, preserved child
  references, unchanged request arguments, other requests and error propagation.
- Eight IntelliJ platform tests passed: five REPL tests and three UI tests.
  The new enabled-setting case verifies actual REPL/completion presentation,
  nested expansion with address rows absent at both levels and original address
  rows remaining in the raw JSONL log. Existing cases verify address rows remain
  visible when hiding is disabled. The settings test verifies Apply/Reset
  behavior and XML persistence. The rendered settings page was inspected.
- The archive reports version `0.6.2-dev` and includes the formatter class.
  No agent-run live game/UI session was run for this presentation-only feature.
  The user confirmed the refined behavior in their IDE on 2026-10-10.

Evidence: `build/logs/debug-values-unit.log`,
`build/logs/debug-values-platform.log`, `build/reports/debug-values-unit/`,
`build/reports/debug-values-platform/`, and `build/reports/ui/settings.png`.
The final row-suppression refinement is verified in
`build/logs/debug-address-rows-unit.log`,
`build/logs/debug-address-rows-platform.log`, and
`build/reports/debug-address-rows-{unit,platform}/`.
Archive: `build/distributions/intellij-factorio-0.6.2-dev.zip`.
SHA-256: `86af354fcc0dbd086cc35ace3a85bac8fffa08b7d15b20c6ca492cbd4112ae2f`.

## Analyzer 0.30.0 integration, 0.7.0-dev (2026-10-12)

FDE now pins analyzer `78c3ea62b1b3ace4e011310dd66fa1179ffc45fb`, packaged in
EmmyLua2 `0.30.0-133-IDEA262-patched-modules`. The internal analyzer branch was
rebased onto upstream main `1c8589bb` and the squashed module-resolution PR
commit `ef3cf3c8`, which has been pushed to the user's fork. Independent patch
branches and backups remain available; internal compatibility fixes are not
part of PR #1266.

The upstream semantic-engine rewrite required porting the existing diagnostic,
navigation, metatable, asymmetric-field and dictionary-index patches. Integration
tests also identified lost inline API members/overloads, event-type union matching,
imported factory signatures and return-type hover rendering. Internal fixes retain
Factorio event inference, `This, Framework = require('lib.init')()` typing and
navigation, and API calls with aliased parameters such as `uint32|string`.

This release updates dependency pins and package versions; no FDE Java behavior
changed. LSP4IJ and FMTK remain on their existing pins. Install both:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-133-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.0-dev.zip`

The rebuilt patched analyzer is macOS arm64 only. Other binaries in the EmmyLua2
archive remain upstream 0.25.1. The regular IDE and original mods were not changed.

Validation:

- All 2,455 analyzer workspace tests passed with all features, including the
  upstream slow test. Workspace Clippy (all targets/features, warnings denied)
  and rustfmt passed. All 21 internal commits above upstream main have verified
  signatures.
- All 22 EmmyLua2 plugin tests passed. FDE's 59 unit tests passed; one optional
  native game test was skipped.
- All nine IntelliJ platform tests passed with real language-server processes.
  They cover formatting/routing, EDT lifecycle, independent Lua/locale services,
  unsaved dependencies, native module config/VFS reload, generated API and built-in
  mod imports, asymmetric attributes, copied real-mod navigation/storage isolation,
  and the Factorio Lua language level.
- Real LSP probes passed runtime/prototype/event completion, API hover, module-local
  and cross-mod imports, dependency edits, locale close/reopen and file watchers,
  changelog symbols, and cross-file diagnostic refresh. All 17 asymmetric
  attributes in the installed Factorio 2.1.21 API passed read/write checks.
- Packaging verified versions, analyzer source pin and binary hash, and Unix
  executable permissions after ZIP extraction. No interactive IDE/game test or
  Plugin Verifier run was performed for this upgrade.

Evidence: `build/logs/analyzer-030-{plugin-build,platform-final,language-services-verified,module-services-verified,asymmetric-api-verified}.log`,
`build/reports/analyzer-030-{unit-tests,platform-final}/`, EmmyLua2's
`build/logs/analyzer-030-{build133,plugin-tests}.log`, and the analyzer's
`build/logs/internal-rebase-{workspace-final,clippy-final,refresh-protocol-final}.log`.
Earlier platform runs recorded the regressions fixed above; the final run passed.

ZIP SHA-256:

- EmmyLua2: `fa0f8a8fcdb8fbdce1ab7a96b6a4652ca7e7e71e6e23670c88918bd1625eb6e0`.
- FDE: `437603e5f88914e1788ac5b55513c59b557490bcb85ac5fa355909dd77d39c5d`.

## Merged upstream module resolution, 0.7.1-dev (2026-10-12)

FDE pins analyzer `f6e67847612be9ae8822e7fad0e865849a78510c`, packaged in EmmyLua2
`0.30.0-134-IDEA262-patched-modules`. The internal branch is rebased onto
upstream main `dbb68f47`, which includes our merged PR #1266 and the newer
callable-table and tuple/dictionary compatibility fixes. The remaining local
patches are preserved. The only rebase conflict combined upstream member
initializers with our standalone-call metatable indexing; no additional
compatibility code was needed.

This release updates the analyzer pin and package versions. LSP4IJ and FMTK
pins are unchanged. The patched analyzer is rebuilt for macOS arm64; other
bundled platforms remain upstream 0.25.1. Install both new archives:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-134-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.1-dev.zip`

Rust validation passed all 2,471 workspace tests with all features, rustfmt and
workspace Clippy with warnings denied. All 22 EmmyLua2 plugin tests passed.

FDE validation passed 59 unit tests (one optional native-game test skipped) and
all nine IntelliJ platform tests. These cover per-module routing/formatting,
EDT registry lifecycle, independent Lua/locale services and removal, unsaved
dependency edits, native module configuration/VFS reload, generated API/built-in
imports, asymmetric fields, copied real-mod navigation/storage and Lua version.
Real protocol tests also passed runtime/prototype/event completion, API hover,
local/cross-mod imports, locale file lifecycle/changelog symbols, cross-file
diagnostic refresh and all 17 asymmetric Factorio 2.1.21 attributes.

Packaging verified descriptor versions, analyzer source pin and binary hash,
and Unix executable permissions after extraction. No interactive IDE/game test
or Plugin Verifier run was performed. The regular IDE and original mods were
not modified.

Evidence: `build/logs/merged-module-{plugin-build,platform,language-services,module-services,asymmetric-api}.log`,
`build/reports/merged-module-{unit,platform}/`, EmmyLua2's
`build/logs/merged-module-{build134,plugin-tests}.log`, and analyzer
`build/logs/merged-module-{workspace,clippy,refresh-protocol}.log`.

ZIP SHA-256:

- EmmyLua2: `b5ca4464946776de98ddaad05e24ce8292e1aed0a123ed05c3ec0ebe4488a3af`.
- FDE: `4d8bd0346c472982dfbc7959c926135d0bed010c5eed638a92dbda6fa6d23b3c`.

## Diagnostic-refresh review integration, 0.7.2-dev (2026-10-12)

FDE pins analyzer `f5349db8ee7c970d654720fcb8b64b0736bc788b`, packaged in EmmyLua2
`0.30.0-135-IDEA262-patched-modules`. Signed merge `49a9ed3f` integrates the
reviewed PR #1283 follow-up `1c47a240` into `work/intellij-modules`; its change is
exactly the reviewed ten-file patch. The upstream baseline and other internal
patches are unchanged. The contribution branch remains separate.

The follow-up stops pending diagnostic refreshes before shutdown acknowledgement
and on context close, prevents queued updates from scheduling after shutdown,
and uses weak client references in timer tasks. Tracked removals on close,
rename and configuration reload also use the capability-gated scheduler.

This release updates dependency pins and package metadata; FDE Java behavior,
LSP4IJ and FMTK pins are unchanged. Install both new archives:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-135-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.2-dev.zip`

The rebuilt patched analyzer is macOS arm64 only; other bundled platforms remain
upstream 0.25.1. The regular IDE and original mods were not changed.

All 2,473 analyzer workspace tests with all features, rustfmt and workspace
Clippy (warnings denied) passed. All 22 EmmyLua2 tests passed on retry. The first
run encountered an existing LSP4IJ `LanguageServerWrapper.isActive()` null
`launcherFuture` startup race; the failing report is retained in EmmyLua2's
`build/reports/refresh-review-initial/`.

FDE passed 59 unit tests (one optional native-game test skipped). Real protocol
checks passed runtime/prototype/event completion, API hover, local/cross-mod
imports, dependency edits, locale file lifecycle/changelog symbols, and all 17
asymmetric Factorio 2.1.21 attributes. The expanded diagnostic-refresh regression
passed against the packaged binary for edits, close/deletion, watcher events,
rename, configuration reload, capability gating and shutdown. Its bounded
cleanup does not claim to fix general stdio-worker teardown behavior.

All nine IntelliJ platform tests passed with real language-server processes:
module routing/formatting, EDT lifecycle, Lua/locale isolation/removal, unsaved
dependency edits, native module config/VFS reload, generated API/built-in imports,
asymmetric attributes, copied real-mod navigation/storage and Lua language level.
Packaging verified versions, source pins, binary hash and executable permissions.
No interactive IDE/game test or Plugin Verifier run was performed.

Evidence: `build/logs/refresh-review-{plugin-build,platform,language-services,module-services,asymmetric-api}.log`,
`build/reports/refresh-review-{unit,platform}/`, and
`build/logs/refresh-review-packages.json`. Analyzer evidence is in its active
worktree's `build/logs/refresh-review-*`; EmmyLua2 evidence is in its worktree's
`build/logs/refresh-review-{build135,plugin-tests-retry}.log`.

ZIP SHA-256:

- EmmyLua2: `927a0bae786ddfa0a23aca03c27df1ba7aaec4c455ab7cdd0203fa8bc31e6795`.
- FDE: `fda5b401cb98105ba131673a996fc692e9eb9489d20073a96c2d31397e3a9bf7`.

## Named cast expression scope, 0.7.3-dev (2026-10-12)

FDE pins analyzer `8548f5d19da5c965f95886d6103b0cba6dbe5bd1`, packaged in
EmmyLua2 `0.30.0-136-IDEA262-patched-modules`. This includes the named-cast fix
from [draft PR #1285](https://github.com/EmmyLuaLs/emmylua-analyzer-rust/pull/1285),
merged into the analyzer work branch as `51288958`. The cast on an array key no
longer replaces the element type. The standalone patch passed 2,389 Rust workspace
tests and the combined work branch passed 2,475, plus Clippy and rustfmt, during
the preceding implementation task.

The rebuild passed 22 EmmyLua2 tests and 59 FDE unit tests (one optional native-game
test skipped). Eight selected platform tests passed initially; the asymmetric
API test failed only during teardown on an IntelliJ DiscoveryService thread
leak in macOS filesystem discovery. Its isolated retry passed without code or
configuration changes. Both reports are preserved. These nine tests cover real
Lua/FMTK processes, routing, formatting, dependency edits, generated API and
asymmetric fields, copied real-mod navigation/storage and Lua language level.

The packaged analyzer passes the original cast/index/assert LSP reproduction.
Archive descriptors, source pins, binary hashes and Unix executable permissions
were verified. FDE Java code, LSP4IJ and FMTK pins are unchanged. Custom
analyzer patches remain macOS arm64 only. No interactive IDE/game testing,
Plugin Verifier run or everyday IDE installation was performed.

Artifacts:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-136-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.3-dev.zip`

Evidence: `build/logs/named-cast-*`, `build/reports/named-cast-unit/`,
`build/reports/named-cast-platform-initial/`, `build/reports/named-cast-platform-retry/`,
and analyzer `build/investigations/cast-index/packaged136/`.

ZIP SHA-256:

- EmmyLua2: `46f8b212a1fe01c92fdd025a35f1ff47bfa3e36e44fd8a413024c048baebdb55`.
- FDE: `49941eb121ef0bddcd3d0a1310b77947d3a4292f854e21aebbaec88cd4720a90`.

## Named cast review follow-up, 0.7.4-dev (2026-10-12)

FDE pins analyzer `4b1a0c2cef5f358bef03ba356038286cded26f64`, packaged in
EmmyLua2 `0.30.0-137-IDEA262-patched-modules`. Draft PR #1285 now includes signed
follow-up `3b0d6831`, merged internally as `697f751d`. The review adds typed index
operands, debug stack checks and regression coverage for owner/statement casts,
nil/never keys, nested computed keys and recursive dependencies. The original
cast/index/assert behavior is preserved.

Validation passed all 2,392 standalone and 2,478 combined Rust workspace tests,
Clippy with warnings denied, and rustfmt; 22 EmmyLua2 tests and 59 FDE unit tests
passed (one optional native-game test skipped). The packaged LSP reproduction
returns `ltn.FreeTrain?` for the raw lookup and `ltn.FreeTrain` after `assert`.
All nine platform tests passed on the first run, exercising real Lua/FMTK
processes, module routing/formatting, lifecycle/EDT handling, dependency edits,
module configuration reload, generated API and asymmetric fields, copied real-mod
navigation/storage and Lua language level. Evidence is in
`build/logs/cast-review-platform.log`.

Archive versions, source pins, binary hashes and executable permissions were
verified. No product Java/Kotlin implementation, LSP4IJ or FMTK pin changed.
Custom analyzer patches remain macOS arm64 only. No interactive IDE/game test,
Plugin Verifier run or ordinary IDE installation was performed.

Artifacts:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-137-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.4-dev.zip`

Evidence: `build/logs/cast-review-*`, `build/reports/cast-review-{unit,platform}/`,
EmmyLua2 `build/reports/cast-review-plugin-tests/`, analyzer checkout
`build/logs/cast-review-*` and `build/investigations/cast-index/packaged137/`.

ZIP SHA-256:

- EmmyLua2: `2366a953236e1fc28fc0671ce52dd11f25a23fab282b011182ac407057900ea8`.
- FDE: `21fc46d8c5937cc680d76f4e5a1ca7edf857aeeabb7ec7241454f1828c8fb540`.


## Flow-aware union member arguments, 0.7.5-dev (2026-10-12)

FDE pins analyzer `f653fa59ba576db2c2330b41e14b2702ddde62b9`, packaged in
EmmyLua2 `0.30.0-138-IDEA262-patched-modules`. [PR #1286](https://github.com/EmmyLuaLs/emmylua-analyzer-rust/pull/1286)
uses the owner's flow-sensitive type in missing-union-member argument checks,
so casts, guards and assignments remove false nil diagnostics while remaining
missing members and incompatible field types still diagnose. Original `430fe1de`
and review follow-up `272d3096` were merged internally as `b62f2f41` and `3862d97d`.

Combined validation also exposed an interaction with PR #1285 for ambiguous
union members without a unique ID. Its follow-up `4dbecfe5`, merged as `525a6f0f`,
restores an immediate named cast only on its exact static path and resolved root
declaration. It preserves owner/path isolation, projected field types, scope and
reassignment behavior. General ambiguous-member cast persistence after an
intervening statement was already absent and remains outside this correction.
Both upstream contributions remain independent and are ready for review.

All 2,492 combined analyzer workspace tests with all features, workspace/all-target
Clippy with warnings denied and rustfmt passed. The PR #1285 compatibility change
also passed all 2,395 standalone workspace tests. All 22 EmmyLua2 tests and 59 FDE
unit tests passed (one optional native-game test skipped). All nine selected
platform tests passed on the first run, using real Lua/FMTK processes and copied
mod fixtures. They cover routing/formatting, lifecycle/EDT handling, dependency
edits, module configuration reload, generated API and asymmetric fields, copied
real-mod navigation/storage, and Lua language level.

The packaged server was tested with copies of all 37 LogisticTrainNetwork Lua
files. The reported request_processor.lua lines 365/366 have no target parameter
diagnostics. Comparing all diagnostics for that file with build 137 gives 69 to
58: eleven synthetic nil mismatches removed, no added diagnostics. The prior
cast/index probe still returns `ltn.FreeTrain?` for the raw lookup and
`ltn.FreeTrain` after `assert`.

Archive IDs/versions, analyzer pins, binary hashes and Unix executable modes
were verified. Release, prepared and ZIP arm64 server bytes are identical.
FDE Java code, LSP4IJ and FMTK pins are unchanged. Custom analyzer patches
remain macOS arm64 only; other bundled servers are upstream 0.25.1. No ordinary
IDE installation, interactive IDE/game test or Plugin Verifier run was performed.
The original mod files were not changed.

Artifacts:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-138-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.5-dev.zip`

Evidence: `build/logs/union-argument-*`,
`build/reports/union-argument-{unit,platform}/`, EmmyLua2's
`build/reports/union-argument-plugin-tests/`, analyzer worktree
`build/logs/union-argument-*` and main analyzer repository
`build/investigations/union-member-argument/real-mod-packaged138/` and
`build/investigations/cast-index/packaged138/`. The real-mod diagnostic comparison
is `real-mod-packaged138/diagnostic-diff.json`; the package audit is
`build/logs/union-argument-packages.json`.

ZIP SHA-256:

- EmmyLua2: `b53caf8025cdae10f84067fccffc83172fbffb1de751c146c0d07b2849cb35ae`.
- FDE: `17e3743cd09d2fdd0839adddf9088f474647983b76aff3530a1fc730f82b117b`.

Arm64 analyzer SHA-256: `21e0c03fca8997fa2a195e16599296283d27a02374e2d5aba8ccc5750269c6dc`.

## Table rendering and inline assertions, 0.7.6-dev (2026-10-13)

The analyzer pin is `8b32942e911f4ed49351f8383b41d09aa140d557` on
`work/intellij-modules`. Two independent upstream fixes address the
LogisticTrainNetwork table annotation reports:

- [PR #1289](https://github.com/EmmyLuaLs/emmylua-analyzer-rust/pull/1289)
  preserves explicit generic arguments in rendering. Built-in `table` declarations
  have no declared generic parameters; the renderer previously dropped their
  supplied key/value types and displayed `table<>`.
- [PR #1290](https://github.com/EmmyLuaLs/emmylua-analyzer-rust/pull/1290)
  confines inline `@as` assertions to their attached expression. A constructor's
  `@as ltn.FreeTrain` no longer casts its individual fields or unrelated later reads.

Both branches start at upstream main `cb05b0c0`, were submitted as drafts, and
received review follow-ups before integration. Signed backports `71c30d1c`,
`6c341ed2`, `f5ee2ad1`, and `18ea33d9` preserve our existing Arc baseline without
importing unrelated upstream changes. Work-only commit `581ba186` applies the
same expression-local rule to our directional-field read walker and adds a
compatibility regression. Both PRs have 15 successful CI checks and the expected
skipped release job; no additional feedback appeared at the final check.

All 2,510 combined Rust workspace tests passed with all features, plus
workspace/all-target Clippy with warnings denied and rustfmt. All 22 EmmyLua2
tests, 59 FDE unit tests (one optional native-game skip), and nine selected
IntelliJ platform tests passed. No platform retry was needed. Platform coverage
includes real Lua/FMTK processes, per-module routing/formatting, lifecycle/EDT,
dependency edits, configuration reload, generated API/asymmetric fields, copied
real-mod navigation/storage and Lua language level.

The packaged server was tested with copies of all 37 LogisticTrainNetwork Lua
files. Hover now displays `table<integer,ltn.FreeTrain>` and the constructor
fields retain LuaTrain, LuaSurface and integer types. File diagnostics decreased
from 57 to 53: four false constructor-field warnings removed, with no new warning
locations. An existing LocalisedString/boolean warning at line 889 now names the
literal string instead of the enclosing assertion type. The earlier line 365/366
warnings remain absent, and every cast/index probe case matches packaged build
138, including FreeTrain? lookup and FreeTrain after assert. The standalone
minimal constructor probe also passes with and without the inline assertion.

Archive IDs/versions, analyzer pins, hashes and Unix 0755 executable modes were
verified. The release, prepared and ZIP arm64 server bytes match. Only macOS arm64
carries the custom analyzer patches; other bundled servers remain upstream
0.25.1. LSP4IJ/FMTK pins are unchanged. No ordinary IDE installation,
interactive IDE/game test or Plugin Verifier run was performed. Original mods
were not changed. Internal branches remain local; only PR branches were pushed.

Evidence: `build/logs/table-annotations-*`, including `packages.json` and
`packaged-probes.json` with that prefix; `build/reports/table-annotations-{unit,platform}/`;
EmmyLua2 `build/reports/table-annotations-plugin-tests/`; analyzer work
`build/logs/table-annotations-*`; main analyzer
`build/investigations/table-annotations/{packaged139,real-mod-packaged139}/`
(including `diagnostic-diff.json`), `build/investigations/cast-index/packaged139/`
and `build/investigations/union-member-argument/real-mod-packaged139/`.

Artifacts:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-139-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.6-dev.zip`

ZIP SHA-256:

- EmmyLua2: `d1021bdd5068aab43bd5349cf8138b8c1a7f1e6e115dbd99787ffa14aadd13bf`.
- FDE: `cebe773a4f01dee4faba385a085e587972bdb3a3d79fcaa9df72016805d0d63c`.

Arm64 analyzer SHA-256: `d9a1a4a2f0c118bd6e3e50ac21d24e20aa1f3f0568c570f1e54d1fd132fed867`.

## Dictionary constructors and enum tables, 0.7.7-dev (2026-10-13)

Analyzer pin `5a064469ebcbfdd7faca3bfcbd24ee4ba716ebb8` retains the previous
work branch and adds two independent diagnostic fixes based on upstream main
`cb05b0c0`. Both failures originate in the upstream semantic rewrite, not our
local patches. Neither branch was pushed and no PR was created, at the user's
request; future PR descriptions are saved in each checkout's ignored
`build/PR_DESCRIPTION.md`.

- `fix/dictionary-constructor-fields`, signed `cdf32d10`: the field checker
  treated `table<K,V>` as the standard library table class's closed record
  surface. A narrow guard matches the existing assignment checker's treatment
  of dictionaries. Class missing/extra field checks remain enabled. This does
  not add dictionary key/value validation.
- `fix/cross-file-enum-members`, signed `7727a58f`: the checker looked for an enum
  runtime declaration in the current file and checked its enum type rather than
  its constructor's fields. It now uses the owning file and runtime table surface.
  Enum-typed values and missing fields remain errors, including in conditions.

Signed backports `5c39ca41` and `14ac6b9e` applied cleanly to the existing work
branch; no compatibility glue or unrelated upstream changes were needed.
Standalone checker/type-check suites passed 639 and 638 tests, respectively,
with Clippy and formatting checks. The new positive regressions fail before
fixing. All 2,515 combined workspace tests with all features, workspace/all-target
Clippy with warnings denied, and rustfmt passed.

All 22 EmmyLua2 tests, 59 FDE unit tests (one optional native-game test skipped),
and nine selected IntelliJ platform tests passed on the first run. Platform tests
exercise real Lua/FMTK processes, routing/formatting, lifecycle/EDT, dependency
and configuration updates, generated APIs/asymmetric fields, copied real-mod
navigation/storage and Lua language level.

The packaged server was tested against copies of all 37 LogisticTrainNetwork
Lua files. Comparing build 139 with 140 gives constants.lua 17→0 diagnostics,
request_processor.lua 53→46, and cache.lua 21→8. No diagnostics were added. All
reported dictionary constructor and DISTANCE_RESULT member warnings disappeared.
Original mod files and the ordinary IDE profile were not changed.

Archive IDs/versions, pins, hashes and Unix 0755 executable permissions were
verified. Release, prepared and archived arm64 server binaries are identical.
Custom analyzer changes remain macOS arm64 only; other bundled servers remain
upstream 0.25.1. LSP4IJ/FMTK pins are unchanged. No interactive IDE/game test
or Plugin Verifier run was performed. All branches remain local for this task.

Evidence: plugin repositories `build/logs/constructor-enum-*`,
`build/reports/constructor-enum-{unit,platform,plugin-tests}/` as applicable;
analyzer work `build/logs/constructor-enum-*`; standalone checkout `build/logs/`;
main analyzer `build/investigations/constructor-enum/{packaged139,packaged140}/`
(including `packaged140/diagnostic-diff.json`). Archive audit is FDE
`build/logs/constructor-enum-packages.json`.

Artifacts:

- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-140-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.7-dev.zip`

ZIP SHA-256:

- EmmyLua2: `8bd8744807452933a16b190b788aba9e49fca2dccd3aca5be4f338c0d16c7257`.
- FDE: `4929d27ccc8d9a76d04806a1edfb677405128af3cb7fb67fce7fc240f1f382dc`.

Arm64 analyzer SHA-256: `7256ebb3e2de790a227cbd4af0ea89197ffd76e6214ef92d81b9b6618f249f7e`.

## Computed-index assignment flow, 0.7.8-dev (2026-10-13)

The analyzer pin is `c29ce116c7eebeb46a54b0f1b42d862b8af3271c` on
`work/intellij-modules`. This release narrows reads such as `groups[key]` after
`groups[key] = groups[key] or {...}`. It preserves the declared element type while
removing nil when the same local table/key definitely received a nonnil value.
Key/table reassignment, alias-capable writes, calls, control-flow joins, loop and
closure boundaries conservatively stop the new trace. Nominal classes retain
their existing read/write semantics.

The independent local branch is `fix/computed-index-assignment-flow`, signed
`9fdb3dde`, on current upstream main `cb05b0c0`; signed work backport `3ee94cbc`.
Its reproduction uses upstream's strict array indexing and does not depend on
the pending strict dictionary-index feature. Work-only integration tests verify
all combinations of strict.tableIndex and strict.arrayIndex, precise element
type and retained unsafe-lookup warnings. No new branch or PR was pushed.

This build also includes the reviewed follow-ups to dictionary constructors
(PR1291, work `e538efd3`) and cross-file enum tables (PR1292, work `6ad16119`).
Existing module, metatable, read/write, optional-key, cast and type-display fixes
remain. FMTK and LSP4IJ dependencies are unchanged.

Validation completed:
- Standalone upstream workspace: 2,407 tests, all features; workspace/all-target
  Clippy with warnings denied and rustfmt pass.
- Combined work workspace: 2,526 tests, all features; the same Clippy/fmt checks.
- EmmyLua2: 22 tests; FDE: 59 unit tests passed, one optional native-game skip.
- Packaged server protocol replay uses identical copies of all 37 Lua files from
  LogisticTrainNetwork. Only the reported line432 NeedCheckNil disappears:
  request_processor.lua 46→45, constants.lua 0→0, cache.lua 8→8. No diagnostics
  added in the three checked files. Original mod sources were not modified.
- Archive audit verifies plugin IDs/versions, source pin, matching release/
  prepared/ZIP server bytes and Unix0755 executable modes.

IntelliJ platform verification: all 9 selected tests passed (8 PerModServersTest
and 1 FactorioLuaLanguageLevelTest).
No interactive IDE/game test or Plugin Verifier run. The custom analyzer remains
macOS arm64 only; other bundled server binaries remain upstream0.25.1.

Evidence:
- Analyzer `build/checkouts/computed-index-flow/build/logs/{workspace-tests,clippy,fmt}.log`.
- Work analyzer `build/logs/computed-index-{workspace-tests,clippy,fmt,integration}.log`.
- Main analyzer `build/investigations/computed-index-flow/{packaged140,packaged141}/`,
  including `packaged141/diagnostic-diff.json`.
- Plugin worktree `build/logs/computed-index-*` and saved
  `build/reports/computed-index-*` XML/HTML reports.
- FDE `build/logs/computed-index-packages.json` archive audit.

Install both archives from their usual directories, then restart IntelliJ:
- `upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-141-IDEA262-patched-modules.zip`
- `intellij-factorio/build/distributions/intellij-factorio-0.7.8-dev.zip`

## Analyzer-only update: unbound-table field diagnostics (2026-10-13)

FDE remains **0.7.8-dev**. Its existing ZIP is unchanged; this update advances
only the development analyzer pin and the tested EmmyLua2 dependency to build
142. Install the new EmmyLua2 ZIP and restart IntelliJ; an FDE reinstall is not
needed. FDE starts the server supplied by EmmyLua2; its analyzer lock is a
build/test reproducibility check, not a runtime version requirement.

The new development pin is `6666fb8402124e510642a5dec3ad40f88e014bc8`.
Standalone local-only `fix/unbound-table-field-diagnostics` (`fb18e8d6` on
upstream/main `cb05b0c0`) is integrated via signed backport `3cbe6449`.
The checker used to bind any unannotated table to the nearest preceding or
same-named class/enum. It now uses the declaration's actual doc-comment owner.
This removes false UndefinedField on `seen_train[train.id] = true`; `train.id`
already retained its uint32 type. Actual class/enum constraints remain checked.
The fix is independent of strict dictionary indexing. No branch or PR was pushed.

Validation:
- Standalone analyzer: 2,405 all-feature workspace tests; combined work: 2,529.
  Both pass workspace/all-target/all-feature Clippy (-D warnings) and rustfmt.
- EmmyLua2: 22 client tests; FDE: 59 unit tests passed, one optional native-game
  test skipped; all 9 selected IntelliJ platform tests passed (8 PerModServersTest
  and 1 FactorioLuaLanguageLevelTest).
- Packaged-server LSP replay uses identical copies of all 37 LTN Lua files.
  request_processor.lua diagnostics drop 45→40, removing false UndefinedField at
  475/482/490 and the same unbound-table issue at 926/927. constants.lua stays 0
  and cache.lua stays 8. No added diagnostics; all six train.id hovers stay uint32.
  Original mod sources were not modified.
- Package audit verifies the version, pin, release/prepared/archive byte identity
  and Unix0755 server mode. The FDE ZIP's hash and mtime remain unchanged.

Evidence: analyzer `build/investigations/unbound-table-fields/` (including
packaged142/diagnostic-diff.json), both analyzer checkouts' `build/logs/unbound-*`,
Emmy worktree `build/logs/unbound-*` and `build/reports/unbound-routing`, and FDE
`build/logs/unbound-*`, `build/reports/unbound-{unit,platform}`. Archive verification
is in `build/logs/unbound-table-package.json`.

Artifact:
`upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-142-IDEA262-patched-modules.zip`

- Emmy ZIP SHA-256: `519f7bf56d05ba17867e476490feee650627ce39e6832cbee9aa6bdf103d851f`.
- Analyzer SHA-256: `bbc0ddfa4a7619886de31407c60323dec3ca5e53b16080a3169f9fc25c95d3b7`.
- Unchanged FDE ZIP SHA-256: `97f14b6051ebd3ef1565b6b085863a1579b7002abe932c0a054790978127f90b`.

No interactive IDE/game test or Plugin Verifier run. The custom server remains
macOS arm64 only; the other bundled binaries remain upstream 0.25.1. FMTK and
LSP4IJ are unchanged.


## Analyzer-only update: nominal enum member compatibility (2026-10-13)

FDE remains **0.7.8-dev** with its existing ZIP unchanged. Only the development
analyzer pin and integration evidence advance; install EmmyLua2 build 143 and
restart IntelliJ. The analyzer lock is a build/test reproducibility check, not a
runtime requirement: FDE uses the server supplied by the installed EmmyLua2.

The new pin is `d750819c0f7d37e25e038c38c6542c95fbc4f41f`. Local standalone
`fix/nominal-enum-member-compatibility` (`c6446351`, upstream/main `cb05b0c0`)
is integrated by signed backport `dd161a18`. No push or PR was made.

The analyzer preserves Factorio's precise member classes such as
`defines.rail_direction.front`, while accepting them for parameters of the
containing enum `defines.rail_direction`. The upstream rewrite omitted this
compatibility; our existing inline member-type preservation exposes it in direct
API calls. Explicitly typed members and predeclared class-valued enums also
reproduce the bug on plain upstream. The fix retains unrelated-class, other-enum,
nil, private-class and recursive-member rejections. It does not depend on strict
dictionary indexing. Existing local analyzer fixes remain integrated.

Validation:
- Standalone analyzer: 2,409 workspace/all-feature tests; combined work: 2,536.
  Both pass workspace/all-target/all-feature Clippy (-D warnings) and rustfmt.
- EmmyLua2: 22 client tests; FDE: 59 unit tests passed, one optional native-game
  test skipped.
- All 9 selected IntelliJ platform tests pass: 8 PerModServersTest cases and
  1 FactorioLuaLanguageLevelTest case.
- Packaged-server replay on identical copies of all 37 LTN Lua files removes
  exactly four ParamTypeMismatch warnings at request_processor.lua:479/487/513/516
  (41→37 diagnostics). cache.lua stays at 8 and constants.lua at 0. No added
  diagnostics; all six front/back hovers preserve their precise class types.
  Original mod sources were not modified.
- Package audit verifies IDs, versions, source pin, release/prepared/archive
  binary identity and Unix0755 permissions. FDE ZIP SHA-256 and mtime are unchanged.

Evidence: analyzer checkout `build/checkouts/nominal-enum-members/build/investigation/`
contains before/after results and packaged143-real/diagnostic-diff.json; its
`build/logs/standalone-final-*` and the work checkout's `build/logs/rail-enum-*`
contain Rust checks. Emmy and FDE logs/reports are in their respective
`build/logs/rail-enum-*` and `build/reports/rail-enum-*`; FDE's
`build/logs/rail-enum-package.json` records archive checks.

Artifact:
`upstream/Intellij-EmmyLua2/build/distributions/IntelliJ-EmmyLua2-0.30.0-143-IDEA262-patched-modules.zip`

- Emmy ZIP SHA-256: `2950e3bbd69c24995057296ab636e2e2316818b0fe3025fa9e846f19aa207cbd`.
- Analyzer SHA-256: `f902e64cb59748b2da5aa4f8f263e8ba7420c1268ff56ed0800821dbb929f640`.
- Unchanged FDE ZIP SHA-256: `97f14b6051ebd3ef1565b6b085863a1579b7002abe932c0a054790978127f90b`.

No interactive IDE/game test or Plugin Verifier run. The custom analyzer remains
macOS arm64 only; other bundled binaries remain upstream 0.25.1. FMTK and
LSP4IJ dependencies are unchanged.

# Analyzer-only update: callback return compatibility — 2026-10-13

FDE remains **0.7.8-dev**. Only the development analyzer pin moves to
`f09c538f04fef94371780cf8917f4474f855d5ae`; install EmmyLua2 **0.30.0-144-IDEA262-patched-modules**.
FDE launches that installed server, so no FDE rebuild or reinstall is needed.
Existing FDE ZIP hash and modification time were verified unchanged.

The upstream-independent fix13cef7ff handles callback return aliases/unions and
repeated tuple tails, clearing the false msg_func warning at LTN
request_processor.lua502. Work backport4acdc110 and upstream tuple prerequisite
backport3fde3155 are signed and integrated. All2,408 standalone/2,544 combined
Rust tests, Clippy and formatting pass. Emmy22 tests and FDE59unit tests pass
(one optional native-game skip). All9 platform compatibility checks pass: the initial run omitted -PrealMods;
its single fixture-precondition failure passes on the corrected rerun. Initial
and retry reports plus the aggregate result are retained.

On identical copies of37LTN Lua files, packaged144 removes all8msg_func warnings
and introduces no diagnostics or sampled-hover changes in the four checked files:
request_processor37->29, cache8->8, constants0->0, tools31->31. Original mods and
ordinary IDE profile were untouched. Package pin/hash/0755 checks pass.

Evidence: build/logs/callback-return-{unit,platform}.log,
build/logs/callback-return-package.json, build/reports/callback-return-*;
analyzer build/investigations/callback-return/packaged144-real/diagnostic-diff.json.
No interactive IDE/game test or Plugin Verifier run. Custom analyzer changes
remain macOSarm64 only. No push/PR for this new fix.

## Analyzer-only update: LTN length, alias, guard and constructor fixes (2026-10-13)

FDE remains **0.7.8-dev**. Only the development analyzer pin moves to
`f93fb93873e7dcda3f23335c12c7f44709718af6`; install EmmyLua2
**0.30.0-145-IDEA262-patched-modules** and restart IntelliJ. FDE's existing ZIP
SHA-256 and mtime are unchanged; no FDE rebuild or reinstall is needed.

Seven signed local analyzer fix branches address all four reported locations:
length inference (including inferred members), alias argument compatibility and
condition narrowing, computed dictionary guards, and union/inline-cast constructor
checking with numeric-index class compatibility. Branches, dependencies and
standalone commits are recorded in the analyzer's current development handoff
and EmmyLua2 PATCHED_BUILD.md. No PR or push was made for this batch.

All 2,583 combined Rust tests, Clippy and formatting pass. EmmyLua2 passes 22
client tests. FDE passes 59 unit tests (one optional native-game test skipped)
and all 9 selected IntelliJ platform tests with the final prepared server.
Archive pin, binary identity and Unix0755 checks pass. Preserved evidence is in
build/logs/ltn-batch-* and build/reports/ltn-batch-*; package verification is
build/logs/ltn-batch-package.json.

The final packaged server replays the same 37 saved LTN Lua files: reported sites
are clear, request_processor diagnostics fall 29→9, overall diagnostics 1,836→962.
Remaining issues include pre-existing overload noise, broader SignalIDType indexing,
nullable uncast LocalisedString elements, and a pre-existing string.find
truthiness bug newly exposed for alias arguments. Detailed before/after evidence
and follow-up scope are recorded in EmmyLua2 PATCHED_BUILD.md and analyzer
build/investigations/ltn-batch-20261013. Original mod files were not modified.

No interactive IDE/game or Plugin Verifier test was run. The custom analyzer
remains macOS arm64 only. No FMTK or LSP4IJ changes.

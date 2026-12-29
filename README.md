# Factorio Development Environment (FDE)

Factorio mod development for IntelliJ IDEA, implemented in Java under
`de.softwareforge.factorio`. Release 1.2.0 supports IntelliJ IDEA 2026.2 and
2026.3 on macOS with Apple silicon. [Release notes and downloads](https://github.com/hgschmie/intellij-factorio/releases/tag/v1.2.0).

The bundled Factorio Modding Tool Kit (FMTK) describes the geometry and colors the
game returns and the coordinate and color forms it accepts. It also distinguishes
reads from writes for GUI styles, research queues and tile filters.

Version 0.9.7-dev restored Factorio's changelog duplicate-line restrictions and retained
the refreshed language services and project-scoped editor cache updates from 0.9.6-dev.

Portal confirmations now describe the selected operation. Synchronizing details
shows its metadata and image inputs; ZIP upload and full publishing each have
their own confirmation. See [mod release actions](#mod-release-actions).

Generated direction and transport-line enums now retain their integer contracts.
Together with the matching EmmyLua2 update, this supports computed transport-line
indices and direction arithmetic while preserving invalid-argument diagnostics.
Opening a project after the upgrade generates a fresh managed API automatically.
See [numeric enums and flow validation](docs/DOLLIES_FLOW_ENUMS_2026-10-23.md).

Changelog validation follows Factorio's physical-line duplicate rule. Repeating
an identical continuation line within one version and category is an error,
including credits or links under different entries. The earlier complete-entry
exception has been reverted. See [changelog compatibility](docs/CHANGELOG_DUPLICATES_2026-10-21.md).

Stopping a launch now prevents a delayed launch response from starting profiling
during shutdown. This release retains the pre-profiler shutdown timing. Ending a game session
does not request or wait for a profile save. Choose **Stop Lua Profiling** and
wait for the saved snapshot before using IntelliJ Stop or quitting Factorio.

Lua profiling now uses Factorio's native recorder and IntelliJ's **Profiler**
window, with Flame Graph, Call Tree, Method List, caller/callee exploration and
Lua source navigation. Choose **Profile with Factorio Lua** from the standard
Profile menu to launch with recording enabled. For manual capture intervals, use
**Start Lua Profiling** and **Stop Lua Profiling** in the Debug toolbar, or
**Tools → Factorio**. Saved recordings can be reopened with
**Open Factorio Profile…**, which preselects the recording folder and remembers
it per project. Large recordings are streamed without a timing-entry
limit. Explicitly choose **Stop Lua Profiling** and wait for the saved snapshot
before ending the game session; native Factorio currently discards an active
recorder during in-game Quit.
IDE-started recordings exclude profiler hook timings automatically.
Flame graph colors now follow mod and source-file identity, with separate
native, hook, runtime and unattributed-time colors in light and dark themes.
Profiles open in **Lua execution** view, using the recorded calls as the timing
total so time outside Lua does not squeeze the graph. Choose **Including
unattributed time** in the Profiler's **Show** selector to see the entire
recording. The choice applies to Flame Graph, Call Tree and Method List.
Use **Modules: All** above the views to select one or several modules. The filter
includes their library/native callees, trims unrelated paths and recalculates
totals. Existing recordings can be filtered without capturing again.
See [profiling](docs/PROFILING.md).

The Factorio Problems tab now shows separate information and hint counts in its
module and total summaries. Select **Information** or **Hints** to inspect those
diagnostics; **All severities** includes them alongside errors and warnings.
With EmmyLua2 build168, the captured LTN audit drops from 105 to 89 diagnostics.
See [the flow fixes and remaining-problem triage](docs/LTN_FLOW_TRIAGE_2026-10-15.md).

LocalisedString now follows Factorio's documented recursive array types, including
runtime nil. Typed LocalisedString[] values can be passed, returned and cast to
LocalisedString with EmmyLua2 build167. The first array element still needs to be
the localisation key when Factorio interprets the value. This was introduced in
FDE 0.8.6-dev with EmmyLua2 build168. See
[LocalisedString types](docs/LOCALISED_STRING.md) for details.

Known remote-interface calls also preserve their declared single, multiple or
variadic return values, as introduced in FDE 0.8.4-dev. See
[remote-call return types](docs/REMOTE_CALL_RETURNS.md).

Module headings in **Problems → Factorio** now show problem, error, warning, information and hint
counts, reflecting the active filters. This release also includes the 0.8.2-dev
Start services fix: FDE tracks only feature objects attached to a real server,
excluding unattached preview objects created by LSP4IJ's settings UI.

**Problems → Factorio** starts services for all configured modules in the
background and keeps them running for the project session, including modules
without open files. Start services reuses running servers. The tab uses received
diagnostics and preserves module/severity/text filters and navigation.
See [Factorio Problems](docs/PROBLEMS.md) for reporting coverage.

Use FDE `1.2.0` with EmmyLua2 `0.30.0-240` and LSP4IJ
`0.31.0`. In Factorio mod sources, FDE suppresses the standalone EmmyLua
breakpoint choice. Existing breakpoints and other DAP choices remain available.
LuaLS is not supported.

FDE uses [Factorio Modding Tool Kit (FMTK)](https://github.com/justarandomgeek/vscode-factoriomod-debug)
under the hood for API definitions, locale and changelog language services, and
mod packaging and publishing. FMTK retains its own CLI name and configuration
format. FDE is the IntelliJ integration. The Factorio logo is by Wube Software.

## Build

For the six-platform analyzer, paired plugin ZIPs, checksums and GitHub release,
see [Package and release FDE](docs/BUILD_AND_RELEASE.md).

Changes to installation, supported IDEs or platforms, and mod-author workflows
also affect the public FDE guides. For a development build, record which guides
need updating in the release handoff. For a public release, update the guides
and downloads in the sibling `site/` checkout. See the
[site maintenance guide](https://github.com/hgschmie/factorio-fde.github.io/blob/main/README.md).

Use Gradle directly with JDK 25 on `JAVA_HOME` (or selected as your Gradle JVM):

```sh
./gradlew help
./gradlew clean
./gradlew test buildPlugin
./gradlew -PplatformTests -PrealMods=/path/to/mods test
./gradlew verifyPlugin
```

Gradle owns the FMTK source-pin check, locked `npm ci`, CLI/server compilation,
third-party notices and bundling. Node/npm must be on `PATH`; `-PnpmExecutable`
selects another npm executable. Dependency installation and FMTK compilation
are incremental. Ordinary unit tests do not build FMTK; platform tests and
plugin packaging do. `clean` removes this repository's build outputs, leaving
shared caches, external checkouts and their build outputs intact.

The IDE SDK and plugin dependencies are prepared separately. Gradle defaults to
`~/Applications/IntelliJ IDEA.app` (then `/Applications/IntelliJ IDEA.app`),
`../dev/plugins/lsp4ij` and
`../upstream/Intellij-EmmyLua2/build/prepared/IntelliJ-EmmyLua2`.
Override these with `-PideaPath`, `-Plsp4ijPath` and `-PemmyPath`.
`FMTK_IDEA_PATH` is also supported. To build the distribution for both IDE
versions, set `-PideaPath` to the IntelliJ IDEA 2026.2 SDK.
`./gradlew verifyIdeDependencies` checks
the prepared LSP4IJ release pin, the analyzer revision and the EmmyLua routing hook.

To prepare those dependencies, use `bash scripts/build-lsp4ij.sh` and the
EmmyLua2 repository's `bash scripts/build-module-patch.sh`. The LSP4IJ script
downloads the official release if needed and verifies its SHA-256 before extraction.
The EmmyLua2 script builds the patched client from source. `clean`, `help` and `tasks` do not need them.

The FMTK checkout defaults to `../upstream/vscode-factoriomod-debug`; override it with
`-PtoolkitPath`. Keep the accepted `work/intellij-toolkit` baseline checked out.
Its exact commit is pinned in `toolkit.lock`; LSP4IJ and the analyzer have their
own lock files. Review pin changes before adopting new dependencies.
The ZIP includes CLI bundles, licenses and `fmtk/BUILD.txt` identifying the
source revision. Node is not bundled; the tested runtime is Node 26.9.0.

`bash scripts/build.sh ...` remains an optional wrapper that selects JDK 25,
isolates the build home/caches/temporary files under `../dev/`, and captures
console logs in `build/logs/`. It simply delegates tasks to Gradle; `FMTK_JAVA_HOME`
overrides its JDK. Native Gradle uses the normal `JAVA_HOME`/`GRADLE_USER_HOME`
settings and console output. Gradle reports remain in `build/reports/`.
See [development layout](docs/DEVELOPMENT_LAYOUT.md) for all paths.

## Install and configure

**FDE 1.2.0 requires LSP4IJ 0.31.0 or later.** In **Settings → Plugins**, install
or update the official Red Hat LSP4IJ plugin. Then choose **Install Plugin from Disk**
and install [EmmyLua2 0.30.0-240 and FDE 1.2.0](https://github.com/hgschmie/intellij-factorio/releases/tag/v1.2.0).
When upgrading from 1.1.2, update both ZIPs for the new analyzer and the
Factorio breakpoint filter. Restart IntelliJ after installing them.
The toolchain check accepts older companions that meet the minimum requirements below.

The EmmyLua2 ZIP includes the customized analyzer for x86_64 and arm64 on macOS,
Linux and Windows. See the [installation guide](https://factorio-fde.software-forge.com/install.html).

**Tools → Factorio → Check Factorio Toolchain** shows the detected and expected
values side by side. A green ✓ means the check passed. A red ✗ identifies a
mismatch or a tool FDE could not run. The log includes command output and paths.

- FDE checks LSP4IJ 0.31.0 or later, EmmyLua2 0.30.0-228 or later and EmmyLua2
  mod routing. A newer build can lack routing. In that case install the companion
  from the FDE release and restart the IDE. Until the plugins are compatible,
  FDE leaves Lua files to the default server and skips Factorio language services.
  Debugging remains available if only EmmyLua2 needs updating.
- The optional Lua breakpoint filter requires companion build 234 or later.
  With earlier compatible builds, IntelliJ still offers the standalone EmmyLua
  breakpoint choice alongside Factorio. Lua services and debugging still work.
- FDE checks for Node.js 22.7.0 or later and FMTK CLI 2.2.0-16 or later.
  Custom FMTK builds can report a compatible version with build metadata,
  such as `2.2.0-16+local`. The check compares versions only. Use the bundled
  CLI to get all the FMTK changes included in this FDE build.
- FDE checks the project's selected Factorio executable for version 2.1.x and
  native debugger support (`--dap`). This report excludes module overrides.
- Git and GPG are optional. Missing tools show a red ✗ without failing the
  required checks. Neither has a minimum version.

For standalone Lua programs that load `emmy_core`, LSP4IJ includes the
**EmmyLua Debug Adapter (Lua)** template. Under **Settings → Build, Execution,
Deployment → Debugger → Debug Adapter Protocol**, click **+**, then **Choose
template…**. The supplied launch configuration connects to the program at
`localhost:9966` by default. For game mods, use the **Factorio** run configuration.

Choose **Factorio Mod** in New Project or New Module. This is a separate
wizard entry alongside Lua. Enter the mod's name, title, author and target
Factorio major/minor version. It creates `info.json`, `changelog.txt`, the three
data-stage files, `control.lua`, `settings.lua`, and `prototypes`, `scripts`,
`graphics` directories. Existing mod files are never overwritten.

For an existing mod, use **New Module from Existing Sources**, select its folder,
and select the **Factorio Mod** import model. Each module should have one content
root containing `info.json`. External folders are supported; nested dependencies
are not automatically imported as modules. Duplicate mod identities and ambiguous
multi-root modules are reported instead of selected arbitrarily.

**Tools → Factorio → Configure Factorio Project** lists detected mods. Services
start automatically for detected mods; explicit enable/disable is retained.
Choose **Installation** under **IDE Toolchain Defaults**.
FDE looks for Steam and standalone installations on first use. **Detect installations**
checks again, including secondary libraries recorded by Steam. Use **Add…** for
another executable or a second profile with a different Factorio home.
Each installation has a name, executable, API docs folder, game data folder and
Factorio home (the folder containing `mods`, `saves` and `script-output`).
Leave the directories blank to use their defaults. Moving the API docs does
not change where FDE finds the game's Lua files. For a custom game configuration,
enter its user data directory explicitly.

New projects inherit the IDE selection and imported mod modules inherit the
project selection. Use the **Project Defaults** selector or **Edit Module Overrides…**
to pin a different installation. Switching the default updates all inheriting
modules. Node, FMTK CLI and Command PATH apply IDE-wide.

### Make a mod available to Factorio

FDE uses the `mods` folder in the module's selected **Factorio home**.
For example, if `info.json` declares `"name": "my-mod"`, the game should
find `<Factorio home>/mods/my-mod/info.json`.

- On any platform, develop directly in `mods/my-mod`. If the folder name
  differs from `info.json`, hover over the red badge to see the expected name.
- On macOS and Linux, you can keep the source elsewhere. In the **Project**
  tool window, right-click the mod module or its root folder and choose
  **Link mod**. FDE creates a symbolic link named `my-mod` in `mods`.
  The name stays the same across mod versions.
  Choose **Unlink mod** to remove the link and keep the source files.

Both actions stay together in the Project view context menu
on macOS and Linux. Only **Link mod** is enabled for an unlinked source
and only **Unlink mod** for a linked one. Both are disabled for a mod
already in the `mods` folder or when the location badge shows an error.

**Recommended Windows setup.** Give your development installation a
**Factorio home** such as `C:\FactorioDev`. Keep all your mod checkouts in
its `mods` folder, for example `C:\FactorioDev\mods\my-mod\info.json`.
Import each checkout as a separate module and leave **Mod directory** and
**Config file** blank in the run configuration. FDE appends `mods` to the home path automatically.
This setup needs no symbolic links.

Hover over the module in the Project view to see its status and the path
Factorio expects. The badge on the gear shows where the source is available.

| Badge | Status |
| --- | --- |
| Solid green circle | **In mods folder** |
| Green circle with a chain | **Linked** |
| Empty circle | **Not linked** on macOS or Linux |
| Red circle with an exclamation mark | **Location error**. Hover for the reason and expected path. |

The red badge flags a mismatched folder name, a name already taken by another
folder, file or link, or an invalid Factorio home. On Windows it also flags
sources outside the selected home's `mods` folder.
A green badge does not confirm the mod is enabled in the game.
Links belong to one Factorio home. After changing installations, check the
badge and link the mod in the new home if needed.

Run configurations follow the selected module and can select a named installation
for an individual run. A **Mod directory** override changes the folder for that
run only. The Project view badges always follow the module's installation.
A custom home also supplies its `config/config.ini`
when present. Explicit run arguments take precedence.
Existing IDE and project game paths migrate to named installations. Previously
saved run executable overrides remain selectable.
Dependencies and package config have project defaults and optional module overrides.
Dependency paths are one per line; **Add…** opens a file/folder chooser.
Select a module and click **Edit Module Overrides…** to customize its dependencies
and package configuration. Changes stay staged until the parent Settings dialog
is applied. Toolchain, package, and run-configuration paths have browse buttons.
Select individual mod directories or mod ZIPs, not a parent containing many mods.
API generation uses matching local JSON, keeps generated data in IDE caches,
and runs a separate EmmyLua server rooted in each mod. Put analysis preferences
in the mod’s `.emmyrc.json`, `.luarc.json`, or `.emmyrc.lua`; the plugin supplies
Factorio integration settings separately and never rewrites these files.
See [per-mod language servers](docs/PER_MOD_SERVERS.md) for routing, configuration
and known limitations.
Factorio's data library uses FMTK's exclusions, with additional
scenario helpers excluded for current Factorio layouts. In **Configure Factorio
Project → Factorio data library → Edit exclusions…**, edit paths/globs relative
to the Factorio `data` directory, one per line, or restore defaults. Changes take
effect when you apply the project settings; generated API/helper stubs remain
available. Exclusions apply to the installed game library, not your mod files.
Bundled mods (`base`, `core`, `elevated-rails`, `quality`, `recycler`, and
`space-age`) are mapped automatically when present in that data directory.
Imports such as `require('__base__.prototypes.entity.rail-pictures')` and
`require('__core__/lualib/collision-mask-util')` resolve to installed game files;
no dependency override is needed. Library exclusions still apply.
Module-root `info.json` files use the bundled FMTK schema for JSON validation,
completion, and documentation, including packaging options. No `$schema` field
is required. Nested locale/scenario metadata is not assigned the mod schema.

EmmyLua2’s **Editor → Code Style → Lua** page configures tab size, tabs versus
spaces, and editor indentation for the selected scheme (all Lua files). LSP
formatting uses tab size as its indentation width; other formatter options remain
in `.luafmt.toml`/`luafmt.toml`. EditorConfig and detected file indents can override
the scheme defaults.

Whole-file and selection formatting now use the server that owns the file's mod.
Factorio guards its formatting feature against selection of another mod's server;
the upstream LSP4IJ fix applies file enablement to its shared selection helpers.
This corrects silent formatting failures with several module servers running.

FDE recognizes `changelog.txt` directly under a discovered mod
root and `locale/<language>/*.cfg` at any depth in the mod, including scenarios,
campaigns and tutorials. This also applies to configured dependency mods.
Locale files in the game's loaded data library get highlighting for reference.
FDE leaves their contents out of the mod's FMTK index. Other files keep their
IDE associations, including `config-path.cfg` and changelogs in subdirectories.

Locale files have native syntax highlighting for sections, keys, comments,
placeholders, rich-text tags, and newline escapes. Customize colors under
**Editor → Color Scheme → Factorio Locale**. Highlighting works without a running
language server; FMTK continues to provide diagnostics and navigation.
Runtime attributes with different getter/setter types now retain both types.
For example, assigning `"coal"` to `LuaBurner.currently_burning` is valid, while a
subsequent read is still `ItemIDAndQualityIDPair?`. Hover displays Read and Write
types separately. The plugin requests FMTK's opt-in `--target emmylua` output;
regeneration automatically uses a separate cache from older definitions. This
requires the patched macOS arm64 analyzer below. Read-only/write-only diagnostics
and directional index operators are outside this feature.

Dictionary lookups can account for missing keys with the new optional
`strict.tableIndex` setting. Add `"strict": {"tableIndex": true}` to a module's
`.luarc.json` or `.emmyrc.json`, preserving its other settings. For example,
`mods["nullius"]` then has type `string?`, and testing it no longer produces an
incorrect "always truthy" warning. Required named fields and iteration values
keep their declared types. This option is off by default and requires patched
EmmyLua2 build 128 or later on macOS arm64.

Optional dictionary keys now retain their possible value type. For example,
`procinfos[processor.unit_number]` is `ProcInfo?` when the key is `uint64?`,
including when `strict.tableIndex` is disabled. Patched EmmyLua2 build 129 also
resolves literal and generic key aliases and avoids repeated checks for large
matching aliases.

Patched EmmyLua2 build 130 also fixes false `duplicate-set-field` warnings when
an imported function is used to calculate an assignment target, such as
`inventory[tools.createItemIdentifier(item)] = item`. Actual reassignments of
imported functions still report duplicate fields.

If a mod has missing API docs or a broken dependency, other mods keep their
Factorio language services. FDE keeps the affected mod's running server with
its last working definitions while the mod and its settings remain unchanged.
Without a working setup, files covered by another mod's workspace use that
mod's server. Other Lua files use the default EmmyLua server.

FDE groups mods with the same setup error in one notification. Choose
**Open latest log** to see the full report. FDE retries when it detects a change
to the relevant settings, API files or dependencies. If IntelliJ missed an
external repair, choose **Tools → Factorio → Regenerate Factorio API Definitions**
to retry immediately. Regeneration also repairs incomplete cache folders.

You can cancel **Configure Factorio modules** in the background tasks list.
Each FMTK API generation process has a two-minute timeout. Other projects can
generate their definitions independently.

Legacy active-mod settings remain usable until that root is attached as a module.

EmmyLua2 `0.30.0-228` includes the fixes for colliding short imports and named
cross-mod imports across attached roots on all six platforms. The build and
isolated-profile preparation check the server revision in `emmy-analyzer.lock`.
See [acceptance status](docs/ACCEPTANCE.md) for client completion limitations.

Locale keys and changelog support run alongside EmmyLua2. A **Restart Factorio
Language Services** action is available; process logs also appear in LSP4IJ.

Create a **Factorio** run configuration and select its module. FDE selects a sole
detected module automatically. You can choose an installation, save ZIP and
working directory for this run.

The game chooses its mods folder in this order.

1. **Mod directory** explicitly selects the folder, even with a custom config file.
2. With **Mod directory** blank and **Config file** set, Factorio uses the
   selected `config.ini` to locate its mods under `write-data`.
3. With both fields blank, FDE uses the installation’s `<Factorio home>/mods`,
   including when it finds `config/config.ini` there automatically.

To isolate test saves while sharing your development mods, select the test
profile’s **Config file** and explicitly set **Mod directory** to the development
folder. The same rules apply to `--config` (or `-c`) and `--mod-directory` in launch arguments.
Use **Debug** and set Factorio Lua breakpoints in the gutter. The debugger talks
directly to `factorio --dap`.

If the debugger is paused, **Stop** clears the running game's line breakpoints
and briefly resumes the stopped thread to avoid a
[Factorio shutdown hang](https://forums.factorio.com/viewtopic.php?t=137219)
observed since 2.1.22. IntelliJ keeps your breakpoints for the next session.
Lua code can run briefly before FDE sends `terminate`. FDE waits up to one
second each for breakpoint cleanup and the `continue` response. Running
sessions go straight to `terminate`.

FDE disconnects when the game reports that the session has ended and keeps
communication open until the process exits and its final output has been read.
The timeouts are five seconds for termination and two seconds for disconnect.
On macOS and Linux, an unresponsive process gets five more seconds to exit
after `SIGTERM` before FDE forces it to quit.

When Factorio requests a restart after mod or startup-setting changes, the plugin
waits for the old process to exit and starts a new debug session automatically.
It passes the game's restart data back unchanged and reinstalls IDE breakpoints.
The IDE's **Stop** action cancels a pending restart; a normal game exit does not
restart it. With file tracing enabled, the replacement session gets a new log.

The Debug tool window's **Lua REPL** tab evaluates Lua in the selected paused
stack frame. Enter an expression or statement and press **Enter** or **Evaluate**.
Use the input's history dropdown to recall commands (also retained across sessions).
Results appear as expandable trees using the same runtime values as the Variables
view. Errors appear next to the submitted expression; failed watches and hovers
report their detailed error without extra bare `error` lines in the game console.
The regular **Console** tab remains the game's output.

Evaluation errors return without entering nested exception frames. This matches
Factorio and VS Code's default `hookDebugConsole: false`; FDE also applies it to
existing saved run configurations. Normal game exception breakpoints still work.
The REPL requires a paused Lua frame and permits one evaluation at a time. It keeps
up to 100 results; resuming, stepping or stopping clears them because the game's
variable references expire. History is retained.

In the REPL input, use **Code → Code Completion → Basic** (the shortcut depends
on your keymap), or type a name to get runtime suggestions. Completion reads the
selected frame's locals, upvalues and globals, including table members such as
`nested.inner.va`, `storage["creative-mode"].`, and literal numeric indices.
Locals shadow upvalues and globals. Enter accepts the selected suggestion; press
Enter again to evaluate. Quoted keys receive their closing quote and bracket.
Suggestions are refreshed after a REPL evaluation, frame change, resume or step.

Completion uses DAP scopes/variables without evaluating expressions or expanding
lazy values. Only members exposed by the game's debugger are available: many
Factorio API methods, nil/annotation-only fields, computed indices and call results
such as `get_train().` are not completed. At most 1,000 entries from each scope or
table are inspected; virtual range nodes and metatable lookups are not followed.
This does not require native DAP completion support or an upstream plugin patch.

Under **Settings → Factorio Development Environment → Debugger**, enable
**Hide memory addresses in debugger values** to shorten native previews such as
`[table *0x00006000e1792220]` to `[table]`. This project setting applies to variables,
watches, debug hovers, REPL results and completion previews when they are next
refreshed (for example, after stepping or evaluating again). It defaults to off.
Function source locations remain visible. Virtual `[address]` rows are omitted
from expanded tables; ordinary strings, numeric values and variable names remain
unchanged. Table expansion, evaluation and raw DAP traces retain the original data.

Enable **DAP logging** in the Factorio run configuration for verbose protocol
traces in the debug console. **Save DAP log to file** redirects protocol traces
exclusively to a separate UTF-8 `.jsonl` for each session, leaving normal game
output and non-evaluation debugger errors visible in the console. Choose an **Output folder**,
or leave it blank to use `factorio/dap` under IntelliJ's log directory (shown in
the field). Relative paths use the run configuration's working directory. The console reports the
created file's full path. Changes apply to the next session.

Each line contains a compact DAP message envelope, with its sequence number,
type, command/event and full payload. Requests, responses and events include
evaluation results and game output; newlines within strings remain JSON-escaped.
Console-only tracing keeps LSP4IJ's human-readable verbose format.
Separate process stderr and IDE console messages are not included.
Earlier files are retained; delete them
when no longer needed. A logging failure is reported in the console and does not
stop debugging or switch protocol tracing back to the console. The generic
LSP4IJ Debug Adapter Protocol settings page does not control this per-run setting.

## Mod release actions

The Factorio menu exposes package, version increment, changelog datestamp,
package scripts, ZIP upload, portal details and publish. These use FMTK's CLI
semantics, including `info.json` package options and hook scripts. Select the
mod in the editor or Project view before invoking them. When context does not
identify a mod, the action asks you to choose one. Commands run in the background and can be
cancelled; cancellation does not undo changes already made by hooks or publish.

**Synchronize Mod Portal Details** updates the portal title, homepage and summary
from `info.json`, plus the configured README, FAQ and images. Its confirmation
shows these inputs and the gallery removal policy. It uploads no release ZIP and
does not change the local version or run Git commands. The `sync_portal_details`
package option controls the full Publish workflow; it does not disable this
explicit synchronization action. **Upload Mod ZIP** has a separate confirmation
for the selected existing archive, while **Publish** describes the full release.

The first portal operation asks for an API key. Choose the
**with New Key…** option in the confirmation to replace a saved key. FDE
stores a new key in IntelliJ Password Safe only after the command succeeds.
The key is shared by all projects in the IDE. To remove it, choose
**Tools → Factorio → Forget Mod Portal API Key…**. FDE passes the key to FMTK
through the `FACTORIO_UPLOAD_API_KEY` environment variable.

With `no_portal_upload`, **Publish** skips the key prompt and leaves the saved
key in Password Safe. If a custom `publish` or `postpublish` script uploads the
mod, choose **Publish with Portal Key…** instead. FMTK shares the key with all
package hooks it runs, so use this option only with scripts you trust.

**Publish Mod…** checks the working tree, release tag and push destination.
It stops for uncommitted changes, an existing release tag or a failed Git
check. The confirmation accepts named remotes, direct push URLs and local
paths such as `repos/mod.git`. A named remote takes precedence over a
relative path with the same name. Relative paths must point to a Git
repository and are resolved from the working tree root, even if the
mod is in a subdirectory.
FDE masks URL credentials in the preview and Git error messages. If the mod
is outside a Git repository, the confirmation explains that FMTK skips the
Git steps.

FMTK can create a commit and tag before an upload fails. Check the repository
and Mod Portal before retrying. FDE does not roll back or retry automatically.
Use **Open log** in a failed command's notification to inspect the output.
For automatic setup failures, **Open latest log** shows the most recent
command failure for that project. A retry replaces this log.

For package commit/tag configuration, select an existing FMTK JSON config file
in project settings. The CLI reads it through `FMTK_CONFIG`.

## Development tests

```sh
python3 scripts/test-publishing.py
```

The publishing harness uses fake credentials, a loopback portal, and temporary
Git repositories beneath `build/test-work/publishing`. Its preload rejects
external network destinations. No real mod is published. See
`docs/IMPLEMENTATION.md` for outstanding checks and acceptance evidence.

## Isolated acceptance environment

With the test IDE closed, `python3 scripts/prepare-test-ide.py` prepares the
profile at `../dev/ide` using `../dev/fixtures/plugin` and the prepared dependencies. Run
`bash scripts/launch-test-ide.sh` to open it. This does not install into your
everyday IDE.

The reusable protocol fixture at `../dev/fixtures/protocol` is copied into
`build/test-work/protocol/fixture` by `scripts/test-language-services.py` and
`scripts/test-debug-protocol.py`; evidence and runtime files stay under that test-work directory.
`FACTORIO_TEST_ROOT` can override that fixture/evidence root. `EMMY_LS` selects
the analyzer binary for language-service tests without replacing the isolated
IDE installation. See
[acceptance status](docs/ACCEPTANCE.md) for tested configurations and limitations.

### Command PATH

Settings → Tools → Factorio Development Environment → **Command PATH** overrides the
complete executable search path for FMTK commands, release previews, and
child processes such as Git, GPG, and package hooks. Leave it empty to use
IntelliJ's resolved shell environment. For Homebrew on Apple Silicon, for example:

```text
/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin
```

Use absolute directories separated by `:` (`;` on Windows). The value is literal:
`$PATH` and `~` are not expanded. Explicit Node and Factorio executable paths still
take precedence. The **Check Factorio Toolchain** log shows the paths to Git and GPG.
This setting does not change the language-server or debugger launch environment.

### Publish output and author

FMTK actions open a **Factorio** tool window with live output, completion or
failure status, and a Stop button. Closing an active console also cancels its
operation. Log files remain available; cancellation does not undo completed
publish steps. Output is a console, not an interactive shell.

**Author name** and **Author email** under Publishing in Factorio settings override
FMTK's `package.autoCommitAuthor` for publishing. Set both or leave both empty to
retain the package configuration/default. Other package settings are preserved,
and the source config file is unchanged. Git's committer and signing settings
remain in effect. The release confirmation displays the selected author.

## License

FDE is available under the [MIT License](LICENSE). Bundled third-party components retain their own licenses.

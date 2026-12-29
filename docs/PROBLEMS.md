# Factorio Problems

Open **View → Tool Windows → Problems**, then choose **Factorio**.
The tab combines the diagnostics received by FDE's per-module EmmyLua and FMTK
locale/changelog services. It does not collect unrelated default-server reports,
Factorio API library diagnostics or other projects' results.

Open **Filter Problems** (the eye on the left) to choose a module and a severity.
Choose **All modules** and **All severities** to include errors, warnings,
information and hints from every module. The search field matches the message,
file path, module, source or diagnostic code.

By default, each module lists files by relative path. Toggle **Show Directory
Tree** on the left to group those files by folder. FDE remembers the layout
for this project. Each folder count includes all matching problems in its
subfolders. For example, if one file has two warnings and another has one,
their collapsed parent folder shows **(3)** with **Warnings** selected.
Module headings break down the matching problems by severity.

Use **Expand All** or **Collapse All** to change the whole tree. Each message
shows its source, code, line and column. Double-click it or press Enter or F4
to open its exact location.

Opening the Factorio tab starts Lua and locale/changelog services for **all
configured modules**, including modules without open files. **Start services**
retries stopped services; already-running servers are reused. These services stay
alive for this project session, including after the last editor closes. Modules
added later start automatically; removed or disabled services are still stopped.
Server startup runs in the background, while registry and UI updates stay on EDT.
Version 0.8.2-dev fixes startup during client-feature creation/settings inspection:
wrapper-less preview objects cannot replace the active server reference.

Ordinary file opening remains lazy until project-wide diagnostics are requested.
Filtering only reads cached results; the tab does not introduce another diagnostic
request loop. UI updates are coalesced, and hidden/inactive views defer tree
rebuilding until shown.

## What “project-wide” covers

The tab displays the latest diagnostics supplied by the servers:

- EmmyLua workspace reports can include closed Lua files. Open documents use the
  normal document-diagnostic path. Both UP-045 and the UP-008 comparison can feed
  this tab; their scheduling/freshness behavior is unchanged.
- FMTK currently publishes locale/changelog diagnostics when those documents are
  opened or edited and clears them on close. Closed locale/changelog files are
  indexed for language features, but that does not produce project-wide diagnostic
  reports. This release does not change that server behavior.
- Startup and the first workspace analysis take time. Disabled or failed services
  have no results. An empty view means
  no problems have been reported, not that every project file passed an analysis.

Each server's results are replaced independently, so clearing Lua warnings does
not erase locale results for the same file. Empty reports clear their messages.
Module removal, service shutdown/restart, and file deletion/rename clear retained
results. Late reports from retired sessions cannot restore removed entries.
Generated/dependency files outside the owning module are filtered out.

## Dependencies and implementation

Use the versions in the [installation guide](../README.md#install-and-configure).
Official LSP4IJ 0.30.3 calls `LSPDiagnosticFeature.diagnosticsUpdated` after
diagnostic cache updates. [Upstream contribution](https://github.com/redhat-developer/lsp4ij/pull/1704).
FDE converts these snapshots into immutable presentation data, tracks each
server session, and registers a native Problems-view tab.

# Eta Ultra

A system-level AI agent and voice assistant for Android: a transparent bottom capsule wired to free system speech, screen understanding, tool calling and multi-step tasks. It can also expose a local MCP server on the LAN so external AI agents on a computer can call the phone's tools.

[Simplified Chinese](README.md) · [Latest](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Issues](https://github.com/q3330576893/Eta-por-ultra/issues)

## Download

<!-- release-info:start -->
**Latest stable release: [3.8.0.90](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.8.0.90)** · Android 13+ · ARM64

[Download signed Release APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Release notes](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.8.0.90)

Source: [`24eaf60`](https://github.com/q3330576893/Eta-por-ultra/commit/24eaf60e515d2ce78016ff614d9b62a63a9a7b89) · versionCode `2026123090`

SHA-256: `b1e094d4d9eb358087bc2fc58d4a30209b14490e274a37cdb687b6407f82f787`
<!-- release-info:end -->

Install `Eta-Ultra.apk` directly. The release keeps application ID `io.github.mangi.eta`; in-place upgrades depend on that ID, the signing certificate and an increasing `versionCode`.

Requires Android 13+ / ARM64. Configure a model provider in the app first; enable speech, accessibility, overlay and Root/LSPosed as needed.

## Capabilities

**3.8.0** ports Eta Flat v4.5.0's file-activity and working-directory work: summary cards for the seven file tools (+N -M line deltas, line counts, match counts and entry counts, plus inline head/tail previews), a one-tap full-diff review sheet, a terminal non-zero-exit chip, a context-compaction summary drawer that reopens every compaction with its covered-turn count, Linux/Android bidirectional path mapping with a directory browser (opening a terminal from a project lands in that project's working directory), foreground notifications for background terminal tasks, and virtual-display task handoff to the main display (move_task_to_main). The read-only explore subagent is narrowed in both catalog and execution; a user-configured contextWindowOverride now wins over the catalog default; Markdown export carries file diffs and tool summaries; messages can be resent from the long-press menu. A process-wide presence arbiter now gives the voice floating window, in-app top-bar capsule and system Live Update a single visual slot: the top-bar capsule folds away and notifications stop requesting promotion while the floating window is up, and no capsule is shown on the lock screen. The 76-to-10 tool consolidation shipped in the previous version.

**3.7.0** ports Eta Flat's project grouping (conversations organized into projects, database v40), interactive `ask_user_question` prompts, eight switchable app icons, a token-usage ledger screen, the self-help doctor (`eta-ultra-doctor`), overlay-capsule docking policy, expandable context-compaction summaries, a sources sheet that replaces inline citation markers, and device-profile injection into the system prompt; the automatic retry cap rises from 5 to 8. The model budget guard and run-turn ceiling are removed entirely by request: no 80% reminders, pause dialogs, 1200-turn absolute cap or per-day token budget remain, so chat runs with an unlimited budget; delivery receipts are silenced except actionable failure/unconfirmed states, and the dismiss-prompt button is gone. Fixes the missing `ask_user_question` entry in the built-in tool index and the missing 39→40 migration in the database upgrade tests.

**3.6.1** fixes the local MCP server's "Enable service" switch doing nothing when tapped: token reads and writes no longer hold the settings lock (dedicated thread with a 3-second timeout), and opening the page or returning to the foreground now starts the service in the background. The row under the switch shows Starting / Running (with the address) / Start failed (reason + Retry), with an 8-second start watchdog; an unavailable Keystore produces a visible failure with Retry and an opt-in token compatibility mode that is off by default. A seven-step service self-check was added. The chat background "message surface" setting now applies to real messages (unchanged for users who never picked a surface). These changes were not verified on a real device: they are covered by automated tests, and behaviour on a phone still needs checking.

**3.6.0** adds an opt-in local MCP server (off by default: the phone serves an MCP endpoint over the LAN so external AI agents on a computer can call the phone's tools; the pairing token is stored in Keystore, empty/wrong tokens get 401, repeated failures are rate-limited, and sensitive tool calls are confirmed via a phone notification), a main-loop budget guard (400 turns / 300 model-initiated tool calls / 15 minutes per run / 300k cumulative tokens, an 80% reminder, and a Continue/Stop pause at the cap that resets counters on Continue), progressive tool loading (the new AUTO default keeps 13 core tools resident; the rest live in a searchable directory retrieved through the new `tool_search` by Chinese keywords; the FULL debug and CHAT chat-only profiles remain), and virtual-screen memory-tiered multi-opening with idle-screen reclaim. Fixes: foreground services stop by startId, stale pause state is cleared on service destroy, the screen-on flag is cleared when the main UI goes to background, `press_key` validates the key name first, five virtual-screen resource leaks are fixed, alarm tools are no longer dropped by the vendor whitelist (alarm access still works only on OPPO/ColorOS), and settings reads go through an in-memory snapshot. Accessibility and session-state files were split up and the Lint baseline was reduced from 655 to 213 entries.

Earlier 3.5.37 and prior crash self-recovery and crash page, image galleries and video cards, and the update check; 3.5.36 regenerate-with-another-model; 3.5.35 prompt variables; 3.5.34 keep-screen-on while generating; 3.5.33 static Markdown cache unification; 3.5.32 incremental conversation summaries; 3.5.31 message-time toggle and external app links; 3.5.30 and earlier dead-code sweeps, duplicate merges, message ratings, conversation archiving, new-messages pill, sidebar message count, daily token budget and translation language memory, usage ledger, translate button, reasoning switch and search match navigation, and async startup load carry over. Tool schema size, multi-screen device stress testing and the MCP real-device integration have not been measured yet; results depend on integration tests and device verification. The release pipeline updates the download panel with the signed build version, source commit and checksum.

Other screens retain the v3.5.8.35 interface restored in 3.5.10. Connection, authentication and runtime behavior are unchanged. A higher version code and the existing release certificate support in-place upgrades. The core features below are retained; the [24-ticket implementation ledger](docs/research/eta-improvement-20261128/README.md) records their implementation and remaining device checks.


- Chat offers explicit queue, append-to-current-run, and stop-then-prioritize actions. Supplement receipts distinguish received from added to context, support withdrawal before application, and retain the same message ID when delivery is uncertain.
- Large conversations load the latest 200 messages first and page backward. Checkpoint recovery folds changes in the background while preserving drafts and concurrent run updates.
- The existing plan card uses successful evidence from the current run, with real message navigation, revision provenance, and read-only history. Older evidence offers a load action.
- Model imports preview selectable additions, updates, and offline entries with guarded undo. Unknown capabilities remain distinct from unsupported values; capability filters and explicit minimal probes are available.
- Model requests use frozen attempt and elapsed-time budgets; retries do not replay completed local tool side effects.
- Hiding the voice window retains its task; stopping is a separate action. Memory preview and runtime injection share the same budget and clipping calculation.
- Recent tool failures can offer optional navigation to known configuration or permission entries. Settings → About retains installed-build identity and diagnostic navigation.

JVM/Robolectric checks, compilation, packaging, and device acceptance are recorded separately in the [local implementation validation record](docs/research/eta-improvement-20261128/实施验收记录.md). Unmeasured device cells remain untested in the [capability matrix](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md). See also [earlier local validation](docs/MCP_ECOSYSTEM_2026-11-27.md) and the [Coolapk and public-fork comparison](docs/COOLAPK_ETA_COMPARISON_2026-11-27.md).

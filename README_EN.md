# Eta Ultra

A system-level AI agent and voice assistant for Android: a transparent bottom capsule wired to free system speech, screen understanding, tool calling and multi-step tasks.

[Simplified Chinese](README.md) · [Latest](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Issues](https://github.com/q3330576893/Eta-por-ultra/issues)

## Download

<!-- release-info:start -->
**Latest stable release: [3.5.37.82](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.37.82)** · Android 13+ · ARM64

[Download signed Release APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Release notes](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.37.82)

Source: [`63ae4cd`](https://github.com/q3330576893/Eta-por-ultra/commit/63ae4cdf5f8ddfe70451b99f0fab46819ce39529) · versionCode `2026122682`

SHA-256: `ee437a246d7879c5799778612d7e56d7c383710844e82371c7f7c2a59cd38311`
<!-- release-info:end -->

Install `Eta-Ultra.apk` directly. The release keeps application ID `io.github.mangi.eta`; in-place upgrades depend on that ID, the signing certificate and an increasing `versionCode`.

Requires Android 13+ / ARM64. Configure a model provider in the app first; enable speech, accessibility, overlay and Root/LSPosed as needed.

## Capabilities

The **3.5.36 series** adds regenerate-with-another-model: a switch-model button under each reply opens the same searchable, provider-filtered model sheet as the input bar, regenerating only that reply with the chosen model while the conversation keeps its bound model, and reusing the existing later-turn override confirmation. The 3.5.35 prompt variables, the 3.5.34 keep-screen-on while generating, the 3.5.33 static Markdown document cache unification, the 3.5.32 incremental conversation summaries, the 3.5.31 message-time toggle and external app links, the 3.5.30 dead-code sweep and duplicate merges, the 3.5.29 quick-phrases removal, the 3.5.28 rendering perf and dead-code sweep, the 3.5.27 message ratings, the 3.5.26 dead-code sweep, the 3.5.25 conversation archiving, the 3.5.24 floating new-messages pill, the 3.5.23 sidebar message count, the 3.5.22 daily token budget and translation language memory, the 3.5.21 cancel-loading removal, the 3.5.20 usage ledger, multi-shape translation and domestic MCP catalog and Linux mirror priorities, the 3.5.19 translate button, the 3.5.18 reasoning switch and search match navigation, the 3.5.17 async startup load and native citation links carry over. The release pipeline updates the download panel with the signed build version, source commit and checksum.

Other screens retain the v3.5.8.35 interface restored in 3.5.10. Connection, authentication and runtime behavior are unchanged. A higher version code and the existing release certificate support in-place upgrades. The core features below are retained; the [24-ticket implementation ledger](docs/research/eta-improvement-20261128/README.md) records their implementation and remaining device checks.


- Chat offers explicit queue, append-to-current-run, and stop-then-prioritize actions. Supplement receipts distinguish received from added to context, support withdrawal before application, and retain the same message ID when delivery is uncertain.
- Large conversations load the latest 200 messages first and page backward. Checkpoint recovery folds changes in the background while preserving drafts and concurrent run updates.
- The existing plan card uses successful evidence from the current run, with real message navigation, revision provenance, and read-only history. Older evidence offers a load action.
- Model imports preview selectable additions, updates, and offline entries with guarded undo. Unknown capabilities remain distinct from unsupported values; capability filters and explicit minimal probes are available.
- Model requests use frozen attempt and elapsed-time budgets; retries do not replay completed local tool side effects.
- Hiding the voice window retains its task; stopping is a separate action. Memory preview and runtime injection share the same budget and clipping calculation.
- Recent tool failures can offer optional navigation to known configuration or permission entries. Settings → About retains installed-build identity and diagnostic navigation.

JVM/Robolectric checks, compilation, packaging, and device acceptance are recorded separately in the [local implementation validation record](docs/research/eta-improvement-20261128/实施验收记录.md). Unmeasured device cells remain untested in the [capability matrix](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md). See also [earlier local validation](docs/MCP_ECOSYSTEM_2026-11-27.md) and the [Coolapk and public-fork comparison](docs/COOLAPK_ETA_COMPARISON_2026-11-27.md).

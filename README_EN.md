# Eta Ultra

A system-level AI agent and voice assistant for Android: a transparent bottom capsule wired to free system speech, screen understanding, tool calling and multi-step tasks.

[Simplified Chinese](README.md) · [Latest](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Issues](https://github.com/q3330576893/Eta-por-ultra/issues)

## Download

<!-- release-info:start -->
**Latest stable release: [3.5.7.34](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.7.34)** · Android 13+ · ARM64

[Download signed Release APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Release notes](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.7.34)

Source: [`c4343ce`](https://github.com/q3330576893/Eta-por-ultra/commit/c4343cef26bf1f1adeb3ac57b4e579803432358d) · versionCode `2026112234`

SHA-256: `4b3ff7ecada20c9bc15e1cbfc1508637cf202e9e4852b9d245e3991b6ddc2459`
<!-- release-info:end -->

Install `Eta-Ultra.apk` directly. The release keeps application ID `io.github.mangi.eta`; in-place upgrades depend on that ID, the signing certificate and an increasing `versionCode`.

Requires Android 13+ / ARM64. Configure a model provider in the app first; enable speech, accessibility, overlay and Root/LSPosed as needed.

## Capabilities

These features are new or improved in the **3.5.8 series**. The release pipeline updates the download panel with the signed build version, source commit and checksum. See the [24-ticket implementation ledger](docs/research/eta-improvement-20261128/README.md) for the implementation scope and remaining device checks.

- Chat offers explicit queue, append-to-current-run, and stop-then-prioritize actions. Supplement receipts distinguish received from added to context, support withdrawal before application, and retain the same message ID when delivery is uncertain.
- Large conversations load the latest 200 messages first and page backward. Checkpoint recovery folds changes in the background while preserving drafts and concurrent run updates.
- The existing plan card uses successful evidence from the current run, with real message navigation, revision provenance, and read-only history. Older evidence offers a load action.
- Model imports preview selectable additions, updates, and offline entries with guarded undo. Unknown capabilities remain distinct from unsupported values; capability filters and explicit minimal probes are available.
- Model requests use frozen attempt and elapsed-time budgets; retries do not replay completed local tool side effects.
- Hiding the voice window retains its task; stopping is a separate action. Memory preview and runtime injection share the same budget and clipping calculation.
- Recent tool failures can offer optional navigation to known configuration or permission entries. Settings → About retains installed-build identity and diagnostic navigation.

JVM/Robolectric checks, compilation, packaging, and device acceptance are recorded separately in the [local implementation validation record](docs/research/eta-improvement-20261128/实施验收记录.md). Unmeasured device cells remain untested in the [capability matrix](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md). See also [earlier local validation](docs/MCP_ECOSYSTEM_2026-11-27.md) and the [Coolapk and public-fork comparison](docs/COOLAPK_ETA_COMPARISON_2026-11-27.md).

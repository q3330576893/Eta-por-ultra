# Eta Ultra

A system-level AI agent and voice assistant for Android: a transparent bottom capsule wired to free system speech, screen understanding, tool calling and multi-step tasks.

[Simplified Chinese](README.md) · [Latest](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Issues](https://github.com/q3330576893/Eta-por-ultra/issues)

## Download

<!-- release-info:start -->
**Latest stable release: [3.5.14.47](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.14.47)** · Android 13+ · ARM64

[Download signed Release APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Release notes](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.14.47)

Source: [`fd8a024`](https://github.com/q3330576893/Eta-por-ultra/commit/fd8a024f9e13f640647e1b3a9d8eeae61e4fdf3d) · versionCode `2026120347`

SHA-256: `000fe0a1567c28aeb1d4b8ea3af0c30f75f5a307c3b05160e1575b03ec82f9c2`
<!-- release-info:end -->

Install `Eta-Ultra.apk` directly. The release keeps application ID `io.github.mangi.eta`; in-place upgrades depend on that ID, the signing certificate and an increasing `versionCode`.

Requires Android 13+ / ARM64. Configure a model provider in the app first; enable speech, accessibility, overlay and Root/LSPosed as needed.

## Capabilities

The **3.5.16 series** targets responsiveness and startup: the APK ships a baseline profile with ProfileInstaller so sideloaded installs also get a background AOT pass over the real hot paths, chat images decode off the main thread into a shared 24 MB bitmap cache, and thumbnails reserve their slot before drawing so decoding never shifts the message layout. Recomposition is scoped tighter as well — the app root no longer reads the home character state, so high-frequency streaming updates stop invalidating the whole tree; the input bar derives "can send" and its placeholder, the focus glow animates only in the draw layer, message timestamps are memoized per creation time, speech highlighting collapses into a per-message derived flag, tool and subagent timers live in their own composable, the sidebar's recently-opened list uses an id index and is remembered, and the skills list reuses its filtered order while data is unchanged. The 3.5.15 startup preload, batch chunk I/O, grouped index, avatar cache, compressed packaging and multilingual resources carry over. The release pipeline updates the download panel with the signed build version, source commit and checksum.

Other screens retain the v3.5.8.35 interface restored in 3.5.10. Connection, authentication and runtime behavior are unchanged. A higher version code and the existing release certificate support in-place upgrades. The core features below are retained; the [24-ticket implementation ledger](docs/research/eta-improvement-20261128/README.md) records their implementation and remaining device checks.


- Chat offers explicit queue, append-to-current-run, and stop-then-prioritize actions. Supplement receipts distinguish received from added to context, support withdrawal before application, and retain the same message ID when delivery is uncertain.
- Large conversations load the latest 200 messages first and page backward. Checkpoint recovery folds changes in the background while preserving drafts and concurrent run updates.
- The existing plan card uses successful evidence from the current run, with real message navigation, revision provenance, and read-only history. Older evidence offers a load action.
- Model imports preview selectable additions, updates, and offline entries with guarded undo. Unknown capabilities remain distinct from unsupported values; capability filters and explicit minimal probes are available.
- Model requests use frozen attempt and elapsed-time budgets; retries do not replay completed local tool side effects.
- Hiding the voice window retains its task; stopping is a separate action. Memory preview and runtime injection share the same budget and clipping calculation.
- Recent tool failures can offer optional navigation to known configuration or permission entries. Settings → About retains installed-build identity and diagnostic navigation.

JVM/Robolectric checks, compilation, packaging, and device acceptance are recorded separately in the [local implementation validation record](docs/research/eta-improvement-20261128/实施验收记录.md). Unmeasured device cells remain untested in the [capability matrix](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md). See also [earlier local validation](docs/MCP_ECOSYSTEM_2026-11-27.md) and the [Coolapk and public-fork comparison](docs/COOLAPK_ETA_COMPARISON_2026-11-27.md).

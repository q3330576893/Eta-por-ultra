# Eta Ultra

A system-level AI agent and voice assistant for Android: a transparent bottom capsule wired to free system speech, screen understanding, tool calling and multi-step tasks.

[Simplified Chinese](README.md) · [Latest](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Issues](https://github.com/q3330576893/Eta-por-ultra/issues)

## Download

<!-- release-info:start -->
**Latest stable release: [3.5.17.54](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.17.54)** · Android 13+ · ARM64

[Download signed Release APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Release notes](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.17.54)

Source: [`3b48a11`](https://github.com/q3330576893/Eta-por-ultra/commit/3b48a111d830ee9b1e08ce87e3c6f28a2e8132ae) · versionCode `2026120654`

SHA-256: `67eecc3166e66b0b72f341638011ceb37dbb18509c4b3b3595e9efe5f88a66c3`
<!-- release-info:end -->

Install `Eta-Ultra.apk` directly. The release keeps application ID `io.github.mangi.eta`; in-place upgrades depend on that ID, the signing certificate and an increasing `versionCode`.

Requires Android 13+ / ARM64. Configure a model provider in the app first; enable speech, accessibility, overlay and Root/LSPosed as needed.

## Capabilities

The **3.5.17 series** targets startup and background reliability: the conversation database is no longer read synchronously on the main thread, so the state layer takes the preloaded snapshot when available, otherwise loads in the background and applies the result in one pass while the first frame renders a shell immediately, and the recently-opened list loads off the main thread as well. A WorkManager maintenance job runs every six hours while the battery is not low, so automatic backup, diagnostics export and speech upload retries survive process death, with per-step failure logging and backoff up to three attempts. Search suggestions in answers are now a native Compose link list opened through the system browser instead of an embedded WebView, removing the rendering path that crashed the system WebView with a Vulkan SIGTRAP under the frosted-glass offscreen layer while keeping the parsing, scheme allow-list, de-duplication and item cap unchanged. The 3.5.16 baseline profile with ProfileInstaller, off-main-thread image decoding with the bitmap cache and the tighter recomposition scopes carry over, together with the 3.5.15 startup preload, batch chunk I/O, grouped index, avatar cache and compressed packaging. The release pipeline updates the download panel with the signed build version, source commit and checksum.

Other screens retain the v3.5.8.35 interface restored in 3.5.10. Connection, authentication and runtime behavior are unchanged. A higher version code and the existing release certificate support in-place upgrades. The core features below are retained; the [24-ticket implementation ledger](docs/research/eta-improvement-20261128/README.md) records their implementation and remaining device checks.


- Chat offers explicit queue, append-to-current-run, and stop-then-prioritize actions. Supplement receipts distinguish received from added to context, support withdrawal before application, and retain the same message ID when delivery is uncertain.
- Large conversations load the latest 200 messages first and page backward. Checkpoint recovery folds changes in the background while preserving drafts and concurrent run updates.
- The existing plan card uses successful evidence from the current run, with real message navigation, revision provenance, and read-only history. Older evidence offers a load action.
- Model imports preview selectable additions, updates, and offline entries with guarded undo. Unknown capabilities remain distinct from unsupported values; capability filters and explicit minimal probes are available.
- Model requests use frozen attempt and elapsed-time budgets; retries do not replay completed local tool side effects.
- Hiding the voice window retains its task; stopping is a separate action. Memory preview and runtime injection share the same budget and clipping calculation.
- Recent tool failures can offer optional navigation to known configuration or permission entries. Settings → About retains installed-build identity and diagnostic navigation.

JVM/Robolectric checks, compilation, packaging, and device acceptance are recorded separately in the [local implementation validation record](docs/research/eta-improvement-20261128/实施验收记录.md). Unmeasured device cells remain untested in the [capability matrix](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md). See also [earlier local validation](docs/MCP_ECOSYSTEM_2026-11-27.md) and the [Coolapk and public-fork comparison](docs/COOLAPK_ETA_COMPARISON_2026-11-27.md).

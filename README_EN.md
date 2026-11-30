# Eta Ultra

A system-level AI agent and voice assistant for Android: a transparent bottom capsule wired to free system speech, screen understanding, tool calling and multi-step tasks.

[Simplified Chinese](README.md) · [Latest](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Issues](https://github.com/q3330576893/Eta-por-ultra/issues)

## Download

<!-- release-info:start -->
**Latest stable release: [3.5.8.35](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.8.35)** · Android 13+ · ARM64

[Download signed Release APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [All releases](https://github.com/q3330576893/Eta-por-ultra/releases) · [Release notes](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.8.35)

Source: [`103bd7b`](https://github.com/q3330576893/Eta-por-ultra/commit/103bd7b8eca3bb1c903f3a37dd0aad46846f3bcd) · versionCode `2026112335`

SHA-256: `737ba3e737b61bbd8f08a302b50de38a6a3bed137ae195e4e37fed1457977e38`
<!-- release-info:end -->

Install `Eta-Ultra.apk` directly. The release keeps application ID `io.github.mangi.eta`; in-place upgrades depend on that ID, the signing certificate and an increasing `versionCode`.

Requires Android 13+ / ARM64. Configure a model provider in the app first; enable speech, accessibility, overlay and Root/LSPosed as needed.

## Capabilities

The **3.5.9 series** refines the native interface across MCP, model management, chat and settings. The release pipeline updates the download panel with the signed build version, source commit and checksum.

- Neutral surfaces and the chosen accent unify cards, controls and text while retaining dynamic colors, dark mode, pure black and blur preferences.
- MCP puts saved connections first and orders setup, authentication, checks and tool access around the task. Historical catalogs remain distinct from live connection state.
- Model names, IDs and capability labels wrap naturally. Actions move below the details on narrow screens or with larger fonts; imports show old and new values separately.
- Primary chat and settings actions use consistent touch targets, and receipts separate the original message, status and available actions.

See the [native design brief](docs/design/20261130-native-ui.md) and [UI validation record](docs/design/20261130-native-ui-validation.md) for scope and evidence. The core 3.5.8 features below are retained; the [24-ticket implementation ledger](docs/research/eta-improvement-20261128/README.md) records their implementation and remaining device checks.

- Chat offers explicit queue, append-to-current-run, and stop-then-prioritize actions. Supplement receipts distinguish received from added to context, support withdrawal before application, and retain the same message ID when delivery is uncertain.
- Large conversations load the latest 200 messages first and page backward. Checkpoint recovery folds changes in the background while preserving drafts and concurrent run updates.
- The existing plan card uses successful evidence from the current run, with real message navigation, revision provenance, and read-only history. Older evidence offers a load action.
- Model imports preview selectable additions, updates, and offline entries with guarded undo. Unknown capabilities remain distinct from unsupported values; capability filters and explicit minimal probes are available.
- Model requests use frozen attempt and elapsed-time budgets; retries do not replay completed local tool side effects.
- Hiding the voice window retains its task; stopping is a separate action. Memory preview and runtime injection share the same budget and clipping calculation.
- Recent tool failures can offer optional navigation to known configuration or permission entries. Settings → About retains installed-build identity and diagnostic navigation.

JVM/Robolectric checks, compilation, packaging, and device acceptance are recorded separately in the [local implementation validation record](docs/research/eta-improvement-20261128/实施验收记录.md). Unmeasured device cells remain untested in the [capability matrix](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md). See also [earlier local validation](docs/MCP_ECOSYSTEM_2026-11-27.md) and the [Coolapk and public-fork comparison](docs/COOLAPK_ETA_COMPARISON_2026-11-27.md).

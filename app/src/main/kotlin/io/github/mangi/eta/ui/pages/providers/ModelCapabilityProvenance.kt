package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource

/**
 * Where a model capability value originated.  Ordered by descending trust:
 * a measured value is more reliable than a manual override, which is more
 * reliable than a server catalog entry, and so on.
 *
 * The [priority] is used by [CapabilitySource.highest] to resolve conflicts
 * when multiple sources claim the same capability.
 */
internal enum class CapabilitySource(
    val priority: Int,
    val displayLabel: String,
) {
    /** 实测 — capability confirmed by an actual probe / test call. */
    MEASURED(5, "实测"),

    /** 手动设置 — user explicitly overrode the value. */
    MANUAL(4, "手动设置"),

    /** 服务端目录 — value came from the remote model catalog. */
    SERVER_CATALOG(3, "服务端目录"),

    /** 官方声明 — value declared in the provider's official documentation. */
    OFFICIAL_DECLARATION(2, "官方声明"),

    /** 推断 — value inferred from naming conventions or heuristics. */
    INFERENCE(1, "推断");

    companion object {
        /**
         * Returns the source with the highest [priority] among the non-null
         * candidates.  Ties resolve to the first-declared source.  Returns
         * `null` when all candidates are `null`.
         */
        fun highest(vararg sources: CapabilitySource?): CapabilitySource? =
            sources.filterNotNull().maxByOrNull { it.priority }
    }
}

/**
 * Tri-state capability value: `true` / `false` / `unknown`.
 *
 * [UNKNOWN] means the metadata is absent (null or missing field).  It is
 * **neither** true **nor** false — the UI must display "未知" rather than
 * silently guessing.
 */
internal enum class CapabilityTriState { TRUE, FALSE, UNKNOWN }

/**
 * Provenance of a single capability for a single model: the tri-state value
 * and the [CapabilitySource] it came from.  When [value] is [CapabilityTriState.UNKNOWN],
 * [source] may be non-null (the source is known even though the value is not),
 * or null (the source itself is unknown).
 */
internal data class CapabilityProvenance(
    val value: CapabilityTriState,
    val source: CapabilitySource?,
)

/** Capability fields that [capabilityProvenance] can inspect. */
internal enum class CapabilityField(val label: String) {
    VISION("视觉"),
    REASONING("推理"),
    TOOLS("工具调用"),
    STRUCTURED_OUTPUT("结构化输出"),
}

/**
 * Pure function: determine the provenance of [field] for [model].
 *
 * Rules (mirroring [Model]'s own effective-* getters but expressed as a
 * standalone JVM-testable function):
 *
 * - **vision**: uses [Model.effectiveVision] and [Model.visionCapabilitySource].
 *   When [Model.visionOverride] is non-null the source is [CapabilitySource.MANUAL];
 *   otherwise the source is the mapped [Model.visionMetadataSource] or [Model.source].
 *   When [Model.effectiveVision] is null the value is [CapabilityTriState.UNKNOWN].
 *
 * - **reasoning**: uses [Model.effectiveReasoning].  Source is the mapped
 *   [Model.source].  Null → [CapabilityTriState.UNKNOWN].
 *
 * - **tools**: uses [Model.toolCall] directly (no override mechanism).
 *   Source is the mapped [Model.source].  Null → [CapabilityTriState.UNKNOWN].
 *
 * - **structuredOutput**: uses [Model.structuredOutput] directly.
 *   Source is the mapped [Model.source].  Null → [CapabilityTriState.UNKNOWN].
 *
 * Missing metadata is **never** coerced to true or false.
 */
internal fun capabilityProvenance(model: Model, field: CapabilityField): CapabilityProvenance = when (field) {
    CapabilityField.VISION -> {
        val effective = model.effectiveVision
        CapabilityProvenance(
            value = when (effective) {
                true -> CapabilityTriState.TRUE
                false -> CapabilityTriState.FALSE
                null -> CapabilityTriState.UNKNOWN
            },
            source = model.visionCapabilitySource?.toCapabilitySource(model.isBuiltIn),
        )
    }
    CapabilityField.REASONING -> {
        val effective = model.effectiveReasoning
        CapabilityProvenance(
            value = when (effective) {
                true -> CapabilityTriState.TRUE
                false -> CapabilityTriState.FALSE
                null -> CapabilityTriState.UNKNOWN
            },
            source = when {
                effective == null -> null
                model.reasoningOverride != null -> CapabilitySource.MANUAL
                else -> model.source.toCapabilitySource(model.isBuiltIn)
            },
        )
    }
    CapabilityField.TOOLS -> {
        val value = model.toolCall
        CapabilityProvenance(
            value = when (value) {
                true -> CapabilityTriState.TRUE
                false -> CapabilityTriState.FALSE
                null -> CapabilityTriState.UNKNOWN
            },
            source = if (value == null) null else model.source.toCapabilitySource(model.isBuiltIn),
        )
    }
    CapabilityField.STRUCTURED_OUTPUT -> {
        val value = model.structuredOutput
        CapabilityProvenance(
            value = when (value) {
                true -> CapabilityTriState.TRUE
                false -> CapabilityTriState.FALSE
                null -> CapabilityTriState.UNKNOWN
            },
            source = if (value == null) null else model.source.toCapabilitySource(model.isBuiltIn),
        )
    }
}

/**
 * Display label for a [CapabilitySource], suitable for inline UI text.
 * Falls back to the enum name when the source is null (unknown).
 */
internal fun CapabilitySource?.displayLabelOrNull(): String? = this?.displayLabel

/**
 * Display label for a [CapabilityProvenance] value: "支持" / "不支持" / "未知".
 */
internal fun CapabilityTriState.displayLabel(): String = when (this) {
    CapabilityTriState.TRUE -> "支持"
    CapabilityTriState.FALSE -> "不支持"
    CapabilityTriState.UNKNOWN -> "未知"
}

/** Maps [ModelSource] to [CapabilitySource]; `null` stays `null` (unknown). */
private fun ModelSource?.toCapabilitySource(isBuiltIn: Boolean = false): CapabilitySource? = when (this) {
    ModelSource.MANUAL -> CapabilitySource.MANUAL
    ModelSource.REMOTE -> CapabilitySource.SERVER_CATALOG
    ModelSource.CATALOG -> if (isBuiltIn) CapabilitySource.OFFICIAL_DECLARATION else CapabilitySource.SERVER_CATALOG
    null -> null
}

package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

// ── 任务状态卡（eta-task / eta-status） ─────────────────────────────────

/** 单个任务步骤的状态。 */
@Serializable
internal enum class TaskStepState {
    Pending,
    Running,
    Completed,
    Failed,
}

/** 任务卡中的一行步骤。 */
@Immutable
@Serializable
internal data class TaskStepSpec(
    val title: String,
    val detail: String? = null,
    val state: TaskStepState = TaskStepState.Pending,
)

/** 任务状态与进度卡模型。 */
@Immutable
@Serializable
internal data class TaskStatusSpec(
    val title: String,
    val summary: String? = null,
    val status: TaskStepState = TaskStepState.Running,
    val progress: Float? = null,
    val steps: List<TaskStepSpec> = emptyList(),
)

// ── 交互表单卡（eta-ui / eta-form） ────────────────────────────────────

/** 表单控件类型。 */
@Serializable
internal enum class UiControlKind {
    Radio,
    Checkbox,
    Segmented,
    Slider,
    TextInput,
    Link,
}

/** 单选/复选/分段控件的一个选项。 */
@Immutable
@Serializable
internal data class UiOptionSpec(
    val value: String,
    val label: String,
    val description: String? = null,
)

/** 单个表单控件描述。 */
@Immutable
@Serializable
internal data class UiControlSpec(
    val id: String,
    val kind: UiControlKind,
    val label: String,
    val description: String? = null,
    val required: Boolean = false,
    val options: List<UiOptionSpec> = emptyList(),
    val defaultValue: String? = null,
    val defaultValues: List<String> = emptyList(),
    val min: Float = 0f,
    val max: Float = 100f,
    val step: Float = 1f,
    val unit: String? = null,
    val placeholder: String? = null,
    val multiline: Boolean = false,
    val url: String? = null,
    val buttonText: String? = null,
)

/** 交互表单整体模型。 */
@Immutable
@Serializable
internal data class InteractiveUiSpec(
    val id: String? = null,
    val title: String? = null,
    val description: String? = null,
    val submitLabel: String? = null,
    val controls: List<UiControlSpec>,
)

// ── 可编辑写作文档卡（eta-doc / eta-writing / eta-document） ────────────

/** 文档体裁，只影响标题徽标文案，不参与解析分流。 */
@Serializable
internal enum class DocumentBlockKind {
    Article,
    Email,
    Outline,
    Notes,
    CodeDoc,
    Generic,
}

/** 可编辑写作文档模型。 */
@Immutable
@Serializable
internal data class DocumentBlockSpec(
    val id: String? = null,
    val title: String,
    val kind: DocumentBlockKind = DocumentBlockKind.Generic,
    val content: String,
    val summary: String? = null,
    val editable: Boolean = true,
)

// ── 交互宿主与状态存储（TaskBlockModels 侧，不改动聊天状态层） ────────────

/**
 * 富 Markdown 交互宿主：把消息流内的卡片交互（表单提交/回填、文档修订同步/发回润色）
 * 接到外层聊天界面，避免改动上游状态层与数据库结构。
 */
@Immutable
internal data class RichMarkdownInteractionHost(
    val onSendPrompt: (String) -> Unit,
    val onFillInput: (String) -> Unit,
    val revisionStore: DocumentRevisionStore,
    val formStateStore: InteractiveFormStateStore,
)

internal val LocalRichMarkdownHost = compositionLocalOf<RichMarkdownInteractionHost?> { null }
internal val LocalMarkdownMessageId = compositionLocalOf<String?> { null }

/** 由消息 id + 块 id（或块偏移）生成稳定的卡片键。 */
internal fun buildRichBlockKey(
    messageId: String?,
    blockId: String?,
    offset: Int,
): String {
    val msgPart = messageId?.takeIf { it.isNotBlank() } ?: "anon"
    val idPart = blockId?.takeIf { it.isNotBlank() } ?: "offset_$offset"
    return "$msgPart::$idPart"
}

@Immutable
internal data class DocumentRevisionState(
    val content: String,
    val edited: Boolean,
)

/**
 * 会话级写作文档修订存储：用 Compose Snapshot Map 记录修改后的全文，
 * 让列表卡片与全屏编辑页实时同步且滚动回收后不丢失。
 */
internal class DocumentRevisionStore {
    private val revisions = mutableStateMapOf<String, DocumentRevisionState>()

    fun getContent(docKey: String, initialContent: String): String =
        revisions[docKey]?.content ?: initialContent

    fun isEdited(docKey: String): Boolean =
        revisions[docKey]?.edited == true

    fun saveRevision(docKey: String, initialContent: String, newContent: String) {
        if (newContent == initialContent) {
            revisions.remove(docKey)
        } else {
            revisions[docKey] = DocumentRevisionState(content = newContent, edited = true)
        }
    }

    fun resetRevision(docKey: String) {
        revisions.remove(docKey)
    }
}

/**
 * 纯逻辑撤销/重做历史栈（供编辑页与单元测试使用）。
 */
internal class DocumentEditHistory(
    initialText: String,
    private val maxEntries: Int = 50,
) {
    private val history = ArrayDeque<String>().apply { addLast(initialText) }
    private var cursor = 0

    val current: String get() = history.elementAt(cursor)
    val original: String get() = history.first()
    val canUndo: Boolean get() = cursor > 0
    val canRedo: Boolean get() = cursor < history.size - 1

    fun commit(nextText: String) {
        if (nextText == current) return
        while (history.size - 1 > cursor) {
            history.removeLast()
        }
        history.addLast(nextText)
        if (history.size > maxEntries.coerceAtLeast(2)) {
            history.removeFirst()
        }
        cursor = history.size - 1
    }

    fun undo(): String {
        if (canUndo) cursor -= 1
        return current
    }

    fun redo(): String {
        if (canRedo) cursor += 1
        return current
    }
}

@Immutable
internal data class SubmittedFormRecord(
    val values: Map<String, List<String>>,
    val summaryText: String,
)

/** 会话级表单提交记录：已提交的表单折叠为紧凑态，可再次展开修改。 */
internal class InteractiveFormStateStore {
    private val submitted = mutableStateMapOf<String, SubmittedFormRecord>()

    fun getSubmitted(formKey: String): SubmittedFormRecord? = submitted[formKey]

    fun markSubmitted(formKey: String, record: SubmittedFormRecord) {
        submitted[formKey] = record
    }

    fun clearSubmitted(formKey: String) {
        submitted.remove(formKey)
    }
}

/**
 * 将表单交互结果与文档润色请求整理成清晰可读的自然语言文本。
 */
internal object RichInteractionFormatter {
    fun formatFormSubmission(
        spec: InteractiveUiSpec,
        answers: Map<String, List<String>>,
    ): String = buildString {
        val header = spec.title?.trim()?.takeIf { it.isNotEmpty() }
        if (header != null) {
            append(header)
            append('\n')
        }
        var wroteAny = false
        for (control in spec.controls) {
            val rawValues = answers[control.id].orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (rawValues.isEmpty()) continue

            val formattedValue = when (control.kind) {
                UiControlKind.Radio, UiControlKind.Segmented, UiControlKind.Checkbox -> {
                    val labelMap = control.options.associate { it.value to it.label }
                    rawValues.joinToString("、") { v -> labelMap[v] ?: v }
                }
                UiControlKind.Slider -> {
                    val numText = formatSliderNumber(rawValues.first())
                    val unit = control.unit?.trim()?.takeIf { it.isNotEmpty() }
                    if (unit != null) "$numText $unit" else numText
                }
                UiControlKind.TextInput -> rawValues.first()
                UiControlKind.Link -> null
            } ?: continue
            if (wroteAny) append('\n')
            append("- ")
            append(control.label)
            append("：")
            append(formattedValue)
            wroteAny = true
        }
    }.trim()

    fun formatDocumentFollowUpPrompt(
        title: String,
        revisedContent: String,
    ): String = buildString {
        append("请基于我修改后的《")
        append(title.ifBlank { "文档" })
        append("》继续润色完善：\n\n")
        append(revisedContent.trim())
    }

    fun countDocumentCharacters(text: String): Int =
        text.count { !it.isWhitespace() }

    private fun formatSliderNumber(raw: String): String {
        val f = raw.toFloatOrNull() ?: return raw
        if (!f.isFinite()) return raw
        val rounded = f.roundToInt()
        return if (abs(f - rounded) < 0.001f) {
            rounded.toString()
        } else {
            ((f * 100f).roundToInt() / 100f).toString()
        }
    }
}

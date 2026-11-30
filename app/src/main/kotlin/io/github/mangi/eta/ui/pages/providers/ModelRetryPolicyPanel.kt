package io.github.mangi.eta.ui.pages.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.ModelRetryPolicy
import io.github.mangi.eta.agent.model.ModelRetryPolicyStore
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Which field a validation problem belongs to; order is the display order in the panel. */
internal enum class RetryField { MAX_ATTEMPTS, BASE_DELAY, MAX_DELAY, TOTAL_BUDGET }

/** Raw text the user typed. Kept as strings so partial input never silently becomes a number. */
internal data class RetryRawInput(
    val maxAttempts: String = "",
    val baseDelayMs: String = "",
    val maxDelayMs: String = "",
    val totalBudgetMs: String = "",
)

/** A single validation problem: the field, and whether the message names a field label (needs a format arg). */
internal data class RetryValidationError(val field: RetryField, val messageKey: RetryValidationMessage)

internal enum class RetryValidationMessage { EMPTY, ATTEMPTS_RANGE, DELAY_RANGE, BUDGET_RANGE, MAX_BELOW_BASE }

/** Sealed outcome so JVM tests can assert on it without Compose or Android resources. */
internal sealed interface RetryValidationResult {
    /** All four fields parse; [policy] is what the store will persist after normalized(). */
    data class Valid(val policy: ModelRetryPolicy) : RetryValidationResult

    /** At least one field is unusable; [errors] is in display order and never empty. */
    data class Invalid(val errors: List<RetryValidationError>) : RetryValidationResult
}

/**
 * Pure validator for the four retry inputs. Rules mirror [ModelRetryPolicy.normalized] but are stricter
 * on purpose: the store clamps, the UI refuses, so the user always sees what will actually be saved.
 *
 * - attempts: integer 0..ModelRetryPolicy.MAX_ATTEMPTS, including the first request;
 *   zero disables automatic replay, so both 0 and 1 still send the initial request
 * - base/max delay: integer 0..60000
 * - total budget: integer 1000..3600000
 * - max delay must be >= base delay
 */
internal fun validateRetryInput(raw: RetryRawInput): RetryValidationResult {
    val errors = mutableListOf<RetryValidationError>()

    fun parse(text: String): Long? = text.trim().takeIf(String::isNotEmpty)?.toLongOrNull()

    val attempts = parse(raw.maxAttempts)
    val base = parse(raw.baseDelayMs)
    val max = parse(raw.maxDelayMs)
    val budget = parse(raw.totalBudgetMs)

    when {
        attempts == null -> errors += RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.EMPTY)
        attempts < 0 || attempts > ModelRetryPolicy.MAX_ATTEMPTS -> errors += RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.ATTEMPTS_RANGE)
    }
    when {
        base == null -> errors += RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.EMPTY)
        base < 0 || base > MAX_RETRY_DELAY_MS -> errors += RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.DELAY_RANGE)
    }
    when {
        max == null -> errors += RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.EMPTY)
        max < 0 || max > MAX_RETRY_DELAY_MS -> errors += RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.DELAY_RANGE)
        base != null && max < base -> errors += RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.MAX_BELOW_BASE)
    }
    when {
        budget == null -> errors += RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.EMPTY)
        budget < MIN_RETRY_BUDGET_MS || budget > MAX_RETRY_BUDGET_MS -> errors += RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.BUDGET_RANGE)
    }

    if (errors.isNotEmpty()) return RetryValidationResult.Invalid(errors)

    return RetryValidationResult.Valid(
        ModelRetryPolicy(
            maxAttempts = requireNotNull(attempts).toInt(),
            baseDelayMs = requireNotNull(base),
            maxDelayMs = requireNotNull(max),
            totalBudgetMs = requireNotNull(budget),
        ).normalized(),
    )
}

/** Rendered text of a loaded policy back into the four fields, so reopening the dialog shows what is saved. */
internal fun ModelRetryPolicy.toRawInput(): RetryRawInput = RetryRawInput(
    maxAttempts = maxAttempts.toString(),
    baseDelayMs = baseDelayMs.toString(),
    maxDelayMs = maxDelayMs.toString(),
    totalBudgetMs = totalBudgetMs.toString(),
)

/**
 * Worst-case wall-clock the retry layer can spend on backoff: sum of retryDelayMs(1..maxRetries),
 * capped by the total budget (the runtime stops once the budget is exhausted). Pure, JVM-testable.
 */
internal fun estimatedRetryWaitMs(policy: ModelRetryPolicy): Long {
    val normalized = policy.normalized()
    var total = 0L
    for (retry in 1..normalized.maxRetries) {
        total += normalized.retryDelayMs(retry)
        if (total >= normalized.totalBudgetMs) return normalized.totalBudgetMs
    }
    return total.coerceAtMost(normalized.totalBudgetMs)
}

/** "2 s" / "14 s" / "1.5 min" — compact and locale-neutral; ms stays visible under 1 s. */
internal fun formatRetryDuration(ms: Long): String = when {
    ms < 1_000L -> "$ms ms"
    ms < 60_000L -> {
        val seconds = ms / 1_000L
        val remainder = ms % 1_000L
        if (remainder == 0L) "$seconds s" else String.format(java.util.Locale.ROOT, "%.1f s", ms / 1_000.0)
    }
    ms < 3_600_000L -> {
        val minutes = ms / 60_000L
        val remainder = ms % 60_000L
        if (remainder == 0L) "$minutes min" else String.format(java.util.Locale.ROOT, "%.1f min", ms / 60_000.0)
    }
    else -> String.format(java.util.Locale.ROOT, "%.1f h", ms / 3_600_000.0)
}

internal const val MAX_RETRY_DELAY_MS = 60_000L
internal const val MIN_RETRY_BUDGET_MS = 1_000L
internal const val MAX_RETRY_BUDGET_MS = 3_600_000L

/** What the panel reports back after a save attempt; [synced] is tri-state because syncToRemotePreferences returns Boolean (never null, but the caller treats null as unsynced). */
internal enum class RetrySaveStatus { NONE, SAVED_SYNCED, SAVED_UNSYNCED, SAVE_FAILED }

@Composable
internal fun rememberRetryInputState(): RetryInputState = rememberSaveable(saver = RetryInputState.Saver) { RetryInputState() }

/** Holder for the four text fields plus the last save status, all saveable across rotation. */
internal class RetryInputState {
    var raw by mutableStateOf(RetryRawInput())
    var status by mutableStateOf(RetrySaveStatus.NONE)

    companion object {
        val Saver = listSaver<RetryInputState, String>(
            save = { state ->
                listOf(
                    state.raw.maxAttempts, state.raw.baseDelayMs, state.raw.maxDelayMs, state.raw.totalBudgetMs,
                    state.status.name,
                )
            },
            restore = { values ->
                RetryInputState().apply {
                    if (values.size == 5) {
                        raw = RetryRawInput(values[0], values[1], values[2], values[3])
                        status = runCatching { RetrySaveStatus.valueOf(values[4]) }.getOrDefault(RetrySaveStatus.NONE)
                    }
                }
            },
        )
    }
}

/**
 * Compact retry policy editor embedded in the model edit dialog.
 *
 * Loads the saved policy once, lets the user edit the four numeric fields, shows the normalized effective
 * values and the estimated worst-case wait, and on save calls [ModelRetryPolicyStore.save] then
 * [RuntimeConfigRepository.syncToRemotePreferences]. A false sync result is surfaced as "未同步", never
 * swallowed. Save is disabled while any field is invalid; the reason is shown under the offending field.
 *
 * This panel is global (one policy for all models) but lives in the model dialog because that is where
 * users look when a model keeps failing; the summary says so explicitly.
 */
@Composable
internal fun ModelRetryPolicyPanel(
    state: RetryInputState,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // 只加载一次：数值输入框不编辑「关闭开关」，保存时把开关原样带回去，
    // 否则单独关掉自动重试后再改数字，会被默认值静默重新打开。
    val savedPolicy = remember { ModelRetryPolicyStore.load().normalized() }

    // Load once per dialog open; a saved policy from another entry point is reflected on reopen.
    if (!loaded) {
        if (state.raw == RetryRawInput()) {
            state.raw = savedPolicy.toRawInput()
        }
        loaded = true
    }

    val validation = remember(state.raw) { validateRetryInput(state.raw) }
    val effective = (validation as? RetryValidationResult.Valid)?.policy?.copy(enabled = savedPolicy.enabled)
    val errorFor: @Composable (RetryField) -> String? = { field ->
        (validation as? RetryValidationResult.Invalid)?.errors?.firstOrNull { it.field == field }?.let { problem ->
            retryValidationMessage(problem)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.model_settings_retry_title),
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.model_settings_retry_summary),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        RetryNumberField(
            label = stringResource(R.string.model_settings_retry_max_attempts),
            value = state.raw.maxAttempts,
            onValueChange = { state.raw = state.raw.copy(maxAttempts = it); state.status = RetrySaveStatus.NONE },
            error = errorFor(RetryField.MAX_ATTEMPTS),
            enabled = enabled && !saving,
        )
        RetryNumberField(
            label = stringResource(R.string.model_settings_retry_base_delay),
            value = state.raw.baseDelayMs,
            onValueChange = { state.raw = state.raw.copy(baseDelayMs = it); state.status = RetrySaveStatus.NONE },
            error = errorFor(RetryField.BASE_DELAY),
            enabled = enabled && !saving,
        )
        RetryNumberField(
            label = stringResource(R.string.model_settings_retry_max_delay),
            value = state.raw.maxDelayMs,
            onValueChange = { state.raw = state.raw.copy(maxDelayMs = it); state.status = RetrySaveStatus.NONE },
            error = errorFor(RetryField.MAX_DELAY),
            enabled = enabled && !saving,
        )
        RetryNumberField(
            label = stringResource(R.string.model_settings_retry_total_budget),
            value = state.raw.totalBudgetMs,
            onValueChange = { state.raw = state.raw.copy(totalBudgetMs = it); state.status = RetrySaveStatus.NONE },
            error = errorFor(RetryField.TOTAL_BUDGET),
            enabled = enabled && !saving,
        )
        if (effective != null) {
            val wait = estimatedRetryWaitMs(effective)
            Text(
                text = stringResource(
                    R.string.model_settings_retry_effective,
                    effective.effectiveMaxAttempts,
                    formatRetryDuration(effective.baseDelayMs),
                    formatRetryDuration(effective.maxDelayMs),
                    formatRetryDuration(effective.totalBudgetMs),
                ),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = if (effective.maxRetries == 0) {
                    stringResource(R.string.model_settings_retry_max_wait_none)
                } else {
                    stringResource(R.string.model_settings_retry_max_wait, formatRetryDuration(wait))
                },
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (state.raw != effective.toRawInput()) {
                Text(
                    text = stringResource(R.string.model_settings_retry_clamped),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        when (state.status) {
            RetrySaveStatus.SAVED_SYNCED -> Text(
                text = stringResource(R.string.model_settings_retry_saved_synced),
                style = MiuixTheme.textStyles.footnote2,
                color = StatusSuccess,
            )
            RetrySaveStatus.SAVED_UNSYNCED -> Text(
                text = stringResource(R.string.model_settings_retry_saved_unsynced),
                style = MiuixTheme.textStyles.footnote2,
                color = StatusError,
            )
            RetrySaveStatus.SAVE_FAILED -> Text(
                text = stringResource(R.string.model_settings_retry_save_failed),
                style = MiuixTheme.textStyles.footnote2,
                color = StatusError,
            )
            RetrySaveStatus.NONE -> Unit
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EtaTextButton(
                text = stringResource(
                    if (saving) R.string.page_saving_d70d42 else R.string.model_settings_retry_save,
                ),
                onClick = {
                    val policy = effective ?: return@EtaTextButton
                    scope.launch {
                        saving = true
                        state.status = RetrySaveStatus.NONE
                        try {
                            val stored = ModelRetryPolicyStore.save(policy.copy(enabled = savedPolicy.enabled))
                            if (!stored) {
                                state.status = RetrySaveStatus.SAVE_FAILED
                            } else {
                                val synced = RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                                state.raw = policy.toRawInput()
                                state.status = if (synced) RetrySaveStatus.SAVED_SYNCED else RetrySaveStatus.SAVED_UNSYNCED
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            state.status = RetrySaveStatus.SAVE_FAILED
                        } finally {
                            saving = false
                        }
                    }
                },
                enabled = enabled && !saving && effective != null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun retryValidationMessage(problem: RetryValidationError): String = when (problem.messageKey) {
    RetryValidationMessage.EMPTY -> stringResource(
        R.string.model_settings_retry_invalid_empty,
        stringResource(retryFieldLabel(problem.field)),
    )
    RetryValidationMessage.ATTEMPTS_RANGE -> stringResource(R.string.model_settings_retry_invalid_attempts)
    RetryValidationMessage.DELAY_RANGE -> stringResource(R.string.model_settings_retry_invalid_delay)
    RetryValidationMessage.BUDGET_RANGE -> stringResource(R.string.model_settings_retry_invalid_budget)
    RetryValidationMessage.MAX_BELOW_BASE -> stringResource(R.string.model_settings_retry_invalid_max_below_base)
}

private fun retryFieldLabel(field: RetryField): Int = when (field) {
    RetryField.MAX_ATTEMPTS -> R.string.model_settings_retry_max_attempts
    RetryField.BASE_DELAY -> R.string.model_settings_retry_base_delay
    RetryField.MAX_DELAY -> R.string.model_settings_retry_max_delay
    RetryField.TOTAL_BUDGET -> R.string.model_settings_retry_total_budget
}

@Composable
private fun RetryNumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    enabled: Boolean,
) {
    val description = if (error != null) "$label, $error" else label
    Column(modifier = Modifier.fillMaxWidth()) {
        TextField(
            value = value,
            onValueChange = { text -> onValueChange(text.filter(Char::isDigit)) },
            label = label,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = description },
        )
        if (error != null) {
            Text(
                text = error,
                style = MiuixTheme.textStyles.footnote2,
                color = StatusError,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
    }
}

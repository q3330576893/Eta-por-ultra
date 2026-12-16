package io.github.mangi.eta.ui.pages.providers

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.CustomBodyFilter
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.StatusError
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val CUSTOM_BODY_PLACEHOLDER = "{\"temperature\": 0.7}"

/**
 * 服务商 / 模型两级「自定义请求体」编辑卡片（LazyColumn 条目版）。
 *
 * 标题固定展示三态：未设置 / 已设置 N 项 / JSON 无效；展开后是多行等宽输入框 + 实时错误提示。
 */
internal fun LazyListScope.providerCustomBodyEditor(
    customBodyJson: String,
    onCustomBodyJsonChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    @StringRes summaryRes: Int = R.string.provider_i18n_custom_body_summary,
    thinkingEnabled: Boolean = true,
    enabled: Boolean = true,
) {
    item(key = "custom_body") {
        ProviderCustomBodySection(
            customBodyJson = customBodyJson,
            onCustomBodyJsonChange = onCustomBodyJsonChange,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            summary = stringResource(summaryRes),
            thinkingEnabled = thinkingEnabled,
            enabled = enabled,
        )
    }
}

/**
 * 可嵌入任意 Column 的自定义请求体编辑区（模型编辑弹窗直接调用）。
 */
@Composable
internal fun ProviderCustomBodySection(
    customBodyJson: String,
    onCustomBodyJsonChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    summary: String = stringResource(R.string.provider_i18n_custom_body_summary),
    thinkingEnabled: Boolean = true,
    enabled: Boolean = true,
) {
    val parsed = remember(customBodyJson) { CustomBodyFilter.parseJsonObject(customBodyJson) }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f)
    val countTitle = when (parsed) {
        is CustomBodyFilter.ParseResult.Valid -> if (parsed.entries.isEmpty()) {
            stringResource(R.string.provider_i18n_custom_body_unset)
        } else {
            pluralStringResource(
                R.plurals.provider_i18n_custom_body_count,
                parsed.entries.size,
                parsed.entries.size,
            )
        }
        is CustomBodyFilter.ParseResult.Invalid ->
            stringResource(R.string.provider_i18n_custom_body_invalid_title)
    }
    val titleColor = if (parsed is CustomBodyFilter.ParseResult.Invalid) {
        BasicComponentDefaults.titleColor(color = StatusError)
    } else {
        BasicComponentDefaults.titleColor()
    }

    ProviderSection(title = stringResource(R.string.provider_i18n_custom_body)) {
        EtaPreference(
            title = countTitle,
            titleColor = titleColor,
            summary = summary,
            enabled = enabled,
            endActions = {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.rotate(chevronRotation),
                )
            },
            onClick = { onExpandedChange(!expanded) },
        )
        if (expanded) {
            val formatted = remember(parsed) {
                (parsed as? CustomBodyFilter.ParseResult.Valid)
                    ?.entries
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { CustomBodyFilter.formatJsonObject(it) }
            }
            val errorMessage = (parsed as? CustomBodyFilter.ParseResult.Invalid)
                ?.let { customBodyErrorMessage(it.error) }
            val hasThinkingKeys = (parsed as? CustomBodyFilter.ParseResult.Valid)?.hasThinkingKeys == true
            val helperText = when {
                errorMessage != null -> errorMessage
                hasThinkingKeys && !thinkingEnabled ->
                    stringResource(R.string.provider_i18n_custom_body_thinking_disabled_hint)
                hasThinkingKeys ->
                    stringResource(R.string.provider_i18n_custom_body_thinking_hint)
                else ->
                    stringResource(R.string.provider_i18n_custom_body_hint)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
            ) {
                TextField(
                    value = customBodyJson,
                    onValueChange = onCustomBodyJsonChange,
                    enabled = enabled,
                    label = CUSTOM_BODY_PLACEHOLDER,
                    useLabelAsPlaceholder = true,
                    singleLine = false,
                    textStyle = MiuixTheme.textStyles.body2.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                )
                Text(
                    text = helperText,
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (errorMessage != null) StatusError else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
                if (formatted != null && formatted != customBodyJson.trim()) {
                    Text(
                        text = stringResource(R.string.provider_i18n_custom_body_format),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = enabled) { onCustomBodyJsonChange(formatted) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/**
 * 校验错误 → 本地化文案。仅限 Composable 作用域（走 stringResource，避免持有 Context）。
 */
@Composable
internal fun customBodyErrorMessage(error: CustomBodyFilter.CustomBodyValidationError): String = when (error) {
    CustomBodyFilter.CustomBodyValidationError.TooLarge ->
        stringResource(R.string.provider_i18n_custom_body_err_too_large)
    CustomBodyFilter.CustomBodyValidationError.InvalidJson ->
        stringResource(R.string.provider_i18n_custom_body_err_invalid_json)
    CustomBodyFilter.CustomBodyValidationError.NotJsonObject ->
        stringResource(R.string.provider_i18n_custom_body_err_not_object)
    CustomBodyFilter.CustomBodyValidationError.BlankKey ->
        stringResource(R.string.provider_i18n_custom_body_err_blank_key)
    is CustomBodyFilter.CustomBodyValidationError.ProtectedKey ->
        stringResource(R.string.provider_i18n_custom_body_err_protected_key, error.key)
}

/**
 * 校验错误 → 本地化文案（非 Composable 作用域，例如「保存」按钮的校验结果）。
 */
internal fun customBodyValidationMessage(
    context: android.content.Context,
    rawJson: String,
): String? = when (val parsed = CustomBodyFilter.parseJsonObject(rawJson)) {
    is CustomBodyFilter.ParseResult.Valid -> null
    is CustomBodyFilter.ParseResult.Invalid -> customBodyErrorMessage(context, parsed.error)
}

internal fun customBodyErrorMessage(
    context: android.content.Context,
    error: CustomBodyFilter.CustomBodyValidationError,
): String = when (error) {
    CustomBodyFilter.CustomBodyValidationError.TooLarge ->
        context.getString(R.string.provider_i18n_custom_body_err_too_large)
    CustomBodyFilter.CustomBodyValidationError.InvalidJson ->
        context.getString(R.string.provider_i18n_custom_body_err_invalid_json)
    CustomBodyFilter.CustomBodyValidationError.NotJsonObject ->
        context.getString(R.string.provider_i18n_custom_body_err_not_object)
    CustomBodyFilter.CustomBodyValidationError.BlankKey ->
        context.getString(R.string.provider_i18n_custom_body_err_blank_key)
    is CustomBodyFilter.CustomBodyValidationError.ProtectedKey ->
        context.getString(R.string.provider_i18n_custom_body_err_protected_key, error.key)
}

package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.UsageDetailRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 点一下回答下方的用量小字，展开这条回答的完整数字。
 *
 * 小字只放得下「速度 · 耗时 · 输出」，而排查慢回答时真正要看的是缓存命中、首 token 延迟、
 * 工具耗时这些字段；这里按标签逐行铺开，值已经在 [UsageDetailRow] 里格式化好。
 */
@Composable
internal fun MessageUsageDialog(
    show: Boolean,
    rows: List<UsageDetailRow>,
    onDismiss: () -> Unit,
) {
    CornerScaleDialog(
        show = show,
        onDismiss = onDismiss,
        wrapContent = true,
        alignStart = true,
    ) { requestClose ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.usage_detail_title),
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            rows.forEach { row ->
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(row.labelRes),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = row.value,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            EtaTextButton(
                text = stringResource(R.string.usage_detail_close),
                onClick = requestClose,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

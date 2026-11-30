package io.github.mangi.eta.ui.screens.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.McpGatewayGuide
import io.github.mangi.eta.data.model.ConnectorCatalog
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.validateConnectorEndpoint
import io.github.mangi.eta.ui.components.EtaCard
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.EtaPreferenceDefaults
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.InlineAlert
import io.github.mangi.eta.ui.components.InlineAlertLevel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One filled action per task; secondary actions share the same quiet, wrapping control. */
@Composable
internal fun McpPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    EtaTextButton(
        text = text,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        minHeight = 48.dp,
        colors = ButtonDefaults.textButtonColorsPrimary(),
        textStyle = MiuixTheme.textStyles.body1.copy(fontSize = 16.sp),
    )
}

@Composable
internal fun McpSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    EtaTextButton(
        text = text,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        minHeight = 48.dp,
        colors = ButtonDefaults.textButtonColors(),
        textStyle = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp),
    )
}

/** Successful discovery is historical evidence, never a claim that a saved endpoint is online. */
internal fun mcpServersForDisplay(servers: List<McpServerSetting>): List<McpServerSetting> =
    servers.sortedWith(
        compareByDescending<McpServerSetting> { it.enabled }
            .thenByDescending { it.lastRefreshedAt != null },
    )

@Composable
internal fun McpServerSummaryCard(
    server: McpServerSetting,
    onClick: () -> Unit,
) {
    EtaCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaPreferenceDefaults.SidePadding)
            .padding(bottom = EtaDesign.Space.SM)
            .testTag("mcp-server-summary-${server.id}"),
        insideMargin = EtaDesign.Insets.Card,
        onClick = onClick,
        showIndication = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM)) {
            Text(
                text = server.name,
                style = MiuixTheme.textStyles.body1.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = MiuixTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
                verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.XS),
            ) {
                Text(
                    text = stringResource(
                        if (server.enabled) R.string.eta_taste_mcp_server_enabled
                        else R.string.eta_taste_mcp_server_disabled,
                    ),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 13.sp),
                    color = if (server.enabled) MiuixTheme.colorScheme.primary
                        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Text(
                    text = stringResource(R.string.mcp_server_row_summary, server.activeTools.size, server.tools.size),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 13.sp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Text(
                text = stringResource(
                    when {
                        server.lastRefreshedAt == null -> R.string.eta_taste_mcp_server_not_verified
                        server.tools.isEmpty() -> R.string.eta_taste_mcp_server_empty_catalog
                        else -> R.string.eta_taste_mcp_server_saved_catalog
                    },
                ),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 13.sp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = stringResource(R.string.eta_taste_mcp_manage_connection),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun McpFormSection(title: String, tag: String) {
    Text(
        text = title,
        style = MiuixTheme.textStyles.body1.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = EtaDesign.Space.SM).testTag(tag),
    )
}

/** UI-only fields: the owning screen retains validation, discovery, secret storage and save actions. */
@Composable
internal fun McpConnectorFormFields(
    draft: McpConnectorDraft,
    connector: ConnectorCatalog.Template?,
    working: Boolean,
    error: String?,
    onDraftChange: (McpConnectorDraft) -> Unit,
    onGuide: (ConnectorCatalog.Template) -> Unit,
) {
    val urlCheck = remember(draft.url) { validateConnectorEndpoint(draft.url.trim()) }
    val requiredNameMessage = stringResource(R.string.mcp_name_required)
    val nameError = error == requiredNameMessage
    val noteStyle = MiuixTheme.textStyles.footnote2.copy(fontSize = 13.sp)
    val noteColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
    ) {
        McpFormSection(stringResource(R.string.eta_taste_mcp_service_section), "mcp-add-service-section")
        connector?.let { selected ->
            Text(
                text = connectorSetupLabel(selected),
                style = noteStyle,
                color = MiuixTheme.colorScheme.primary,
            )
            if (selected.endpoint.isEmpty() && !selected.noConnectorNeeded) {
                InlineAlert(
                    text = stringResource(
                        if (selected.requiresGateway) R.string.mcp_discovery_gateway_required
                        else R.string.mcp_discovery_instance_required,
                    ),
                    level = InlineAlertLevel.Warning,
                )
            }
            if (selected.noConnectorNeeded) {
                InlineAlert(stringResource(R.string.mcp_discovery_local_tools_hint), level = InlineAlertLevel.Info)
            }
            if (selected.hint.isNotBlank()) Text(selected.hint, style = noteStyle, color = noteColor)
            if (selected.guideUrl.isNotBlank()) {
                McpSecondaryButton(
                    text = stringResource(R.string.mcp_discovery_guide),
                    onClick = { onGuide(selected) },
                )
            }
        }
        TextField(
            value = draft.name,
            onValueChange = { onDraftChange(draft.copy(name = it)) },
            label = stringResource(R.string.mcp_server_name),
            singleLine = true,
            enabled = !working,
            modifier = Modifier.fillMaxWidth().testTag("mcp-add-name"),
        )
        if (nameError) InlineAlert(requiredNameMessage, level = InlineAlertLevel.Error)
        TextField(
            value = draft.url,
            onValueChange = { onDraftChange(draft.copy(url = it)) },
            label = stringResource(R.string.mcp_server_url),
            singleLine = true,
            enabled = !working,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().testTag("mcp-add-endpoint"),
        )
        if (draft.url.isNotBlank()) {
            urlCheck.error?.let { InlineAlert(it, level = InlineAlertLevel.Error) }
            urlCheck.warning?.let { InlineAlert(it, level = InlineAlertLevel.Warning) }
        }
        remember(draft.url) { McpGatewayGuide.hintForEndpoint(draft.url) }?.let { hint ->
            InlineAlert(hint, level = InlineAlertLevel.Warning)
        }

        McpFormSection(stringResource(R.string.eta_taste_mcp_auth_section), "mcp-add-auth-section")
        connector?.credentialHint?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = noteStyle, color = noteColor)
        }
        TextField(
            value = draft.token,
            onValueChange = { onDraftChange(draft.withToken(it)) },
            label = stringResource(
                if (connector?.let { McpAuthorizationType.queryParameterName(it.authorization) } != null) {
                    R.string.mcp_discovery_api_key
                } else {
                    R.string.mcp_discovery_access_token
                },
            ),
            singleLine = true,
            enabled = !working,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().testTag("mcp-add-credential"),
        )
        connector?.let { McpAuthorizationType.queryParameterName(it.authorization) }?.let { parameter ->
            Text(stringResource(R.string.mcp_discovery_query_key_hint, parameter), style = noteStyle, color = noteColor)
        }

        McpFormSection(stringResource(R.string.eta_taste_mcp_verify_section), "mcp-add-verify-section")
        Text(stringResource(R.string.eta_taste_mcp_verify_hint), style = noteStyle, color = noteColor)
        error?.takeUnless { nameError }?.let { InlineAlert(it, level = InlineAlertLevel.Error) }
    }
}

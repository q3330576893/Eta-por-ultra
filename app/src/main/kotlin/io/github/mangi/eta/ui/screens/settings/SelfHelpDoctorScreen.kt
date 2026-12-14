package io.github.mangi.eta.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.core.CrashReportStore
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.Settings
import io.github.mangi.eta.data.update.EtaUltraLinks
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaCard
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.EtaExpandPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaPreferenceIcon
import io.github.mangi.eta.ui.components.EtaPreferenceColors
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 设置 → 诊断 → 自助排障与急救。
 *
 * 移植自 eta-flat v4.4.0 的 ui/screens/settings/SelfHelpDoctorScreen.kt：视觉层换成本地
 * [EtaDesign] token + [MiuixScaffoldPage] / [EtaPreferenceGroup] 体系，业务语义不变。
 * 三件事都在这一页完成：
 * 1. 一键脱敏体检：版本、机型、权限、设置摘要与崩溃摘要，密钥与路径中的用户名先脱敏；
 * 2. 体检结果可复制，用户自己决定发给谁；
 * 3. 「一键让 Eta 诊断」把同一份体检结果拼成一条用户消息，交给当前会话（没有会话就新建）。
 */
private data class DoctorFaqItem(
    val id: String,
    val titleRes: Int,
    val summaryRes: Int,
    val detailRes: Int,
)

@Composable
internal fun SelfHelpDoctorScreen(
    onStartDoctorDiagnosis: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val settings by SettingsDataStore.settingsFlow().collectAsState(initial = Settings())

    val accessibilityReady = AgentAccessibilityService.current() != null
    val overlayReady = AndroidSettings.canDrawOverlays(context)
    val batteryIgnored = runCatching {
        val pm = context.getSystemService(PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    val latestCrashFile = remember(context) {
        CrashReportStore.listReports(context).firstOrNull()
    }
    val latestCrashPreview = remember(latestCrashFile) {
        latestCrashFile?.let { file ->
            runCatching {
                file.readText(Charsets.UTF_8)
                    .lineSequence()
                    .take(18)
                    .joinToString("\n")
                    .let(::sanitizeForShare)
            }.getOrNull()
        }
    }

    // 组合期取本地化文案：点击回调里再查资源会拿到过期配置。
    val copySnapshotDoneText = stringResource(R.string.doctor_snapshot_copied_toast)
    val copiedText = stringResource(R.string.crash_copied_toast)

    val snapshot = remember(settings, accessibilityReady, overlayReady, batteryIgnored, latestCrashPreview) {
        buildDoctorSnapshot(
            context = context,
            settings = settings,
            accessibilityReady = accessibilityReady,
            overlayReady = overlayReady,
            batteryIgnored = batteryIgnored,
            latestCrashPreview = latestCrashPreview,
        )
    }

    val faqs = remember {
        listOf(
            DoctorFaqItem("a11y", R.string.doctor_faq_a11y_title, R.string.doctor_faq_a11y_summary, R.string.doctor_faq_a11y_detail),
            DoctorFaqItem("capsule", R.string.doctor_faq_capsule_title, R.string.doctor_faq_capsule_summary, R.string.doctor_faq_capsule_detail),
            DoctorFaqItem("api", R.string.doctor_faq_api_title, R.string.doctor_faq_api_summary, R.string.doctor_faq_api_detail),
            DoctorFaqItem("crash", R.string.doctor_faq_crash_title, R.string.doctor_faq_crash_summary, R.string.doctor_faq_crash_detail),
            DoctorFaqItem("capture", R.string.doctor_faq_capture_title, R.string.doctor_faq_capture_summary, R.string.doctor_faq_capture_detail),
            DoctorFaqItem("update", R.string.doctor_faq_update_title, R.string.doctor_faq_update_summary, R.string.doctor_faq_update_detail),
            DoctorFaqItem("sign", R.string.doctor_faq_sign_title, R.string.doctor_faq_sign_summary, R.string.doctor_faq_sign_detail),
            DoctorFaqItem("skill", R.string.doctor_faq_skill_title, R.string.doctor_faq_skill_summary, R.string.doctor_faq_skill_detail),
        )
    }
    var expandedFaqId by remember { mutableStateOf<String?>("a11y") }
    var snapshotExpanded by remember { mutableStateOf(false) }

    MiuixScaffoldPage(
        title = stringResource(R.string.self_help_doctor_title),
        onBack = onBack,
    ) {
        item(key = "doctor_hero") {
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDesign.Space.LG)
                    .padding(top = EtaDesign.Space.SM),
                insideMargin = EtaDesign.Insets.Card,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(EtaDesign.Size.IconSm),
                    )
                    Spacer(Modifier.width(EtaDesign.Space.SM))
                    Text(
                        text = stringResource(R.string.doctor_hero_title),
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.height(EtaDesign.Space.SM))
                Text(
                    text = stringResource(R.string.doctor_hero_desc),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(EtaDesign.Space.MD))
                EtaTextButton(
                    text = stringResource(R.string.doctor_cta_diagnose_now),
                    onClick = { onStartDoctorDiagnosis(buildDoctorPrompt(snapshot)) },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(EtaDesign.Space.SM))
                EtaTextButton(
                    text = stringResource(R.string.doctor_cta_copy_snapshot),
                    onClick = {
                        copyToClipboard(context, "Eta Ultra 体检快照", snapshot)
                        Toast.makeText(context, copySnapshotDoneText, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(EtaDesign.Space.LG))
        }

        item(key = "doctor_snapshot") {
            EtaPreferenceGroupTitle(stringResource(R.string.doctor_section_snapshot))
            EtaPreferenceGroup {
                EtaExpandPreference(
                    title = stringResource(R.string.doctor_snapshot_title),
                    expanded = snapshotExpanded,
                    summary = stringResource(R.string.doctor_snapshot_summary),
                    startAction = { EtaPreferenceIcon(Icons.Rounded.ContentCopy, tint = EtaPreferenceColors.Blue) },
                    bottomAction = if (snapshotExpanded) {
                        {
                            Text(
                                text = snapshot,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = { snapshotExpanded = !snapshotExpanded },
                )
            }
        }

        item(key = "doctor_env") {
            EtaPreferenceGroupTitle(stringResource(R.string.doctor_section_env_shortcuts))
            EtaPreferenceGroup {
                EtaArrowPreference(
                    title = stringResource(R.string.doctor_env_a11y_title),
                    summary = stringResource(
                        if (accessibilityReady) R.string.doctor_status_ok else R.string.doctor_status_inactive,
                    ),
                    startAction = { EtaPreferenceIcon(Icons.Rounded.AccessibilityNew, tint = EtaPreferenceColors.Green) },
                    onClick = {
                        runCatching { context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    },
                )
                EtaPreferenceDivider()
                EtaArrowPreference(
                    title = stringResource(R.string.doctor_env_overlay_title),
                    summary = stringResource(
                        if (overlayReady) R.string.doctor_status_ok else R.string.doctor_status_inactive,
                    ),
                    startAction = { EtaPreferenceIcon(Icons.Rounded.Layers, tint = EtaPreferenceColors.Blue) },
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                        }
                    },
                )
                EtaPreferenceDivider()
                EtaArrowPreference(
                    title = stringResource(R.string.doctor_env_battery_title),
                    summary = stringResource(
                        if (batteryIgnored) {
                            R.string.doctor_status_battery_ignored
                        } else {
                            R.string.doctor_status_battery_restricted
                        },
                    ),
                    startAction = { EtaPreferenceIcon(Icons.Rounded.BatteryFull, tint = EtaPreferenceColors.Orange) },
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    },
                )
            }
        }

        item(key = "doctor_faq") {
            EtaPreferenceGroupTitle(stringResource(R.string.doctor_section_faq_title))
            EtaPreferenceGroup {
                faqs.forEachIndexed { index, faq ->
                    val expanded = expandedFaqId == faq.id
                    EtaExpandPreference(
                        title = stringResource(faq.titleRes),
                        expanded = expanded,
                        summary = stringResource(faq.summaryRes),
                        bottomAction = if (expanded) {
                            {
                                Text(
                                    text = stringResource(faq.detailRes),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        } else {
                            null
                        },
                        onClick = { expandedFaqId = if (expanded) null else faq.id },
                    )
                    if (index < faqs.lastIndex) EtaPreferenceDivider(hasLeading = false)
                }
            }
        }

        if (latestCrashFile != null && latestCrashPreview != null) {
            item(key = "doctor_recent_crash") {
                EtaPreferenceGroupTitle(stringResource(R.string.doctor_section_recent_crash))
                EtaCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaDesign.Space.LG),
                    insideMargin = EtaDesign.Insets.Card,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = EtaPreferenceColors.Orange,
                            modifier = Modifier.size(EtaDesign.Size.IconSm),
                        )
                        Spacer(Modifier.width(EtaDesign.Space.SM))
                        Text(
                            text = latestCrashFile.name,
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(EtaDesign.Space.SM))
                    Text(
                        text = latestCrashPreview,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(EtaDesign.Space.MD))
                    EtaTextButton(
                        text = stringResource(R.string.doctor_copy_crash_bundle),
                        onClick = {
                            val bundle = runCatching {
                                CrashReportStore.buildDiagnosticBundleText(context)
                            }.getOrDefault("")
                            copyToClipboard(context, "Eta Ultra Diagnostic", sanitizeForShare(bundle))
                            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(EtaDesign.Space.LG))
            }
        }

        item(key = "doctor_support") {
            EtaPreferenceGroupTitle(stringResource(R.string.doctor_section_support))
            EtaPreferenceGroup {
                EtaArrowPreference(
                    title = stringResource(R.string.doctor_open_github_issues),
                    summary = EtaUltraLinks.ISSUES_URL,
                    startAction = { EtaPreferenceIcon(Icons.Rounded.SupportAgent, tint = EtaPreferenceColors.Blue) },
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EtaUltraLinks.ISSUES_URL)))
                        }
                    },
                )
            }
        }
    }
}

/** 剪贴板写入集中一处：所有可复制内容都先过 [sanitizeForShare]。 */
private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

/**
 * 分享前统一脱敏：先复用崩溃模块的密钥/凭据规则，再把常见用户目录里的用户名换掉。
 *
 * 崩溃摘要与诊断包都带绝对路径，直接贴到 Issue 里等于公开用户名，
 * 所以 `/Users/xxx`、`/home/xxx`、`C:\\Users\\xxx`、`/storage/emulated/0/<自定义目录>` 一律遮住。
 */
private fun sanitizeForShare(text: String): String = text
    .let(CrashReportStore::sanitizeSensitiveText)
    .replace(Regex("""(?:/Users/|/home/|/data/user/)[^/\s"'<>]+"""), "[user]")
    .replace(Regex("""([A-Za-z]:\\+Users\\+)[^\\\s"'<>]+"""), "$1[user]")
    .replace(Regex("""(/storage/emulated/0/)[^/\s"'<>]+"""), "$1[user]")

/** 体检快照：只含版本、机型、权限、设置摘要与脱敏后的崩溃摘要，不含任何密钥与聊天正文。 */
private fun buildDoctorSnapshot(
    context: Context,
    settings: Settings,
    accessibilityReady: Boolean,
    overlayReady: Boolean,
    batteryIgnored: Boolean,
    latestCrashPreview: String?,
): String = buildString {
    appendLine("- App 版本：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) / ${context.packageName}")
    appendLine("- 设备系统：${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
    appendLine("- 无障碍服务：${if (accessibilityReady) "已运行" else "未运行"}")
    appendLine("- 悬浮窗权限：${if (overlayReady) "已授权" else "未授权"}")
    appendLine("- 电池优化白名单：${if (batteryIgnored) "已忽略限制" else "可能受后台限制"}")
    appendLine("- Root 增强：${if (RootAccess.isGranted) "已授权" else "未授权/非Root"}")
    appendLine(
        "- 设置摘要：记忆${settings.memoryEnabled.onOff()} · 自动技能${settings.autoSkillsEnabled.onOff()} · " +
            "灵屏${settings.virtualScreenEnabled.onOff()} · 自动备份${settings.autoBackupEnabled.onOff()} · " +
            "定时巡检${settings.diagPatrolEnabled.onOff()}",
    )
    if (!latestCrashPreview.isNullOrBlank()) {
        appendLine("- 最近一次本地崩溃摘要：")
        appendLine("```")
        appendLine(latestCrashPreview.take(1_200))
        appendLine("```")
    }
}

private fun Boolean.onOff(): String = if (this) "开" else "关"

/** 诊断消息：把快照包进一条可直接发送的用户消息，交给 eta-ultra-doctor 技能接手。 */
private fun buildDoctorPrompt(snapshot: String): String = buildString {
    appendLine("\$eta-ultra-doctor 请根据以下本地脱敏环境快照帮我自检与排障：")
    appendLine(snapshot)
    appendLine()
    appendLine("如果你需要了解我具体遇到了什么问题，请用 ask_user_question 弹出选项让我点选分支后再给出精准步骤。")
}

package io.github.mangi.eta.ui.screens.crash

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.mangi.eta.R
import io.github.mangi.eta.core.CrashReportStore
import io.github.mangi.eta.ui.MainActivity

/**
 * 崩溃反馈页（纯原生 View，零 Compose），运行在独立 :crash 进程。
 *
 * 主进程崩溃退出后由 [CrashReportStore] 拉起，展示本地诊断报告并提供
 * 「复制堆栈 / 分享 / 复制完整报告 / 重启应用」操作。即便 Compose 运行时本身崩溃，
 * 这里也能正常显示。
 *
 * 稳定性约定：
 * - Intent extras 全部可缺失，空值走兜底文案；
 * - 页面主体放在 ScrollView 里，报告正文自身可滚动，长内容不会被裁掉；
 * - 整页构建失败时退回最小可复制视图，绝不在崩溃页上再崩一次。
 */
class CrashReportActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 通知可能不存在（权限关闭/已被取消），失败忽略。
        runCatching { CrashReportStore.dismissCrashNotification(this) }

        val fileName = readExtra(CrashReportStore.EXTRA_REPORT_FILE_NAME)
        val headline = readExtra(CrashReportStore.EXTRA_ERROR_HEADLINE)
        val logPath = readExtra(CrashReportStore.EXTRA_LOG_PATH)
            ?: runCatching { CrashReportStore.resolveDisplayLogPath(this, fileName) }.getOrDefault("")
        val reportText = runCatching { CrashReportStore.buildReportBody(this, fileName, headline) }
            .getOrDefault("")
            .ifBlank { getString(R.string.crash_page_default_headline) }

        // 三层兜底：完整页 → 极简可复制页 → 纯文本，任何一层失败都还有下一层。
        val content = runCatching { buildContentView(headline, logPath, reportText) }.getOrNull()
        if (content != null) {
            runCatching { setContentView(content) }.onFailure {
                runCatching { setContentView(buildFallbackView(reportText)) }
            }
        } else {
            runCatching { setContentView(buildFallbackView(reportText)) }
        }
    }

    /** extras 全部按可缺失处理：拿不到、空串都返回 null，交给上层兜底。 */
    private fun readExtra(key: String): String? =
        runCatching { intent?.getStringExtra(key)?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun buildContentView(headline: String?, logPath: String, reportText: String): View {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val bgColor = if (isDark) Color.parseColor("#0E0F12") else Color.parseColor("#F6F7F9")
        val cardColor = if (isDark) Color.parseColor("#181A20") else Color.WHITE
        val textPrimary = if (isDark) Color.parseColor("#F3F4F6") else Color.parseColor("#111827")
        val textSecondary = if (isDark) Color.parseColor("#9CA3AF") else Color.parseColor("#6B7280")
        val accent = Color.parseColor("#2563EB")
        val secondaryBtnBg = if (isDark) Color.parseColor("#252830") else Color.parseColor("#EBEEF3")
        val danger = Color.parseColor("#DC2626")

        val dp = { v: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(dp(20), dp(48), dp(20), dp(28))
        }

        val titleView = TextView(this).apply {
            text = getString(R.string.crash_page_title)
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(titleView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val subtitleView = TextView(this).apply {
            text = getString(R.string.crash_page_subtitle)
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(6), 0, dp(16))
        }
        root.addView(subtitleView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 日志路径横幅（有路径才可点，点击复制）
        val hasPath = logPath.isNotBlank()
        val pathBanner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(12).toFloat()
            }
            isClickable = hasPath
            if (hasPath) {
                setOnClickListener {
                    copyAndToast(logPath, getString(R.string.crash_path_copied_toast))
                }
            }
        }
        val pathLabelView = TextView(this).apply {
            text = getString(R.string.crash_log_path_label)
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
        }
        pathBanner.addView(pathLabelView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val pathValueView = TextView(this).apply {
            text = if (hasPath) logPath else getString(R.string.crash_text_no_log_file)
            setTextColor(if (hasPath) accent else textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(0, dp(4), 0, 0)
        }
        pathBanner.addView(pathValueView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(pathBanner, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14)
        })

        // 摘要卡片：异常摘要固定在上，正文放进独立可滚动区域（长堆栈不会把按钮顶出屏幕）
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(16).toFloat()
            }
        }
        val headlineView = TextView(this).apply {
            text = headline ?: getString(R.string.crash_page_default_headline)
            setTextColor(danger)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
        }
        summaryCard.addView(headlineView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val detailScroll = ScrollView(this).apply {
            isFillViewport = true
            setPadding(0, dp(8), 0, 0)
            isVerticalScrollBarEnabled = true
        }
        val detailText = TextView(this).apply {
            text = reportText.take(6000)
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        detailScroll.addView(detailText, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        summaryCard.addView(detailScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(280)))
        root.addView(summaryCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14)
        })

        fun makeButton(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(fg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(13), dp(12), dp(13))
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(12).toFloat()
                }
                isClickable = true
                setOnClickListener { onClick() }
            }
        }

        val copyStackBtn = makeButton(getString(R.string.crash_action_copy_stack), accent, Color.WHITE) {
            copyAndToast(stackSection(reportText), getString(R.string.crash_stack_copied_toast))
        }
        root.addView(copyStackBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        val shareBtn = makeButton(getString(R.string.crash_action_share), secondaryBtnBg, textPrimary) {
            shareReport(reportText)
        }
        root.addView(shareBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        val copyAllBtn = makeButton(getString(R.string.crash_action_copy), secondaryBtnBg, textPrimary) {
            copyAndToast(reportText, getString(R.string.crash_copied_toast))
        }
        root.addView(copyAllBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        val restartBtn = makeButton(getString(R.string.crash_action_restart), secondaryBtnBg, textPrimary) {
            restartApp()
        }
        root.addView(restartBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        // 整页可滚动：小屏/大字号下按钮不会被裁掉。
        return ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bgColor)
            addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** 从完整报告里截出堆栈段；没有堆栈段（如系统级退出报告）时退化为整份报告。 */
    private fun stackSection(reportText: String): String {
        val marker = "=== Stacktrace ==="
        val start = reportText.indexOf(marker)
        if (start < 0) return reportText
        val from = start + marker.length
        val end = reportText.indexOf("=== ", from)
        val section = reportText.substring(from, if (end > from) end else reportText.length).trim()
        return section.ifEmpty { reportText }
    }

    private fun shareReport(reportText: String) {
        // FileProvider 已在 AndroidManifest + eta_file_paths.xml 配好；写临时文件失败时退化纯文本分享。
        val shareIntent = runCatching { CrashReportStore.createShareDiagnosticIntent(this, reportText) }.getOrNull()
            ?: CrashReportStore.createTextShareIntent(reportText)
        runCatching {
            startActivity(
                Intent.createChooser(shareIntent, getString(R.string.crash_action_share)).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
            )
        }.onFailure {
            Toast.makeText(this, getString(R.string.crash_share_failed), Toast.LENGTH_SHORT).show()
        }
    }

    private fun restartApp() {
        runCatching { CrashReportStore.markUnreadCrashHandled(this) }
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                },
            )
        }
        finish()
    }

    private fun copyAndToast(text: String, toastText: String) {
        CrashReportStore.copyReportToClipboard(this, text)
        runCatching { Toast.makeText(this, toastText, Toast.LENGTH_SHORT).show() }
    }

    /** 兜底视图：页面构建失败时至少保证报告可见、可选中、点击可复制。 */
    private fun buildFallbackView(body: String): View {
        val dp = { v: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
        }
        val textView = TextView(this).apply {
            text = body
            setTextColor(Color.parseColor("#F3F4F6"))
            setBackgroundColor(Color.parseColor("#0E0F12"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(20), dp(48), dp(20), dp(28))
            isClickable = true
            setOnClickListener { copyAndToast(body, getString(R.string.crash_copied_toast)) }
        }
        return ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0E0F12"))
            addView(textView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }
}

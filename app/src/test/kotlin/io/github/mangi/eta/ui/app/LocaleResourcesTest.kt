package io.github.mangi.eta.ui.app

import android.content.Context
import android.content.res.Configuration
import io.github.mangi.eta.R
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** Source resource tables include all translations; packaged locale advertisement is tested separately. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class LocaleResourcesTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun advertisedLocaleMatchesTheExistingChineseOnlyPackagingPolicy() {
        val names = mutableListOf<String>()
        context.resources.getXml(R.xml.locales_config).use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "locale") {
                    names += parser.getAttributeValue("http://schemas.android.com/apk/res/android", "name")
                }
            }
        }
        assertEquals(listOf("zh-Hans"), names)
    }

    @Test fun maintainedLocalesResolveCompleteScreenLabelsUnderCurrentBuildFilters() {
        val expected = mapOf(
            "zh-CN" to listOf("设置", "外观与主题", "当前设备", "Eta 正在运行", "天气预报"),
            "zh-SG" to listOf("设置", "外观与主题", "当前设备", "Eta 正在运行", "天气预报"),
            // The current build advertises/filters zh-Hans; traditional-region requests
            // retain the simplified fallback. Separate XML coverage checks the zh-rTW sources.
            "zh-TW" to listOf("设置", "外观与主题", "当前设备", "Eta 正在运行", "天气预报"),
            "zh-HK" to listOf("设置", "外观与主题", "当前设备", "Eta 正在运行", "天气预报"),
            "en-US" to listOf("Settings", "Appearance and theme", "Current device", "Eta is running", "Weather forecast"),
        )
        val ids = listOf(R.string.route_settings, R.string.appearance_title,
            R.string.capability_current_device, R.string.execution_title, R.string.weather_settings_title)
        expected.forEach { (locale, labels) ->
            assertEquals(locale, labels, ids.map { localizedString(locale, it) })
        }
        // Android may choose a supported fallback for an unsupported locale. Its labels must
        // still form one complete resource set, rather than a partial English/Chinese screen.
        val fallback = ids.map { localizedString("fr-FR", it) }
        org.junit.Assert.assertTrue("Unsupported locale mixed resource sets: $fallback", fallback in expected.values)
    }

    @Test fun technicalLabelsAndQuantityFormattingRemainCorrect() {
        val expected = mapOf(
            "zh-CN" to listOf("1 个模型", "2 个模型", "2 项任务正在运行，可返回 Eta 查看进度"),
            "zh-TW" to listOf("1 个模型", "2 个模型", "2 项任务正在运行，可返回 Eta 查看进度"),
            "en-US" to listOf("1 model", "2 models", "2 tasks are running. Return to Eta to view progress."),
        )
        expected.forEach { (locale, quantities) ->
            assertEquals("Skills", localizedString(locale, R.string.route_skills))
            assertEquals("API Key", localizedString(locale, R.string.speech_api_key))
            assertEquals(locale, quantities, listOf(
                localizedQuantity(locale, R.plurals.provider_models_count, 1),
                localizedQuantity(locale, R.plurals.provider_models_count, 2),
                localizedQuantity(locale, R.plurals.execution_summary, 2),
            ))
        }
        val fallback = listOf(
            localizedQuantity("fr-FR", R.plurals.provider_models_count, 1),
            localizedQuantity("fr-FR", R.plurals.provider_models_count, 2),
            localizedQuantity("fr-FR", R.plurals.execution_summary, 2),
        )
        org.junit.Assert.assertTrue("Unsupported locale mixed quantity resources: $fallback", fallback in expected.values)
    }

    @Test fun unsupportedLocaleUsesOneFallbackForLabelsAndQuantitiesTogether() {
        val resources = configured("fr-FR").resources
        val actual = listOf(R.string.route_settings, R.string.appearance_title,
            R.string.capability_current_device, R.string.execution_title, R.string.weather_settings_title)
            .map(resources::getString) + listOf(
                resources.getQuantityString(R.plurals.provider_models_count, 1, 1),
                resources.getQuantityString(R.plurals.provider_models_count, 2, 2),
                resources.getQuantityString(R.plurals.execution_summary, 2, 2),
            )
        val supported = setOf(
            listOf("设置", "外观与主题", "当前设备", "Eta 正在运行", "天气预报",
                "1 个模型", "2 个模型", "2 项任务正在运行，可返回 Eta 查看进度"),
            listOf("Settings", "Appearance and theme", "Current device", "Eta is running", "Weather forecast",
                "1 model", "2 models", "2 tasks are running. Return to Eta to view progress."),
        )
        org.junit.Assert.assertTrue("Unsupported locale mixed labels and quantities: $actual", actual in supported)
    }

    private fun localizedString(languageTag: String, resourceId: Int): String =
        configured(languageTag).resources.getString(resourceId)
    private fun localizedQuantity(languageTag: String, resourceId: Int, quantity: Int): String =
        configured(languageTag).resources.getQuantityString(resourceId, quantity, quantity)
    private fun configured(languageTag: String): Context = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(languageTag)) })
}

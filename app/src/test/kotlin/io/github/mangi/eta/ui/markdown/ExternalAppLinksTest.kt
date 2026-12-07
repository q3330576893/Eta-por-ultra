package io.github.mangi.eta.ui.markdown

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(application = EtaApp::class, sdk = [36])
class ExternalAppLinksTest {
    private val link = ExternalAppLink.parse("pinduoduo://goods/123?from=chat#detail")!!
    private val shop = ExternalAppLinkTarget("com.example.shop", "Shop")

    @Test
    fun viewIntentCarriesOnlySanitizedDataAndBrowsableCategory() {
        val intent = externalAppViewIntent(link)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(link.url, intent.dataString)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), intent.categories)
        assertEquals(0, intent.flags)
        assertNull(intent.component)
        assertNull(intent.selector)
        assertNull(intent.extras)
        assertNull(intent.clipData)
        assertNull(intent.`package`)
    }

    @Test
    fun unregisteredSchemeReportsNoHandlerAndStartsNothing() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val gateway = AndroidExternalAppLinkGateway(activity, { emptyList() }, { null })
            assertTrue(gateway.resolve(link).apps.isEmpty())
            assertNull(gateway.resolve(link).preferredPackage)
            assertFalse(gateway.open(link, shop))
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun resolvedTargetLaunchesPinnedCleanIntentAndRefusesStaleTarget() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val handlers = listOf(
                resolveInfo(activity.packageName, "Eta", exported = true),
                resolveInfo(shop.packageName, "Shop", exported = true),
            )
            val gateway = AndroidExternalAppLinkGateway(
                activity,
                { handlers },
                { shop.packageName },
            )
            val targets = gateway.resolve(link)
            // The host app is never offered as a target for its own links.
            assertEquals(listOf(shop.packageName), targets.apps.map { it.packageName })
            assertEquals(shop.packageName, targets.preferredPackage)

            assertTrue(gateway.open(link, shop))
            val launched = shadowOf(activity).nextStartedActivity!!
            assertEquals(Intent.ACTION_VIEW, launched.action)
            assertEquals(link.url, launched.dataString)
            assertEquals(shop.packageName, launched.`package`)
            assertEquals(setOf(Intent.CATEGORY_BROWSABLE), launched.categories)
            assertEquals(0, launched.flags)
            assertNull(launched.component)
            assertNull(launched.extras)

            // A handler that disappeared while the dialog was open is not launched.
            assertFalse(gateway.open(link, ExternalAppLinkTarget("com.example.gone", "Gone")))
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun targetListDropsNonExportedDuplicatesAndControlCharacters() {
        val targets = resolveExternalAppTargets(
            infos = listOf(
                resolveInfo("com.example.hidden", "Hidden", exported = false),
                resolveInfo("com.example.shop", "Sho\u0000p\u202E", exported = true),
                resolveInfo("com.example.shop", "Duplicate", exported = true),
                resolveInfo("com.example.other", "", exported = true),
                resolveInfo("io.github.mangi.eta", "Eta", exported = true),
            ),
            ownPackage = "io.github.mangi.eta",
            preferredPackage = "com.example.hidden",
            labelOf = { activity ->
                when (activity.packageName) {
                    "com.example.shop" -> "Sho\u0000p\u202E"
                    "com.example.other" -> null
                    else -> "label"
                }
            },
        )
        assertEquals(listOf("com.example.other", "com.example.shop"), targets.apps.map { it.packageName })
        // Control and bidi-formatting characters are stripped from a handler-supplied label.
        assertEquals("Shop", targets.apps.last().label)
        assertEquals("", targets.apps.first().label)
        // A preferred handler that is not an offered target never becomes an implicit target.
        assertNull(targets.preferredPackage)
    }

    @Test
    fun rememberedChoiceSurvivesControllerRecreationAndClearingKeepsAppearance() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.externalAppLinkMemory()
        val appearanceBefore = SettingsDataStore.appearanceSettingsFlow().first()
        try {
            SettingsDataStore.updateExternalAppLinkMemory { null }
            val gateway = object : ExternalAppLinkGateway {
                override fun resolve(link: ExternalAppLink) =
                    ExternalAppLinkTargets(listOf(shop), shop.packageName)

                override fun open(link: ExternalAppLink, target: ExternalAppLinkTarget) = true
            }
            ExternalAppLinkController(gateway, SettingsExternalAppLinkMemory) { 1_000 }
                .confirmed(link, shop, ExternalAppLinkChoice.ONE_DAY)

            val stored = SettingsDataStore.externalAppLinkMemory()!!
            assertTrue(ExternalAppLinkMemory.decode(stored).remembers(link.scope(shop.packageName), 1_001))
            // Only the scope is persisted; the link path, query and fragment never are.
            assertFalse(stored.contains("123"))
            assertFalse(stored.contains("from=chat"))
            assertFalse(stored.contains("detail"))

            assertEquals(
                ExternalAppLinkResult.Opened(),
                ExternalAppLinkController(gateway, SettingsExternalAppLinkMemory) { 1_001 }.clicked(link.url),
            )
            assertTrue(
                ExternalAppLinkController(gateway, SettingsExternalAppLinkMemory) {
                    1_000 + ExternalAppLinkMemory.DAY_MILLIS
                }.clicked(link.url) is ExternalAppLinkResult.Confirm,
            )

            val recreated = ExternalAppLinkController(gateway, SettingsExternalAppLinkMemory) { 1_001 }
            recreated.clear()
            assertNull(SettingsDataStore.externalAppLinkMemory())
            assertTrue(recreated.clicked(link.url) is ExternalAppLinkResult.Confirm)
            assertEquals(appearanceBefore, SettingsDataStore.appearanceSettingsFlow().first())
        } finally {
            SettingsDataStore.updateExternalAppLinkMemory { before }
        }
    }

    private fun resolveInfo(packageName: String, label: String, exported: Boolean): ResolveInfo =
        ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = "$packageName.LinkActivity"
                this.exported = exported
            }
            nonLocalizedLabel = label
        }
}

package io.github.mangi.eta.agent.display

import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * eta14：锚点 ↔ 设置仓映射的纯逻辑用例。
 * parse/format 无 Android 依赖；Store 部分用 fake scope 验证缓存一致性。
 */
@RunWith(EtaRobolectricTestRunner::class)
class VirtualScreenFloatPlacementStoreTest {

    // ------------------------------------------------------------------
    // parse
    // ------------------------------------------------------------------

    @Test
    fun parseAcceptsCanonicalForm() {
        val a = VirtualScreenFloatPlacementStore.parse("LEFT:350")
        assertNotNull(a)
        assertEquals(VirtualScreenFloatPlacement.Side.LEFT, a!!.side)
        assertEquals(0.35f, a.fraction, 1e-6f)
    }

    @Test
    fun parseIsCaseInsensitiveOnSide() {
        assertEquals(
            VirtualScreenFloatPlacement.Side.RIGHT,
            VirtualScreenFloatPlacementStore.parse("right:500")!!.side,
        )
        assertEquals(
            VirtualScreenFloatPlacement.Side.LEFT,
            VirtualScreenFloatPlacementStore.parse("LeFt:0")!!.side,
        )
    }

    @Test
    fun parseTrimsWhitespace() {
        val a = VirtualScreenFloatPlacementStore.parse("  RIGHT:250  ")
        assertNotNull(a)
        assertEquals(VirtualScreenFloatPlacement.Side.RIGHT, a!!.side)
        assertEquals(0.25f, a.fraction, 1e-6f)
    }

    @Test
    fun parseBoundaries() {
        assertEquals(0f, VirtualScreenFloatPlacementStore.parse("LEFT:0")!!.fraction, 1e-6f)
        assertEquals(1f, VirtualScreenFloatPlacementStore.parse("RIGHT:1000")!!.fraction, 1e-6f)
    }

    @Test
    fun parseRejectsMalformed() {
        assertNull(VirtualScreenFloatPlacementStore.parse(null))
        assertNull(VirtualScreenFloatPlacementStore.parse(""))
        assertNull(VirtualScreenFloatPlacementStore.parse("   "))
        assertNull(VirtualScreenFloatPlacementStore.parse("LEFT"))
        assertNull(VirtualScreenFloatPlacementStore.parse("LEFT:350:9"))
        assertNull(VirtualScreenFloatPlacementStore.parse(":350"))
        assertNull(VirtualScreenFloatPlacementStore.parse("UP:350"))
        assertNull(VirtualScreenFloatPlacementStore.parse("LEFT:abc"))
        assertNull(VirtualScreenFloatPlacementStore.parse("LEFT:-1"))
        assertNull(VirtualScreenFloatPlacementStore.parse("LEFT:1001"))
    }

    // ------------------------------------------------------------------
    // format
    // ------------------------------------------------------------------

    @Test
    fun formatRoundTripPreservesAnchor() {
        listOf(
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, 0f),
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.RIGHT, 1f),
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, 0.333f),
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.RIGHT, 0.876f),
        ).forEach { original ->
            val raw = VirtualScreenFloatPlacementStore.format(original)
            val parsed = VirtualScreenFloatPlacementStore.parse(raw)
            assertNotNull("round trip: $raw", parsed)
            assertEquals(original.side, parsed!!.side)
            assertEquals(original.normalized().fraction, parsed.normalized().fraction, 0.001f)
        }
    }

    @Test
    fun formatClampsNonFiniteFraction() {
        val raw = VirtualScreenFloatPlacementStore.format(
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, Float.NaN),
        )
        assertEquals("LEFT:500", raw)
    }

    @Test
    fun formatRoundsToPermille() {
        val raw = VirtualScreenFloatPlacementStore.format(
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.RIGHT, 0.3555f),
        )
        assertEquals("RIGHT:356", raw)
    }

    // ------------------------------------------------------------------
    // Store 缓存一致性（write → read 立即生效；seed/reset 语义）
    // ------------------------------------------------------------------

    @Test
    fun storeSeedAndRead() {
        val store = VirtualScreenSettingsAnchorStore(CoroutineScope(Dispatchers.Unconfined))
        assertFalse(store.seeded)
        assertNull(store.read())

        store.seed("RIGHT:640")
        assertTrue(store.seeded)
        val a = store.read()
        assertNotNull(a)
        assertEquals(VirtualScreenFloatPlacement.Side.RIGHT, a!!.side)
        assertEquals(0.64f, a.fraction, 1e-6f)
    }

    @Test
    fun storeSeedEmptyMeansNoAnchor() {
        val store = VirtualScreenSettingsAnchorStore(CoroutineScope(Dispatchers.Unconfined))
        store.seed("")
        assertTrue("空串代表已确认无锚点，不是未 seed", store.seeded)
        assertNull(store.read())
    }

    @Test
    fun storeWriteIsImmediatelyReadable() {
        val store = VirtualScreenSettingsAnchorStore(CoroutineScope(Dispatchers.Unconfined))
        store.seed("")
        store.write(VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, 0.42f))
        val a = store.read()
        assertNotNull(a)
        assertEquals(VirtualScreenFloatPlacement.Side.LEFT, a!!.side)
        assertEquals(0.42f, a.fraction, 1e-6f)
    }

    @Test
    fun storeResetClearsAnchor() {
        val store = VirtualScreenSettingsAnchorStore(CoroutineScope(Dispatchers.Unconfined))
        store.seed("LEFT:100")
        store.reset()
        assertTrue(store.seeded)
        assertNull(store.read())
    }
}

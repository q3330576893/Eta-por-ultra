package io.github.mangi.eta.agent.display

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Pure physical-display geometry. Window offsets are relative to [Environment.bounds], never dp. */
internal object VirtualScreenFloatPlacement {
    const val SCHEMA_VERSION = 2
    const val RESET_X = 16
    const val RESET_Y = 120

    enum class Side { LEFT, RIGHT }

    data class Anchor(val side: Side, val fraction: Float) {
        fun normalized() = copy(fraction = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0.5f)
    }

    data class Size(val width: Int, val height: Int) {
        val valid get() = width > 0 && height > 0
    }

    data class Point(val x: Int, val y: Int)

    data class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = (right - left).coerceAtLeast(0)
        val height get() = (bottom - top).coerceAtLeast(0)
        val valid get() = right > left && bottom > top
    }

    data class Insets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

    data class Environment(val bounds: Rect, val safe: Rect, val visible: Rect) {
        val valid get() = bounds.valid && safe.valid
    }

    /** systemBars and cutout are a union (max), not two additive offsets. */
    fun environment(bounds: Rect, bars: Insets, cutout: Insets, ime: Insets = Insets()): Environment {
        fun inset(i: Insets) = Rect(
            bounds.left + i.left.coerceAtLeast(0), bounds.top + i.top.coerceAtLeast(0),
            bounds.right - i.right.coerceAtLeast(0), bounds.bottom - i.bottom.coerceAtLeast(0),
        )
        val safe = inset(Insets(max(bars.left, cutout.left), max(bars.top, cutout.top),
            max(bars.right, cutout.right), max(bars.bottom, cutout.bottom)))
        val keyboard = inset(ime)
        val visible = Rect(max(safe.left, keyboard.left), max(safe.top, keyboard.top),
            minOf(safe.right, keyboard.right), minOf(safe.bottom, keyboard.bottom))
        return Environment(bounds, safe, visible.takeIf { it.valid } ?: safe)
    }

    fun toWindow(point: Point, bounds: Rect) = Point(point.x - bounds.left, point.y - bounds.top)
    fun toDisplay(point: Point, bounds: Rect) = Point(point.x + bounds.left, point.y + bounds.top)

    fun clamp(point: Point, area: Rect, size: Size) = Point(
        point.x.coerceIn(area.left, max(area.left, area.right - size.width)),
        point.y.coerceIn(area.top, max(area.top, area.bottom - size.height)),
    )

    fun project(anchor: Anchor, safe: Rect, size: Size): Point {
        val a = anchor.normalized()
        return Point(
            if (a.side == Side.LEFT) safe.left else max(safe.left, safe.right - size.width),
            safe.top + ((safe.height - size.height).coerceAtLeast(0) * a.fraction).roundToInt(),
        )
    }

    fun capture(point: Point, safe: Rect, size: Size, fallback: Anchor? = null, side: Side? = null): Anchor {
        val p = clamp(point, safe, size)
        val right = max(safe.left, safe.right - size.width)
        val selected = side ?: if (abs(p.x - safe.left) <= abs(right - p.x)) Side.LEFT else Side.RIGHT
        val travel = safe.height - size.height
        // A zero-height travel has no information about the user's fraction. Retain it.
        val fraction = if (travel > 0) (p.y - safe.top).toFloat() / travel
            else fallback?.normalized()?.fraction ?: 0.5f
        return Anchor(selected, fraction).normalized()
    }

    /** The Android adapter lives in Float; no Settings/DataStore or Android dependency here. */
    interface Store {
        fun read(): Anchor?
        fun write(anchor: Anchor)
        fun reset()
        fun resetPending(): Boolean = false
    }

    class Controller(private val store: Store, legacyX: Int, legacyY: Int) {
        private var legacy = if (store.resetPending()) Point(RESET_X, RESET_Y) else Point(legacyX, legacyY)
        var anchor: Anchor? = store.read()?.normalized()
            private set
        var environment: Environment? = null
            private set
        private var measured = false
        private data class Drag(val start: Point, val size: Size, val anchor: Anchor)
        private var drag: Drag? = null
        private var draft: Anchor? = null
        private var preview: Point? = null

        val dragging get() = drag != null

        /** Bounds may arrive before layout. Migration waits for both measured size and valid bounds. */
        fun update(next: Environment, isMeasured: Boolean) {
            if (!next.valid) return
            val old = environment
            if (old != null && (old.bounds != next.bounds || old.safe != next.safe)) cancelDrag()
            environment = next
            measured = isMeasured
        }

        private fun resolve(size: Size): Anchor? {
            anchor?.let { return it }
            val e = environment?.takeIf { it.valid } ?: return null
            if (!measured || !size.valid) return null
            val migrated = capture(toDisplay(legacy, e.bounds), e.safe, size)
            anchor = migrated
            store.write(migrated)
            return migrated
        }

        fun position(size: Size): Point? {
            val e = environment?.takeIf { it.valid } ?: return null
            if (!size.valid) return null
            val a = draft ?: resolve(size)
            val stable = if (a != null) project(a, e.safe, size) else clamp(toDisplay(legacy, e.bounds), e.safe, size)
            return toWindow(clamp(stable, e.visible, size), e.bounds)
        }

        fun beginDrag(size: Size): Boolean {
            val e = environment ?: return false
            val a = resolve(size) ?: return false
            drag = Drag(project(a, e.safe, size), size, a)
            draft = a
            preview = null
            return true
        }

        /** Use delta from canonical start, not the IME-projected top-left, so avoidance never becomes memory. */
        fun dragBy(dx: Int, dy: Int, lockSide: Boolean = false): Point? {
            val e = environment ?: return null
            val d = drag ?: return null
            val p = clamp(Point(d.start.x + dx, d.start.y + dy), e.safe, d.size)
            draft = capture(p, e.safe, d.size, d.anchor, if (lockSide) d.anchor.side else null)
            val free = if (lockSide) project(draft!!, e.safe, d.size) else p
            preview = toWindow(clamp(free, e.visible, d.size), e.bounds)
            return preview
        }

        /** Only a completed user move writes. Collapse, IME, size/config changes and hide never write. */
        fun finishDrag(): Boolean {
            val next = draft
            val changed = drag != null && next != null && next != anchor
            if (changed) {
                anchor = next
                store.write(next!!)
            }
            cancelDrag()
            return changed
        }

        fun cancelDrag() {
            drag = null
            draft = null
            preview = null
        }

        /**
         * eta14 integration: capture the anchor from an absolute window-space point
         * (the pixel path keeps driving the live window; only the UP position is
         * converted into a v2 anchor). Returns false when there is no usable
         * environment yet, in which case the caller keeps the legacy pixel write.
         */
        fun captureAt(point: Point, size: Size): Boolean {
            val e = environment?.takeIf { it.valid } ?: return false
            if (!size.valid) return false
            val previous = resolve(size) ?: return false
            val captured = capture(toDisplay(point, e.bounds), e.safe, size, previous)
            if (captured != anchor) {
                anchor = captured
                store.write(captured)
            }
            return true
        }

        fun side(): Side = (draft ?: anchor)?.side ?: Side.LEFT

        fun opposite(size: Size) {
            val a = resolve(size) ?: return
            cancelDrag()
            val next = a.copy(side = if (a.side == Side.LEFT) Side.RIGHT else Side.LEFT)
            anchor = next
            store.write(next)
        }

        /** Keep a reset tombstone until valid measured bounds can turn 16/120 into a v2 anchor. */
        fun reset() {
            cancelDrag()
            legacy = Point(RESET_X, RESET_Y)
            anchor = null
            store.reset()
        }
    }
}

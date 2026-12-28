package com.drdisagree.xmorphclock.xposed.adapter

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone
import androidx.core.view.isVisible
import com.drdisagree.xmorphclock.xposed.clock.ClockHost
import com.drdisagree.xmorphclock.xposed.clock.DepthLayer
import com.drdisagree.xmorphclock.xposed.hook.HookEnv
import com.drdisagree.xmorphclock.xposed.hook.callMethod
import com.drdisagree.xmorphclock.xposed.hook.findMethod
import com.drdisagree.xmorphclock.xposed.hook.hookAfter
import com.drdisagree.xmorphclock.xposed.hook.isVisibleOnScreen
import com.drdisagree.xmorphclock.xposed.hook.onEachPreDrawGate
import com.drdisagree.xmorphclock.xposed.prefs.ModulePrefs
import com.drdisagree.xmorphclock.xposed.report.HookReporter
import com.drdisagree.xmorphclock.xposed.signal.ClockSignals
import com.drdisagree.xmorphclock.xposed.systemui.ClockViewModelTracker
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

class ClockSectionAdapter : ClockAdapter {

    override val name = "ClockSection"

    private val binderClass: Class<*>? by lazy { HookEnv.findClass(BINDER_CLASS) }

    private val addClockViews: Method? by lazy {
        binderClass?.findMethod(ADD_CLOCK_VIEWS) { method ->
            method.parameterCount >= 2 && ViewGroup::class.java.isAssignableFrom(method.parameterTypes[1])
        }
    }

    private val cleanupClockViews: Method? by lazy {
        binderClass?.findMethod(CLEANUP_CLOCK_VIEWS) { it.parameterCount >= 2 }
    }

    private val currentClock: Field? by lazy { ClockViewModelTracker.field(CURRENT_CLOCK) }

    private val applyConstraints: Method? by lazy {
        HookEnv.findClass(SECTION_CLASS)?.findMethod(APPLY_CONSTRAINTS) { it.parameterCount == 1 }
    }

    private val constraints: ConstraintSetAccess? by lazy {
        applyConstraints?.parameterTypes?.firstOrNull()?.let { constraintSetAccess(it) }
    }

    private val slots = arrayOfNulls<View>(2)
    private var depthLayer: WeakReference<View>? = null
    private val stock = Array(2) { emptyList<WeakReference<View>>() }
    private val clockIds = IntArray(2) { View.NO_ID }
    private var active = false
    private var controller: WeakReference<Any>? = null
    private var extras = emptyList<WeakReference<View>>()
    private val hidden = WeakHashMap<View, Boolean>()
    private var lastScan = 0L
    private var scanUntil = 0L
    private var lastCancel = 0L
    private var smartspace: WeakReference<View>? = null
    private var motoViews = emptyList<WeakReference<View>>()
    private var motoDetected = false
    private var lastMotoScan = 0L
    private var lastMotoLog = 0L
    private val motoShown = WeakHashMap<View, Int>()
    private val cardLocation = IntArray(2)
    private val slotLocation = IntArray(2)
    private var watchedRoot: WeakReference<ViewGroup>? = null

    override fun isSupported(): Boolean =
        (addClockViews != null || currentClock != null) && applyConstraints != null && constraints != null

    override fun probes(): Map<String, Boolean> = linkedMapOf(
        "KeyguardClockViewBinder" to (binderClass != null),
        "addClockViews" to (addClockViews != null),
        "currentClock" to (currentClock != null),
        "cleanupClockViews" to (cleanupClockViews != null),
        "ClockSection.applyConstraints" to (applyConstraints != null),
        "ConstraintSet" to (constraints != null)
    )

    override fun install(host: ClockHost) {
        if (addClockViews == null) ClockViewModelTracker.install()
        addClockViews?.hookAfter { chain, _ ->
            HookReporter.count("addClockViews")
            val clock = chain.args.getOrNull(0) ?: return@hookAfter
            controller = WeakReference(clock)
            if (host.isEnabled) swap(host, clock)
        }
        cleanupClockViews?.hookAfter { _, _ -> detachSlots() }
        applyConstraints?.hookAfter { chain, _ ->
            HookReporter.count("applyConstraints")
            val set = chain.args.getOrNull(0) ?: return@hookAfter
            if (!host.isEnabled) {
                restore()
                return@hookAfter
            }
            if (addClockViews == null) adoptCurrentClock(host)
            if (slots.none { it?.parent != null }) controller?.get()?.let { swap(host, it) }
            constrain(set)
            slots.firstNotNullOfOrNull { it?.parent as? ViewGroup }?.let(::ensureDepthLayer)
        }
    }

    private fun adoptCurrentClock(host: ClockHost) {
        val latest = ClockViewModelTracker.flowValue(currentClock) ?: return
        if (latest === controller?.get()) return
        controller = WeakReference(latest)
        swap(host, latest)
    }

    private fun swap(host: ClockHost, controller: Any) {
        listOf(false, true).forEach { large ->
            val face = controller.callMethod(if (large) GET_LARGE_CLOCK else GET_SMALL_CLOCK) ?: return@forEach
            val main = face.callMethod(GET_VIEW) as? View ?: return@forEach
            val parent = main.parent as? ViewGroup ?: return@forEach
            val views = (face.callMethod(GET_LAYOUT)?.callMethod(GET_VIEWS) as? List<*>)
                ?.filterIsInstance<View>()
                ?.ifEmpty { null }
                ?: listOf(main)
            val index = parent.indexOfChild(main)
            val params = main.layoutParams
            val slot = slotFor(host, parent, large)
            if (main.id != View.NO_ID) clockIds[slotIndex(large)] = main.id
            (slot.parent as? ViewGroup)?.removeView(slot)
            slot.id = main.id
            slot.visibility = main.visibility
            views.forEach { (it.parent as? ViewGroup)?.removeView(it) }
            if (params != null) {
                parent.addView(slot, index.coerceIn(0, parent.childCount), params)
            } else {
                parent.addView(slot, index.coerceIn(0, parent.childCount))
            }
            stock[slotIndex(large)] = (listOf(main) + (views - main)).map { WeakReference(it) }
            HookReporter.count(if (large) "swapLarge" else "swapSmall")
            scanUntil = SystemClock.uptimeMillis() + SCAN_WINDOW_MS
            watchExtras(host, parent)
            ensureDepthLayer(parent)
        }
        if (!active) {
            active = true
            HookReporter.adapter(name)
        }
    }

    private fun watchExtras(host: ClockHost, root: ViewGroup) {
        if (watchedRoot?.get() === root) return
        watchedRoot = WeakReference(root)
        extras = emptyList()
        root.onEachPreDrawGate {
            // Motorola may hide the whole clock section, which would make
            // isVisibleOnScreen() false forever and starve enforcement.
            val motoChanged = enforceMotorola(host, root)
            if (host.isEnabled && !root.isVisibleOnScreen()) return@onEachPreDrawGate !motoChanged
            val detached = extras.any { it.get()?.isAttachedToWindow != true }
            val now = SystemClock.uptimeMillis()
            val searching = extras.size < EXPECTED_EXTRAS && now < scanUntil
            val interval = if (searching) RESCAN_MS else DETACHED_RESCAN_MS
            if ((searching || detached) && now - lastScan > interval) {
                lastScan = now
                val found = collectExtras(root.rootView as? ViewGroup ?: root, hiddenIds(root))
                if (found.size != extras.size) HookEnv.log("Smartspace extras: ${found.size}")
                extras = found.map { WeakReference(it) }
            }
            val changed = (host.isEnabled && enforce(host, root)) || motoChanged
            extras.forEach { ref ->
                val view = ref.get() ?: return@forEach
                if (host.isEnabled) {
                    if (view.visibility != View.GONE) {
                        view.visibility = View.GONE
                        hidden[view] = true
                    }
                } else if (hidden.remove(view) != null && view.isGone) {
                    view.visibility = View.VISIBLE
                }
            }
            avoidSmartspace(root)
            if (changed && now - lastCancel > CANCEL_GAP_MS) {
                lastCancel = now
                false
            } else {
                true
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun enforce(host: ClockHost, root: ViewGroup): Boolean {
        var changed = false
        listOf(false, true).forEach { large ->
            val index = slotIndex(large)
            val id = clockIds[index].takeIf { it != View.NO_ID }
                ?: root.resources.getIdentifier(CLOCK_IDS[index], ID_TYPE, root.context.packageName).takeIf { it != 0 }
                ?: return@forEach
            for (position in root.childCount - 1 downTo 0) {
                val child = root.getChildAt(position)
                if (child.id != id || child === slots[index]) continue
                val slot = slotFor(host, root, large)
                val params = child.layoutParams
                root.removeView(child)
                if (slot.parent == null) {
                    slot.id = id
                    if (params != null) root.addView(slot, position, params) else root.addView(slot, position)
                }
                stock[index] = (listOf(WeakReference(child)) + stock[index]).distinctBy { it.get() }
                changed = true
            }
        }
        if (changed) {
            HookReporter.count("stockReplaced")
            HookEnv.log("Stock clock re-added, replaced")
        }
        return changed
    }

    /**
     * Motorola's personalize plugin occupies the AOSP clock frame
     * (lockscreen_clock_view_large measured 0x0) and shows its own clock
     * (cf_time inside clock_face_layout_container), so SystemUI never
     * toggles our slot visible and the swapped-in clock is never drawn.
     * Only acts when the plugin's views are actually present, so
     * Pixel/AOSP behaviour is untouched.
     */
    private fun enforceMotorola(host: ClockHost, root: ViewGroup): Boolean {
        val now = SystemClock.uptimeMillis()
        val interval = if (motoDetected) MOTO_RESCAN_MS else RESCAN_MS
        if (now - lastMotoScan > interval) {
            lastMotoScan = now
            val found = collectMotorola(root.rootView as? ViewGroup ?: root, motorolaIds(root))
            HookReporter.count("motoScans")
            if (found.isNotEmpty()) HookReporter.count("motoDetectedViews")
            if (found.isNotEmpty() && !motoDetected) HookEnv.log("Motorola clock plugin detected: ${found.size} views")
            motoDetected = found.isNotEmpty()
            motoViews = found.map { WeakReference(it) }
        }
        if (!host.isEnabled) {
            restoreMotorola()
            return false
        }
        var changed = false
        val large = ClockSignals.isLargeClock()
        val target = large?.let { slots[slotIndex(it)] }
        motoViews.forEach { ref ->
            val view = ref.get() ?: return@forEach
            if (target != null && isAncestorOf(view, target)) {
                // The plugin container wraps our slot: unfold it instead of hiding.
                if (unfold(view)) changed = true
            } else if (view.visibility != View.GONE) {
                view.visibility = View.GONE
                hidden[view] = true
                changed = true
            }
        }
        // Never fight the module's own sleep/AOD state.
        if (ClockSignals.isAsleep || large == null || target == null || target.parent == null) return changed
        val other = slots[slotIndex(!large)]
        if (other != null && other.parent != null && other.visibility != View.GONE) {
            other.visibility = View.GONE
            changed = true
        }
        var ancestor: View? = target
        while (ancestor != null) {
            if (ancestor.visibility != View.VISIBLE) {
                if (!motoShown.containsKey(ancestor)) motoShown[ancestor] = ancestor.visibility
                ancestor.visibility = View.VISIBLE
                changed = true
            }
            if (unfold(ancestor)) changed = true
            ancestor = ancestor.parent as? View
        }
        if (changed) {
            HookReporter.count("motorolaEnforced")
            HookReporter.count("motoForced")
            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastMotoLog > MOTO_LOG_MS) {
                lastMotoLog = nowMs
                HookEnv.log("Moto enforce: detected=$motoDetected views=${motoViews.size} large=$large slotShown=${target.isShown} ancestors=${ancestorState(target)}")
            }
        }
        return changed
    }

    /** Give a collapsed (0-sized) container room to lay out again. */
    private fun unfold(view: View): Boolean {
        val params = view.layoutParams ?: return false
        var changed = false
        if (params.width == 0 && view.width == 0) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            changed = true
        }
        if (params.height == 0 && view.height == 0) {
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
            changed = true
        }
        if (changed) view.requestLayout()
        return changed
    }

    private fun isAncestorOf(maybeAncestor: View, view: View): Boolean {
        var current: View? = view.parent as? View
        while (current != null) {
            if (current === maybeAncestor) return true
            current = current.parent as? View
        }
        return false
    }

    private fun restoreMotorola() {
        motoViews.forEach { ref ->
            val view = ref.get() ?: return@forEach
            if (hidden.remove(view) != null && view.isGone) view.visibility = View.VISIBLE
        }
        motoShown.entries.toList().forEach { (view, visibility) -> view.visibility = visibility }
        motoShown.clear()
    }

    @SuppressLint("DiscouragedApi")
    private fun motorolaIds(root: ViewGroup): Set<Int> = MOTOROLA_IDS
        .map { root.resources.getIdentifier(it, ID_TYPE, root.context.packageName) }
        .filter { it != 0 }
        .toSet()

    private fun collectMotorola(group: ViewGroup, ids: Set<Int>): List<View> {
        val found = mutableListOf<View>()
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (isMotorolaClockView(child, ids)) found += child
            if (child is ViewGroup) found += collectMotorola(child, ids)
        }
        return found
    }

    private fun isMotorolaClockView(view: View, ids: Set<Int>): Boolean {
        if (view.id in ids) return true
        val name = view.javaClass.name
        if (name.startsWith(MOTOROLA_PLUGIN_PREFIX)) return true
        // Plugin views carry ids from com.motorola.personalize resources,
        // so match by entry name instead of resolved id value.
        if (view.id != View.NO_ID) {
            val entry = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
            if (entry in MOTOROLA_IDS) return true
        }
        return false
    }

    private fun ancestorState(view: View): String {
        val parts = mutableListOf<String>()
        var current: View? = view
        while (current != null && parts.size < 8) {
            parts += "${current.javaClass.simpleName}:${current.visibility}:${current.width}x${current.height}"
            current = current.parent as? View
        }
        return parts.joinToString(">")
    }

    @SuppressLint("DiscouragedApi")
    private fun hiddenIds(root: ViewGroup): Set<Int> = HIDDEN_IDS
        .map { root.resources.getIdentifier(it, ID_TYPE, root.context.packageName) }
        .filter { it != 0 }
        .toSet()

    private fun avoidSmartspace(root: ViewGroup) {
        val slot = slots[slotIndex(true)] ?: return
        if (slot.parent == null) return
        val card = smartspace?.get()?.takeIf { it.isAttachedToWindow } ?: findSmartspace(root)?.also { smartspace = WeakReference(it) }
        val needed = if (card != null && card.isShown && card.height > 0 && slot.isShown) {
            card.getLocationOnScreen(cardLocation)
            slot.getLocationOnScreen(slotLocation)
            val gap = (SMARTSPACE_GAP_DP * slot.resources.displayMetrics.density).toInt()
            (cardLocation[1] + card.height + gap - slotLocation[1]).coerceAtLeast(0)
        } else {
            0
        }
        if (abs(needed - slot.paddingTop) > PADDING_SLACK) {
            slot.setPadding(slot.paddingLeft, needed, slot.paddingRight, slot.paddingBottom)
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun findSmartspace(root: ViewGroup): View? {
        val id = root.resources.getIdentifier(SMARTSPACE_ID, ID_TYPE, root.context.packageName)
        return if (id == 0) null else root.findViewById(id)
    }

    private fun collectExtras(group: ViewGroup, ids: Set<Int>): List<View> {
        val found = mutableListOf<View>()
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            val name = child.javaClass.name
            if (name in HIDDEN_CLASSES || child.id in ids) found += child
            if (child is ViewGroup) found += collectExtras(child, ids)
        }
        return found
    }

    private fun slotFor(host: ClockHost, parent: ViewGroup, large: Boolean): View {
        val index = slotIndex(large)
        val existing = slots[index]
        if (existing != null && existing.context === parent.context) return existing
        return host.createSlot(parent.context, large, pinned = true).also { slots[index] = it }
    }

    private fun constrain(set: Any) {
        val access = constraints ?: return
        listOf(false, true).forEach { large ->
            val slot = slots[slotIndex(large)] ?: return@forEach
            if (slot.parent == null || slot.id == View.NO_ID) return@forEach
            try {
                access.wrapHeight(set, slot.id)
                if (!large) {
                    if (ModulePrefs.isDynamicClock) access.fillWidth(set, slot.id) else access.spanParent(set, slot.id)
                }
                val small = slots[slotIndex(false)]
                if (large && small != null && small.parent != null && small.id != View.NO_ID) access.alignTop(set, slot.id, small.id)
            } catch (throwable: Throwable) {
                HookEnv.log("Clock constraints failed", throwable)
            }
        }
    }

    private fun restore() {
        removeDepthLayer()
        listOf(false, true).forEach { large ->
            val index = slotIndex(large)
            val slot = slots[index] ?: return@forEach
            val parent = slot.parent as? ViewGroup ?: return@forEach
            val views = stock[index].mapNotNull { it.get() }.filter { it.parent == null }
            val position = parent.indexOfChild(slot)
            val params = slot.layoutParams
            parent.removeView(slot)
            views.forEachIndexed { offset, view ->
                val at = (position + offset).coerceIn(0, parent.childCount)
                if (offset == 0 && params != null) parent.addView(view, at, params) else parent.addView(view, at)
            }
            stock[index] = emptyList()
        }
        hidden.keys.toList().forEach { view -> if (view.isGone) view.isVisible = true }
        hidden.clear()
        restoreMotorola()
    }

    private fun ensureDepthLayer(parent: ViewGroup) {
        val layer = depthLayer?.get() ?: DepthLayer(parent.context).also {
            it.id = View.generateViewId()
            depthLayer = WeakReference(it)
        }
        val ours = slots.filterNotNull().filter { it.parent === parent }.sortedBy { parent.indexOfChild(it) }
        if (ours.isEmpty()) return
        if (layer.parent !== parent) {
            (layer.parent as? ViewGroup)?.removeView(layer)
            parent.addView(layer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val front = ours + layer
        if (front.withIndex().all { (index, view) -> parent.getChildAt(index) === view }) return
        val others = (0 until parent.childCount).map(parent::getChildAt).filter { it !in front }
        front.forEach(parent::bringChildToFront)
        others.forEach(parent::bringChildToFront)
    }

    private fun removeDepthLayer() {
        depthLayer?.get()?.let { layer -> (layer.parent as? ViewGroup)?.removeView(layer) }
    }

    private fun detachSlots() {
        removeDepthLayer()
        slots.forEach { slot -> (slot?.parent as? ViewGroup)?.removeView(slot) }
        stock.indices.forEach { stock[it] = emptyList() }
    }

    private fun slotIndex(large: Boolean): Int = if (large) 1 else 0
}

private const val BINDER_CLASS = "com.android.systemui.keyguard.ui.binder.KeyguardClockViewBinder"
private const val SECTION_CLASS = "com.android.systemui.keyguard.ui.view.layout.sections.ClockSection"
private const val ADD_CLOCK_VIEWS = "addClockViews"
private const val CLEANUP_CLOCK_VIEWS = "cleanupClockViews"
private const val CURRENT_CLOCK = "currentClock"
private const val APPLY_CONSTRAINTS = "applyConstraints"
private const val GET_SMALL_CLOCK = "getSmallClock"
private const val GET_LARGE_CLOCK = "getLargeClock"
private const val GET_VIEW = "getView"
private const val GET_LAYOUT = "getLayout"
private const val GET_VIEWS = "getViews"
private const val DATE_VIEW = "com.google.android.systemui.smartspace.DateSmartspaceView"
private const val WEATHER_VIEW = "com.google.android.systemui.smartspace.WeatherSmartspaceView"
private const val SLICE_VIEW = "com.android.keyguard.KeyguardSliceView"
private val HIDDEN_CLASSES = setOf(DATE_VIEW, WEATHER_VIEW, SLICE_VIEW)
private const val RESCAN_MS = 100L
private const val DETACHED_RESCAN_MS = 2_000L
private const val SCAN_WINDOW_MS = 5_000L
private const val CANCEL_GAP_MS = 500L
private const val EXPECTED_EXTRAS = 5
private val HIDDEN_IDS = listOf(
    "date_smartspace_view",
    "date_smartspace_view_large",
    "weather_smartspace_view",
    "weather_smartspace_view_large",
    "bc_smartspace_view",
    "keyguard_slice_view"
)
private const val SMARTSPACE_ID = "bc_smartspace_view"
private val CLOCK_IDS = listOf("lockscreen_clock_view", "lockscreen_clock_view_large")
private val MOTOROLA_IDS = listOf("cf_time", "clock_face_layout_container")
private const val MOTOROLA_PLUGIN_PREFIX = "com.motorola.personalize."
private const val MOTO_LOG_MS = 5_000L
private const val MOTO_RESCAN_MS = 2_000L
private const val ID_TYPE = "id"
private const val SMARTSPACE_GAP_DP = 8f
private const val PADDING_SLACK = 2

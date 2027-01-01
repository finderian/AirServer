package ru.airserver.tv

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

internal class PanelView(
    context: Context,
    private var demo: Demo,
    initialDisplay: DisplayState,
    private val prefs: SharedPreferences,
    private val ambient: Ambient,
    private val camera: CameraFeed,
    private val command: (String) -> Unit,
    private val exit: () -> Unit
) : View(context) {
    private data class Location(val page: String, val item: String)

    private val history = ArrayDeque<Location>()
    private var display = initialDisplay
    private fun resolve(page:String) = demo.screens.getValue(if(page==demo.start&&display.pinned)"monitor" else page)
    private var location = Location(demo.start, resolve(demo.start).first)
    private val screen get() = resolve(location.page)
    private val selected get() = screen.nodes.getValue(location.item)
    private var pressedItem: Node? = null
    private val motion = PanelMotion()
    private var visible = false
    private var interactive = false
    private var active = false
    private var firstAppearance = true

    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    val pinned get()=display.pinned
    fun cameraState(port:String,signal:String,hint:String){
        display=display.copy(port=port,signal=signal,videoHint=hint)
        invalidate()
    }
    fun setPinned(enabled:Boolean){
        prefs.edit().putBoolean("pinCamera",enabled).apply()
        display=display.copy(pinned=enabled)
        resetHome()
    }
    fun cameras()=follow("/cameras")
    fun changeTheme(next:Demo){
        demo=next
        ambient.wallpaper=next.wallpaper
        resetHome()
    }
    private fun resetHome(){
        releaseCache()
        history.clear()
        pressedItem=null
        location=Location(demo.start,resolve(demo.start).first)
        motion.stop()
        contentDescription=selected.label
        configure()
        invalidate()
        if(ValueAnimator.areAnimatorsEnabled()){
            animate().cancel()
            alpha=.55f
            animate().alpha(1f).setDuration(240).start()
        }
    }
    fun snapshot(state: Snapshot) {
        display=display.copy(snapshot=state)
        invalidate()
    }

    // At rest the animated sibling only needs to composite one static texture.
    // Do not allocate a new layer between rapid D-pad transitions.
    private var cachePending = false
    private val cacheWhenIdle = Runnable {
        cachePending = false
        if (canCache() && layerType == LAYER_TYPE_NONE) {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }
    }

    private fun canCache() = active && display.ambient != 2 && isHardwareAccelerated &&
        width.toLong() * height in 1L..(1920L * 1080) && ValueAnimator.areAnimatorsEnabled()

    private fun releaseCache() {
        if (cachePending) {
            removeCallbacks(cacheWhenIdle)
            cachePending = false
        }
        if (layerType == LAYER_TYPE_HARDWARE) setLayerType(LAYER_TYPE_NONE, null)
    }

    private val updateClock = object : Runnable {
        override fun run() {
            if (!active) return
            if (!canCache()) releaseCache()
            val now = Date()
            display = display.copy(
                time = SimpleDateFormat("HH:mm", Locale.ROOT).format(now),
                date = SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).format(now)
            )
            invalidate()
            postDelayed(this, 60_000L - now.time % 60_000L)
        }
    }

    init {
        isFocusableInTouchMode = true
        isClickable = true
        contentDescription = selected.label
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        configure()
    }

    fun setInteractive(enabled: Boolean) {
        if (interactive == enabled) return
        interactive = enabled
        configure()
    }

    private fun configure() {
        val wasActive = active
        active = visible && interactive && isAttachedToWindow
        keepScreenOn = active && display.awake
        camera.place(screen.hdmi)
        ambient.configure(location.page == demo.start, display.ambient, active)
        if (!canCache()) releaseCache()
        if (active == wasActive) return
        if (active) {
            if (firstAppearance) {
                firstAppearance = false
                motion.intro()
            }
            updateClock.run()
        } else {
            removeCallbacks(updateClock)
            pressedItem = null
            motion.stop()
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        visible = false
        configure()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        releaseCache()
        scale = minOf(w / 1600f, h / 900f)
        offsetX = (w - scale * 1600f) * .5f
        offsetY = (h - scale * 900f) * .5f
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, 1600f, 900f)
        val animate = motion.draw(canvas, screen, selected, display)
        canvas.restore()
        if (active && animate) {
            postInvalidateOnAnimation()
        } else if (!cachePending && layerType == LAYER_TYPE_NONE && canCache()) {
            cachePending = postDelayed(cacheWhenIdle, 700L)
        }
    }

    private fun describeFocus(): String = when (selected.ok) {
        "!ambient" -> selected.label + ", " + display.ambientLabel
        "!awake" -> selected.label + ", " + display.awakeLabel
        else -> selected.label
    }

    private fun updateSetting(setting: String) {
        when (setting) {
            "!ambient" -> display = display.copy(ambient = (display.ambient + 1) % 3)
            "!awake" -> display = display.copy(awake = !display.awake)
        }
        prefs.edit().putInt("ambient", display.ambient).putBoolean("awake", display.awake).apply()
        configure()
        contentDescription = describeFocus()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        invalidate()
    }

    private fun show(next: Location, back: Boolean = false) {
        if (next == location) return
        releaseCache()
        val previous = screen
        val before = selected
        location = next
        if (previous !== screen) configure()
        if (active) motion.change(previous, before, screen, selected, back, next.page == demo.start)
        contentDescription = describeFocus()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        invalidate()
    }

    fun back() {
        when {
            history.isNotEmpty() -> show(history.pop(), back = true)
            location.item != screen.first -> show(Location(location.page, screen.first))
            location.page != demo.start -> follow("/" + demo.start)
            else -> exit()
        }
    }

    private fun follow(link: String) {
        when {
            link.isEmpty() -> return
            link == "back" -> back()
            link == "!ambient" || link == "!awake" -> updateSetting(link)
            link.startsWith("!") -> command(link.drop(1))
            link.startsWith("#") -> {
                val id = link.substring(1)
                if (id in screen.nodes) show(Location(location.page, id))
            }
            else -> {
                val target = link.removePrefix("/").removePrefix("=")
                if(target !in demo.screens)return
                val page = resolve(target)
                when (link[0]) {
                    '/' -> history.clear()
                    '=' -> Unit
                    else -> history.push(location)
                }
                show(Location(target, page.first))
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> follow(selected.up)
            KeyEvent.KEYCODE_DPAD_DOWN -> follow(selected.down)
            KeyEvent.KEYCODE_DPAD_LEFT -> follow(selected.left)
            KeyEvent.KEYCODE_DPAD_RIGHT -> follow(selected.right)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A -> if (event.repeatCount == 0) performClick()
            KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> if (event.repeatCount == 0) back()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> true
        else -> super.onKeyUp(keyCode, event)
    }

    private fun hit(event: MotionEvent): Node? {
        val x = (event.x - offsetX) / scale
        val y = (event.y - offsetY) / scale
        return screen.nodes.values.firstOrNull { it.bounds.contains(x, y) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val node = hit(event) ?: return false
                pressedItem = node
                show(Location(location.page, node.id))
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> pressedItem = null
            MotionEvent.ACTION_UP -> {
                if (pressedItem === selected && pressedItem === hit(event)) performClick()
                pressedItem = null
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        follow(selected.ok)
        return true
    }
}

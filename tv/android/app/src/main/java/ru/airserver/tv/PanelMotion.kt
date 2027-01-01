package ru.airserver.tv

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal enum class EffectKind { LIFT, LEAD, BAR, PLOT, ROW }

internal class Effect(
    val kind: EffectKind,
    val from: Int,
    val end: Int,
    val delay: Float,
    val duration: Float,
    val box: RectF,
    val wire: FloatArray?,
    val lead: Int
) {
    // Measure the path only once, on the asset thread. Progress goes from
    // the label at the end of the line to the drive at its beginning.
    private val stops = if (lead < 0) null else {
        val points = requireNotNull(wire)
        val lengths = FloatArray(points.size / 2)
        for (i in lengths.lastIndex - 1 downTo 0) {
            val n = i * 2
            lengths[i] = lengths[i + 1] + hypot(points[n] - points[n + 2], points[n + 1] - points[n + 3])
        }
        val total = lengths[0]
        for (i in lengths.indices) lengths[i] /= total
        lengths
    }

    fun leadX(progress: Float): Float {
        val marks = requireNotNull(stops)
        val points = requireNotNull(wire)
        if (progress <= 0f) return points[points.size - 2]
        for (i in marks.lastIndex - 1 downTo 0) {
            if (progress <= marks[i]) {
                val q = (progress - marks[i + 1]) / (marks[i] - marks[i + 1])
                val n = i * 2
                return points[n + 2] + (points[n] - points[n + 2]) * q
            }
        }
        return points[0]
    }
}

internal class MotionSpec(
    val from: Int,
    val end: Int,
    val under: Int,
    val tabBounds: RectF,
    val groups: Array<Effect>
)

/**
 * All effects use a single monotonic timeline. Input changes the real selection
 * immediately. Only its visual position is interpolated, with no pending actions.
 */
internal class PanelMotion {
    private val orange = Color.rgb(255, 113, 47)
    private val hot = Color.rgb(255, 243, 211)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(52, 58, 62) }
    private val tabStart = RectF()
    private val focusStart = RectF()
    private var startRadius = 0f
    private val scratch = RectF()
    private var pageAt = STOPPED
    private var tabAt = STOPPED
    private var focusAt = STOPPED
    private var replayAt = STOPPED
    private var replayLead = -1
    private var direction = 0f
    private var speed = 1f
    private var running = false

    fun intro() {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        pageAt = SystemClock.uptimeMillis()
        running = true
    }

    fun stop() {
        pageAt = STOPPED
        tabAt = STOPPED
        focusAt = STOPPED
        replayAt = STOPPED
        replayLead = -1
        running = false
    }

    fun change(old: Screen, before: Node, next: Screen, target: Node, back: Boolean, home: Boolean) {
        if (!ValueAnimator.areAnimatorsEnabled()) return stop()
        val now = SystemClock.uptimeMillis()
        if (old !== next) {
            val a = old.motion.tabBounds
            val b = next.motion.tabBounds
            direction = if (back || a.centerX() > b.centerX()) -1f else 1f
            if (old.tab != next.tab) {
                interpolate(tabStart, tabStart, a, ease(progress(now - tabAt, TAB_MS)))
                tabAt = now
            }
            pageAt = now
            speed = if (home) 2f else 1f
            replayLead = -1
        } else if (home && (target.id == "ssd" || target.id == "hdd")) {
            replayLead = if (target.id == "ssd") 0 else 1
            replayAt = now
        }

        if (!target.quiet) {
            val t = ease(progress(now - focusAt, MOVE_MS))
            interpolate(focusStart, focusStart, before.bounds, t)
            startRadius = mix(startRadius, before.radius, t)
            if (old !== next || before.quiet || abs(target.bounds.left - focusStart.left) > 500f ||
                abs(target.bounds.top - focusStart.top) > 440f) {
                focusStart.set(target.bounds)
                focusStart.inset(10f, 6f)
                startRadius = target.radius
            }
            focusAt = now
        }
        running = true
    }

    /** Returns true only if another frame is necessary. */
    fun draw(c: Canvas, screen: Screen, node: Node, display: DisplayState): Boolean {
        if (running && !ValueAnimator.areAnimatorsEnabled()) stop()
        val ops = screen.drawing
        // The first command is the opaque desktop background. Ambient owns it
        // on TV, so the entire foreground layer must stay transparent here.
        if (!running) {
            for (i in 1 until ops.size) ops[i].draw(c, display)
            if (!node.quiet) outline(c, node.bounds, node.radius, 3f, 255)
            return false
        }
        val now = SystemClock.uptimeMillis()
        val spec = screen.motion
        val slide = progress(now - pageAt, SLIDE_MS)
        val dx = if(screen.hdmi!=null)0f else 82f * direction * (1f - ease(slide))
        var active = slide < 1f
        for (i in 1 until spec.from) if (i != spec.under) ops[i].draw(c, display)
        val tab = progress(now - tabAt, TAB_MS)
        if (tab < 1f) {
            underline(c, spec.tabBounds, tab)
            active = true
        } else ops[spec.under].draw(c, display)

        c.save()
        c.translate(dx, 0f)
        var rowShift = 0f
        var at = spec.from
        val elapsed = (now - pageAt) * speed
        for (g in spec.groups) {
            for (i in at until g.from) ops[i].draw(c, display)
            at = g.end
            val t = if (g.kind == EffectKind.LEAD && replayLead >= 0) {
                if (g.lead == replayLead) progress(now - replayAt, g.duration) else 1f
            } else ((elapsed - g.delay) / g.duration).coerceIn(0f, 1f)
            if (t >= 1f) {
                for (i in g.from until g.end) ops[i].draw(c, display)
                continue
            }
            active = true
            when (g.kind) {
                EffectKind.BAR -> bar(c, g, ops, display, t)
                EffectKind.PLOT -> plot(c, g, ops[g.from], display, t)
                EffectKind.LEAD -> {
                    ops[g.from].draw(c, display)
                    if (t > 0f) lead(c, g, t)
                }
                EffectKind.LIFT, EffectKind.ROW -> {
                    c.save()
                    if (g.kind == EffectKind.LIFT) {
                        val q = 1f - t
                        val remaining = q * q * (1f - 2.25f * t)
                        val zoom = 1f - .08f * remaining
                        c.translate(0f, remaining * 40f)
                        c.scale(zoom, zoom, g.box.centerX(), g.box.centerY())
                    } else {
                        val extra = direction * 50f * (1f - ease(t))
                        if (g.box.contains(node.bounds.centerX(), node.bounds.centerY())) rowShift = extra
                        c.translate(extra, 0f)
                    }
                    for (i in g.from until g.end) ops[i].draw(c, display)
                    c.restore()
                }
            }
        }
        for (i in at until spec.end) ops[i].draw(c, display)
        c.restore()
        for (i in spec.end until ops.size) ops[i].draw(c, display)
        if (!node.quiet) {
            c.save()
            if (node.bounds.top >= 100f) c.translate(dx + rowShift, 0f)
            val dt = now - focusAt
            focus(c, node, dt)
            if (dt < FLASH_MS) active = true
            c.restore()
        }
        running = active
        return active
    }

    private fun underline(c: Canvas, target: RectF, t: Float) {
        interpolate(scratch, tabStart, target, ease(t))
        fill(orange, 255)
        c.drawRect(scratch, ink)
        val edge = if (tabStart.centerX() <= target.centerX()) scratch.right else scratch.left
        spark(c, edge, scratch.centerY(), sin(Math.PI * t).toFloat())
    }

    private fun focus(c: Canvas, node: Node, dt: Long) {
        val t = ease(progress(dt, MOVE_MS))
        val flash = progress(dt, FLASH_MS)
        if (t < 1f) {
            // The destination is already actionable, even while the frame is moving.
            fill(orange, (48f * (1f - flash)).toInt())
            c.drawRoundRect(node.bounds, node.radius, node.radius, ink)
            outline(c, node.bounds, node.radius, 2.5f, (150f * (1f - flash)).toInt())
            val trail = ease(progress(dt - 42L, MOVE_MS))
            interpolate(scratch, focusStart, node.bounds, trail)
            outline(c, scratch, mix(startRadius, node.radius, trail), 6f, (64f * (1f - trail)).toInt())
        }
        interpolate(scratch, focusStart, node.bounds, t)
        stroke(if (t < .9f) Color.rgb(255, 155, 87) else orange, 3f + 1.5f * (1f - flash), 255)
        val r = mix(startRadius, node.radius, t)
        c.drawRoundRect(scratch, r, r, ink)
        if (dt >= MOVE_MS && dt < FLASH_MS) {
            val pulse = (dt - MOVE_MS) / (FLASH_MS - MOVE_MS)
            val expand = 9f * ease(pulse)
            scratch.inset(-expand, -expand)
            outline(c, scratch, node.radius + expand, 3f, (155f * (1f - pulse)).toInt())
        }
    }

    private fun bar(c: Canvas, g: Effect, ops: Array<Primitive>, display: DisplayState, t: Float) {
        val b = g.box
        (ops[g.from] as FillSegment).update(display)
        val front = b.left + b.width() * (1f - (1f - t) * (1f - t))
        val intensity = ((1f - t) * 4f).coerceAtMost(1f)
        for (i in g.from until g.end) {
            val segment = ops[i] as FillSegment
            val d = front - segment.bounds.left
            if (d <= 0f) {
                c.drawRoundRect(segment.bounds, segment.radius, segment.radius, track)
            } else {
                segment.draw(c, display)
                if (d < 36f) {
                    fill(hot, (255f * (1f - d / 36f) * intensity).toInt())
                    c.drawRoundRect(segment.bounds, segment.radius, segment.radius, ink)
                }
            }
        }
    }

    private fun plot(c: Canvas, g: Effect, op: Primitive, display: DisplayState, t: Float) {
        if (t <= 0f || !(op as LivePlot).update(display)) return
        val b = g.box
        val x = b.left + b.width() * t
        c.save()
        c.clipRect(b.left - 3f, b.top - 3f, x, b.bottom + 3f)
        op.draw(c, display)
        c.restore()
        spark(c, x, wireY(g.wire!!, x), (minOf(t, 1f - t) * 10f).coerceAtMost(1f))
    }

    private fun lead(c: Canvas, g: Effect, t: Float) {
        val points = g.wire!!
        val head = t / .65f
        val x = g.leadX(head)
        val y = wireY(points, x)
        var u = x
        var v = y
        for (i in 1..16) {
            val fraction = head - i * .025f
            if (fraction >= 1f) continue
            val nextX = g.leadX(fraction)
            val nextY = wireY(points, nextX)
            stroke(orange, 3.8f, 255 - i * 15)
            c.drawLine(u, v, nextX, nextY, ink)
            u = nextX
            v = nextY
            if (fraction <= 0f) break
        }
        spark(c, x, y, ((1f - t) * 3f).coerceAtMost(1f))
        if (t >= .65f) {
            val pulse = (t - .65f) / .35f
            stroke(Color.rgb(255, 144, 75), 4f - 2f * pulse, (242f * (1f - pulse)).toInt())
            c.drawCircle(points[0], points[1], 10f + 29f * ease(pulse), ink)
        }
    }

    /** The input polylines are monotone in X, in either direction. */
    private fun wireY(path: FloatArray, x: Float): Float {
        for (i in 2 until path.size step 2) {
            val a = path[i - 2]
            val b = path[i]
            if (x >= minOf(a, b) && x <= maxOf(a, b) && a != b) {
                return mix(path[i - 1], path[i + 1], (x - a) / (b - a))
            }
        }
        return path.last()
    }

    private fun spark(c: Canvas, x: Float, y: Float, strength: Float) {
        fill(orange, (37f * strength).toInt())
        c.drawCircle(x, y, 18f, ink)
        fill(orange, (88f * strength).toInt())
        c.drawCircle(x, y, 10f, ink)
        fill(orange, (255f * strength).toInt())
        c.drawCircle(x, y, 5.6f, ink)
        fill(hot, (255f * strength).toInt())
        c.drawCircle(x, y, 3.3f, ink)
    }

    private fun fill(color: Int, alpha: Int) {
        ink.style = Paint.Style.FILL
        ink.color = color
        ink.alpha = alpha
    }

    private fun stroke(color: Int, width: Float, alpha: Int) {
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = width
        ink.color = color
        ink.alpha = alpha
    }

    private fun outline(c: Canvas, box: RectF, radius: Float, width: Float, alpha: Int) {
        stroke(orange, width, alpha)
        c.drawRoundRect(box, radius, radius, ink)
    }

    private fun interpolate(result: RectF, a: RectF, b: RectF, t: Float) = result.set(
        mix(a.left, b.left, t), mix(a.top, b.top, t),
        mix(a.right, b.right, t), mix(a.bottom, b.bottom, t)
    )

    private fun progress(dt: Long, duration: Float) = (dt / duration).coerceIn(0f, 1f)
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun ease(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)

    private companion object {
        const val STOPPED = -10_000L
        const val MOVE_MS = 170f
        const val FLASH_MS = 330f
        const val TAB_MS = 290f
        const val SLIDE_MS = 300f
    }
}

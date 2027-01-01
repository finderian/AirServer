package ru.airserver.tv

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject

internal data class Demo(val start: String, val screens: Map<String, Screen>,val wallpaper:Bitmap?)

internal data class Screen(
    val first: String,
    val nodes: Map<String, Node>,
    val drawing: Array<Primitive>,
    val tab: String,
    val motion: MotionSpec,
    val hdmi: RectF? = null
)

internal data class Node(
    val id: String,
    val label: String,
    val bounds: RectF,
    val radius: Float,
    val quiet: Boolean,
    val up: String,
    val down: String,
    val left: String,
    val right: String,
    val ok: String
)

internal data class DisplayState(
    val time: String = "",
    val date: String = "",
    val snapshot: Snapshot = Snapshot.offline("Подключение…"),
    val ambient: Int,
    val awake: Boolean,
    val pinned:Boolean = false,
    val port:String = "Вход HDMI",
    val signal:String = "Выберите источник",
    val videoHint:String = "Камеры • HDMI"
) {
    val ambientLabel get() = when (ambient) {
        0 -> "Орбиты"
        1 -> "Волны"
        else -> "Выключен"
    }
    val awakeLabel get() = if (awake) "Да" else "Нет"
}

internal fun interface Primitive {
    fun draw(canvas: Canvas, display: DisplayState)
}

internal class Rectangle(
    val bounds: RectF,
    val radius: Float,
    val paint: Paint
) : Primitive {
    override fun draw(canvas: Canvas, display: DisplayState) {
        canvas.drawRoundRect(bounds, radius, radius, paint)
    }
}

/** Parse and prepare every static element once, off the UI thread. */
internal val themes=linkedMapOf("pulse" to "Пульс","device" to "Модуль","circuit" to "Контур")
internal class SceneLoader(private val assets: AssetManager,private val theme:String) {
    private val bitmaps = mutableMapOf<String, Bitmap>()
    private val fonts = mutableMapOf<String, Typeface>()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun load(): Demo {
        val source = assets.open("ui.json").bufferedReader().use { JSONObject(it.readText()) }
        val rawScreens = source.getJSONObject("screens")
        val screens = linkedMapOf<String, Screen>()
        for (page in rawScreens.keys()) {
            if(page in themes && page!=theme)continue
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val rawPage = rawScreens.getJSONObject(page)
            val rawNodes = rawPage.getJSONArray("nodes")
            val nodes = linkedMapOf<String, Node>()
            for (i in 0 until rawNodes.length()) {
                val raw = rawNodes.getJSONObject(i)
                val box = raw.getJSONArray("box")
                val id = raw.getString("id")
                nodes[id] = Node(
                    id, raw.getString("label"), box.bounds(0), box.f(4),
                    raw.optBoolean("quiet"), raw.optString("up"), raw.optString("down"),
                    raw.optString("left"), raw.optString("right"), raw.optString("ok")
                )
            }
            val first = rawPage.getString("first")
            require(first in nodes) { "Missing initial focus $page/$first" }
            val commands = rawPage.getJSONArray("draw")
            val drawing = Array(commands.length()) { primitive(commands.getJSONArray(it)) }
            val motion = loadMotion(rawPage.getJSONObject("motion"), commands, drawing)
            screens[if(page==theme)"device" else page] = Screen(first, nodes, drawing, rawPage.getString("tab"), motion,rawPage.optJSONArray("hdmi")?.bounds(0))
        }
        val start = source.getString("start")
        require(start in screens) { "Unknown start page $start" }
        return Demo(start, screens,bitmaps["$theme.png"]?.takeIf{theme=="night"||theme=="horizon"})
    }

    private fun JSONArray.f(i: Int) = getDouble(i).toFloat()

    private fun JSONArray.bounds(i: Int): RectF {
        val x = f(i)
        val y = f(i + 1)
        return RectF(x, y, x + f(i + 2), y + f(i + 3))
    }

    private fun JSONArray.pen(i: Int) = Paint(Paint.ANTI_ALIAS_FLAG).also {
        val hex=getString(i)
        it.color = Color.parseColor(if(hex=="#ff712f")when(theme){
            "horizon"->"#5dedff";"pulse"->"#c2f577";"night"->"#ecaeff";"circuit"->"#5dedff";else->hex
        }else hex)
    }

    private fun loadMotion(raw: JSONObject, commands: JSONArray, drawing: Array<Primitive>): MotionSpec {
        val body = raw.getJSONArray("body")
        val from = body.getInt(0)
        val end = body.getInt(1)
        val under = raw.getInt("under")
        require(under in 0 until from && from <= end && end <= drawing.size)
        val effects = raw.getJSONArray("groups")
        var previousEnd = from
        var lead = 0
        val groups = Array(effects.length()) { i ->
            val effect = effects.getJSONObject(i)
            val range = effect.getJSONArray("range")
            val first = range.getInt(0)
            val last = range.getInt(1)
            require(first >= previousEnd && first < last && last <= end)
            previousEnd = last
            val kind = EffectKind.valueOf(effect.getString("kind").uppercase())
            val wire = if (kind == EffectKind.PLOT || kind == EffectKind.LEAD) {
                val line = commands.getJSONArray(first)
                require(line.getString(0) == "line" && line.length() >= 7)
                FloatArray(line.length() - 3) { line.f(it + 3) }
            } else null
            val duration = effect.getDouble("duration").toFloat()
            require(duration > 0f)
            val box = effect.getJSONArray("box").bounds(0)
            if (kind == EffectKind.PLOT) {
                drawing[first] = LivePlot(effect.getInt("metric"), requireNotNull(wire), box, commands.getJSONArray(first).pen(1))
            }
            if (kind == EffectKind.BAR) {
                val field = effect.getString("field")
                val lastRect = drawing[last-1] as Rectangle
                val w = lastRect.bounds.right - box.left
                for (idx in first until last) {
                    drawing[idx] = FillSegment(drawing[idx] as Rectangle, field, (idx-first+.5)/(last-first),box,w)
                }
            }
            Effect(
                kind, first, last, effect.getDouble("delay").toFloat(), duration,
                box, wire,
                if (kind == EffectKind.LEAD) lead++ else -1
            )
        }
        return MotionSpec(from, end, under, (drawing[under] as Rectangle).bounds, groups)
    }

    private fun primitive(a: JSONArray): Primitive = when (a.getString(0)) {
        "gauge" -> {
            val box=a.bounds(1)
            val field=a.getString(5)
            val paint=a.pen(6)
            val ring=a.getBoolean(7)
            val track=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0x485d8ca9}
            if(ring)for(p in listOf(paint,track)){
                p.style=Paint.Style.STROKE;p.strokeWidth=8f;p.strokeCap=Paint.Cap.ROUND
            }
            Primitive { c,state ->
                val fraction=(state.snapshot.ratios[field]?:0.0).toFloat().coerceIn(0f,1f)
                if(ring){
                    c.drawOval(box,track)
                    c.drawArc(box,-90f,fraction*360f,false,paint)
                }else{
                    c.drawRoundRect(box,5f,5f,track)
                    c.drawRoundRect(box.left,box.top,box.left+box.width()*fraction,box.bottom,5f,5f,paint)
                }
            }
        }
        "rect" -> {
            val bounds = a.bounds(1)
            val r = a.f(5)
            val stroke = a.optDouble(7, 0.0).toFloat()
            val paint = a.pen(6)
            if (stroke > 0) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = stroke
            }
            Rectangle(bounds, r, paint)
        }
        "image" -> {
            val name = a.getString(1)
            val bitmap = bitmaps.getOrPut(name) {
                assets.open(name).use { requireNotNull(BitmapFactory.decodeStream(it)) { name } }
            }
            val destination = a.bounds(2)
            val paint = bitmapPaint
            if(name=="night.png"||name=="horizon.png") Primitive { _,_-> }
            else Primitive { c, _ -> c.drawBitmap(bitmap, null, destination, paint) }
        }
        "line" -> {
            val paint = a.pen(1).apply {
                strokeWidth = a.f(2)
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val path = Path().apply {
                moveTo(a.f(3), a.f(4))
                for (i in 5 until a.length() step 2) lineTo(a.f(i), a.f(i + 1))
            }
            Primitive { c, _ -> c.drawPath(path, paint) }
        }
        "grid" -> {
            val box = a.bounds(1)
            val step = a.f(5)
            require(step > 0f)
            val cols = (box.width() / step).toInt() + 1
            val rows = (box.height() / step).toInt() + 1
            val points = FloatArray(cols * rows * 2)
            var n = 0
            for (j in 0 until rows) for (i in 0 until cols) {
                points[n++] = box.left + i * step
                points[n++] = box.top + j * step
            }
            val paint = a.pen(6).apply { strokeWidth = 2f; strokeCap = Paint.Cap.ROUND }
            Primitive { c, _ -> c.drawPoints(points, paint) }
        }
        "text" -> text(a)
        else -> error("Unknown primitive " + a.getString(0))
    }

    private fun text(a: JSONArray): Primitive {
        val x = a.f(1)
        val y = a.f(2)
        val value = a.getString(3)
        val fontKey = a.getString(6)
        val width = a.optDouble(8, 0.0).toFloat()
        val paint = a.pen(5).apply {
            isSubpixelText = true
            textSize = a.f(4)
            typeface = fonts.getOrPut(fontKey) { Typeface.createFromAsset(assets, "$fontKey.ttf") }
            textAlign = when (a.optString(7)) {
                "r" -> Paint.Align.RIGHT
                "c" -> Paint.Align.CENTER
                else -> Paint.Align.LEFT
            }
        }
        if (!value.startsWith('$') && !value.startsWith('@')) {
            paint.fit(value, width)
            return Primitive { c, _ -> c.drawText(value, x, y, paint) }
        }
        val key = value.drop(1)
        var old = ""
        return Primitive { c, state ->
            val text = when (value) {
                "@time" -> state.time
                "@date" -> state.date
                "@ambient" -> state.ambientLabel
                "@awake" -> state.awakeLabel
                "@theme" -> themes[theme] ?: "Модуль"
                "@signal" -> state.signal
                "@port" -> state.port
                "@pinned" -> if(state.pinned)"Да" else "Нет"
                "@pinCamera" -> if(state.pinned)"Убрать с главной" else "Закрепить на главной"
                "@videoHint" -> state.videoHint
                else -> state.snapshot.fields[key] ?: "—"
            }
            if (old != text) {
                paint.fit(text, width)
                if(key=="badge" || key=="result" || key=="health" || key=="smart"){
                    paint.color=when(text) {
                        "LIVE","Успешно","Система в норме","SMART в норме" -> Color.rgb(105,222,153)
                        else -> Color.rgb(255,176,109)
                    }
                }
                old = text
            }
            c.drawText(text, x, y, paint)
        }
    }

    private fun Paint.fit(text: String, width: Float) {
        if (width <= 0f) return
        textScaleX = 1f
        val measured = measureText(text)
        if (measured > width) textScaleX = width / measured
    }
}

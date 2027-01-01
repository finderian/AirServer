package ru.airserver.tv

import android.graphics.*

internal class FillSegment(private val rect:Rectangle, private val field:String,
                          private val step:Double,private val box:RectF,private val width:Float):Primitive {
    val bounds get()=rect.bounds
    val radius get()=rect.radius
    fun update(display:DisplayState){
        val fill=(display.snapshot.ratios[field]?:0.0).coerceIn(0.0,1.0)
        box.right=box.left+width*fill.toFloat()
        rect.paint.color=when {
            fill<step -> Color.rgb(52,58,62)
            field=="ssd" -> Color.rgb(225,230,232)
            else -> Color.rgb(255,113,47)
        }
    }
    override fun draw(canvas:Canvas,display:DisplayState){
        update(display)
        rect.draw(canvas,display)
    }
}

internal class LivePlot(private val metric:Int,private val wire:FloatArray,private val box:RectF,private val paint:Paint):Primitive {
    private var last:Snapshot?=null
    private val path=Path()
    init {
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=2.65f
        paint.strokeJoin=Paint.Join.ROUND
    }
    fun update(display:DisplayState):Boolean{
        if(display.snapshot===last)return !path.isEmpty
        path.rewind()
        last=display.snapshot
        val values=display.snapshot.series.getOrNull(metric)?:return false
        if(values.size<2)return false
        val low=values.minOrNull()!!
        val span=values.maxOrNull()!!-low
        for(i in 0 until wire.size/2){
            val index=i*(values.size-1)/(wire.size/2-1)
            val frac=if(span==0.0).5f else ((values[index]-low)/span).toFloat()
            val y=box.bottom-frac*box.height()
            wire[2*i+1]=y
            if(i==0)path.moveTo(wire[0],y) else path.lineTo(wire[i*2],y)
        }
        return true
    }
    override fun draw(canvas:Canvas,display:DisplayState){
        if(update(display))canvas.drawPath(path,paint)
    }
}

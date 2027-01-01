package ru.airserver.tv

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import java.util.concurrent.Executors

/** Remote-first controls with sizing relative to the 16:9 panel, independent of OS text scaling. */
internal class TvSheet(private val host:Activity,private val widthUnits:Int,private val accent:Int):
    Dialog(host,android.R.style.Theme_Material_Dialog_NoActionBar) {
    private val metrics=host.resources.displayMetrics
    private val scale=minOf(metrics.widthPixels/1600f,metrics.heightPixels/900f)
    private val bright=Color.rgb(246,249,250)
    private val muted=Color.rgb(181,193,201)
    private val dark=Color.rgb(17,21,26)
    private val slate=Color.rgb(38,46,54)
    private val border=Color.rgb(63,73,81)
    private val column=LinearLayout(host).apply{orientation=LinearLayout.VERTICAL}
    private var first:View?=null
    private var locked=false
    private fun px(v:Int)=(v*scale).toInt().coerceAtLeast(if(v>0)1 else 0)
    private fun shape(color:Int,r:Int,edge:Int=color)=GradientDrawable().apply{
        setColor(color);cornerRadius=px(r).toFloat();setStroke(px(1),edge)
    }
    init{
        window?.apply{
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(.72f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_SECURE)
        }
        column.setPadding(px(38),px(32),px(38),px(32))
        column.background=shape(dark,32,border)
        setContentView(column)
    }
    private fun label(str:String,size:Int,ink:Int=bright,bold:Boolean=false)=TextView(host).apply{
        text=str;setTextSize(0,size*scale);setTextColor(ink)
        typeface=Typeface.create("sans-serif"+if(bold)"-medium" else "",Typeface.NORMAL)
        includeFontPadding=false
        gravity=Gravity.CENTER_VERTICAL
    }
    private fun LinearLayout.put(item:View,h:Int,top:Int=0,w:Int=-1){
        addView(item,LinearLayout.LayoutParams(if(w>0)px(w) else w,px(h)).apply{topMargin=px(top)})
    }
    private fun heading(section:String,title:String){
        column.put(label("AIRSERVER    /    "+section,16,accent,true),26)
        column.put(label(title,34,bright,true),52,5)
    }
    private fun key(title:String,center:Boolean=false,focused:()->Unit={},clicked:()->Unit):TextView{
        val normal=shape(slate,14,border)
        val active=shape(accent,14)
        return label(title,if(center)26 else 22,bright,true).apply{
            background=normal;isFocusable=true;isFocusableInTouchMode=true
            if(center)gravity=Gravity.CENTER else setPadding(px(22),0,px(18),0)
            setOnFocusChangeListener{_,yes->
                background=if(yes)active else normal
                setTextColor(if(yes)dark else bright)
                if(yes)focused()
            }
            setOnClickListener{if(!locked)clicked()}
        }
    }
    override fun show(){
        super.show()
        window?.setLayout(px(widthUnits),WindowManager.LayoutParams.WRAP_CONTENT)
        first?.requestFocus()
        if(ValueAnimator.areAnimatorsEnabled()){
            column.alpha=.45f;column.translationY=px(20).toFloat()
            column.animate().alpha(1f).translationY(0f).setDuration(175).start()
        }
    }
    fun pin(title:String,hint:String,length:Int,submit:(String)->Unit):TvSheet{
        heading("БЕЗОПАСНОСТЬ",title)
        val help=label(hint,20,muted)
        column.put(help,64,3)
        val digits=StringBuilder()
        val dots=LinearLayout(host).apply{gravity=Gravity.CENTER}
        column.put(dots,56,6)
        val empty=shape(slate,12,border)
        val filled=shape(accent,12)
        repeat(length){
            dots.addView(View(host).apply{background=empty.constantState?.newDrawable()},
                LinearLayout.LayoutParams(px(21),px(21)).apply{setMargins(px(9),0,px(9),0)})
        }
        val keys=mutableListOf<View>()
        fun press(c:Char){
            when(c){
                '<'->if(digits.isNotEmpty())digits.deleteCharAt(digits.lastIndex)
                '#'->if(digits.length==length){
                    val result=digits.toString()
                    digits.clear();dismiss();submit(result);return
                }else{help.text="Введите $length цифр и выберите OK";return}
                else->if(digits.length<length)digits.append(c)
            }
            for(i in 0 until length) dots.getChildAt(i).background=
                (if(i<digits.length)filled else empty).constantState?.newDrawable()
            help.text=hint
            if(digits.length==length)keys.last().requestFocus()
        }
        for(row in listOf("123","456","789","<0#")){
            val line=LinearLayout(host)
            column.put(line,72,11)
            for(c in row){
                val titleText=when(c){'<'->"Стереть";'#'->"OK";else->c.toString()}
                val button=key(titleText,true){press(c)}
                button.id=View.generateViewId()
                keys.add(button)
                line.addView(button,LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(px(5),0,px(5),0)})
            }
        }
        keys.forEachIndexed{i,v->
            v.nextFocusLeftId=keys[if(i%3==0)i else i-1].id
            v.nextFocusRightId=keys[if(i%3==2)i else i+1].id
            v.nextFocusUpId=keys[if(i<3)i else i-3].id
            v.nextFocusDownId=keys[if(i>=9)i else i+3].id
        }
        first=keys.first()
        column.put(label("Назад   •   отменить",17,muted).apply{gravity=Gravity.CENTER},32,16)
        setOnKeyListener { _,code,e->
            if(code !in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9)false
            else{
                if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0)press('0'+(code-KeyEvent.KEYCODE_0))
                true
            }
        }
        return this
    }
    fun sources(ports:List<CameraFeed.Source>,selected:String?,choose:(CameraFeed.Source)->Unit):TvSheet{
        heading("КАМЕРЫ","Вход регистратора")
        column.put(label("Выбор сохранится после появления сигнала.",19,muted),45)
        val rows=LinearLayout(host).apply{orientation=LinearLayout.VERTICAL}
        for(p in ports){
            val text=p.name+"      "+when{p.id==selected->"•  выбран";p.connected->"•  подключён";else->""}
            val b=key(text){dismiss();choose(p)}
            rows.put(b,74,10)
            if(first==null||p.id==selected)first=b
        }
        if(ports.isEmpty())rows.put(label("Телевизор не вернул входы HDMI.",20,muted),65)
        column.put(ScrollView(host).apply{addView(rows)},minOf(420,84*ports.size.coerceAtLeast(1)),10)
        val cancel=key("Назад"){dismiss()}
        column.put(cancel,60,24)
        if(first==null)first=cancel
        return this
    }
    fun picker(current:String,apply:(String,TvSheet)->Unit):TvSheet{
        heading("НАСТРОЙКИ","Оформление главной")
        val body=LinearLayout(host)
        val options=LinearLayout(host).apply{orientation=LinearLayout.VERTICAL}
        body.put(options,405,w=320)
        val photo=ImageView(host).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setBackgroundColor(Color.BLACK)}
        body.addView(photo,LinearLayout.LayoutParams(px(720),px(405)).apply{leftMargin=px(32)})
        column.put(body,405,21)
        val info=label("↑ ↓   Предпросмотр      OK   Применить      Назад   Отмена",19,muted)
        column.put(info,38,20)
        column.put(label("На примерах — условные данные. Закреплённые камеры останутся на главной.",17,muted),32)
        val worker=Executors.newSingleThreadExecutor()
        var index=0
        fun preview(id:String){
            val expected=++index
            if(worker.isShutdown)return
            worker.execute{
                val bm=runCatching{host.assets.open("samples/$id.jpg").use{
                    BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=2})
                }}.getOrNull()
                host.runOnUiThread{
                    if(isShowing&&expected==index&&bm!=null)photo.setImageBitmap(bm)
                    else bm?.recycle()
                }
            }
        }
        themes.entries.forEachIndexed{i,(id,name)->
            val row=key((if(id==current)"●   " else "     ")+name,focused={preview(id)}){
                if(id==current)dismiss()
                else{
                    locked=true; info.text="Применяю оформление «$name»…"
                    apply(id,this)
                }
            }
            options.put(row,73,if(i==0)0 else 10)
            if(id==current)first=row
        }
        setOnDismissListener{index++;worker.shutdownNow();photo.setImageDrawable(null)}
        return this
    }
}

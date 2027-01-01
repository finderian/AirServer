package ru.airserver.tv

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.RectF
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.roundToInt

/** One local TV session, shared by the dashboard, camera page and full-screen view. */
internal class CameraFeed(
    private val host:Activity,private val root:FrameLayout,private val prefs:SharedPreferences,
    private val report:(String,String,String)->Unit
){
    data class Source(val id:String,val name:String,val connected:Boolean)
    private val manager get()=host.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
    private var target:RectF?=null
    private var video:TvView?=null
    private var active=false
    private var full=false
    private var live=false
    private var leaving=false
    private var attempted:String?=null
    private var failures=0
    private var last=prefs.getString("camera",null)
    private var current:Source?=null
    private val restart=Runnable{if(active&&target!=null&&!live)tune()}
    private val timeout=Runnable{if(active&&target!=null&&!live)failed("Нет изображения")}
    init{
        root.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
            if(r-l!=or-ol||b-t!=ob-ot)resize()
        }
    }

    fun inputs():List<Source> = runCatching{
        val service=manager?:return emptyList()
        service.tvInputList.filter{it.isPassthroughInput&&it.type==TvInputInfo.TYPE_HDMI}
            .mapIndexed{index,info->
                val title=runCatching{info.loadLabel(host)?.toString()}.getOrNull()
                val available=runCatching{service.getInputState(info.id)==TvInputManager.INPUT_STATE_CONNECTED}.getOrDefault(false)
                Source(info.id,title?.takeIf{it.isNotBlank()}?:"HDMI ${index+1}",available)
            }
    }.getOrDefault(emptyList())

    fun selected()=attempted?:last
    fun select(input:Source){
        attempted=input.id
        failures=0
        if(active&&target!=null)tune()
    }
    fun setActive(on:Boolean){
        if(on==active)return
        active=on
        if(!on)release() else if(target!=null)tune()
    }
    fun place(box:RectF?){
        if(target==box)return
        target=box
        if(box==null)release()
        else if(active){
            if(video==null)tune() else resize()
        }
    }
    private fun resize(){
        val v=video?:return
        val slot=target?:return
        val w=root.width
        val h=root.height
        if(w==0||h==0)return
        val s=minOf(w/1600f,h/900f)
        val x=if(full)0f else slot.left
        val y=if(full)0f else slot.top
        val width=if(full)1600f else slot.width()
        val height=if(full)900f else slot.height()
        v.layoutParams=FrameLayout.LayoutParams((width*s).roundToInt(),(height*s).roundToInt()).apply{
            leftMargin=((w-1600*s)*.5f+x*s).roundToInt()
            topMargin=((h-900*s)*.5f+y*s).roundToInt()
        }
    }
    fun expand():Boolean{
        if(video==null||!live)return false
        full=true;leaving=false;resize()
        return true
    }
    fun handle(key:KeyEvent):Boolean{
        if(!full)return false
        when(key.keyCode){
            KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE,KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_BUTTON_B->{
                if(key.action==KeyEvent.ACTION_DOWN&&key.repeatCount==0)leaving=true
                if(key.action==KeyEvent.ACTION_UP&&leaving){full=false;leaving=false;resize()}
            }
            KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT->Unit
            else->return false
        }
        return true
    }
    private fun release(){
        root.removeCallbacks(restart);root.removeCallbacks(timeout)
        full=false;live=false;leaving=false
        val old=video
        video=null
        if(old!=null){
            runCatching{old.reset()}
            root.removeView(old)
        }
        host.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun failed(reason:String){
        release()
        report(current?.name?:"Вход HDMI",reason,"Проверьте вход или сигнал регистратора")
        val delay=when(failures++){0->3500L;1->8000L;else->20000L}
        if(active&&target!=null)root.postDelayed(restart,delay)
    }
    private fun tune(){
        release()
        if(!active||target==null)return
        val input=inputs().firstOrNull{it.id==selected()}
        current=input
        if(input==null){
            if(selected()!=null)failed("Вход пока недоступен")
            else report("Вход HDMI","Источник не выбран","Выберите вход регистратора")
            return
        }
        report(input.name,input.name+"   ·   Подключение…","Ожидание сигнала")
        try {
            host.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            val v=TvView(host)
            video=v
            v.isFocusable=false;v.isFocusableInTouchMode=false
            v.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
            root.addView(v,FrameLayout.LayoutParams(1,1))
            resize()
            v.setCallback(object:TvView.TvInputCallback(){
                override fun onVideoAvailable(id:String){
                    if(video!==v)return
                    root.removeCallbacks(timeout)
                    live=true;failures=0
                    if(last!=id)prefs.edit().putString("camera",id).apply()
                    last=id
                    report(input.name,input.name+"   ·   Есть сигнал","")
                }
                override fun onConnectionFailed(id:String){if(video===v)failed("Ошибка подключения")}
                override fun onDisconnected(id:String){if(video===v)failed("Вход отключён")}
                override fun onVideoUnavailable(id:String,reason:Int){
                    if(video!==v)return
                    if(full){full=false;resize()}
                    live=false
                    report(input.name,input.name+"   ·   Ожидание сигнала","Нет сигнала")
                    root.removeCallbacks(timeout)
                    root.postDelayed(timeout,10000)
                }
            })
            v.setStreamVolume(0f)
            root.postDelayed(timeout,10000)
            v.tune(input.id,TvContract.buildChannelUriForPassthroughInput(input.id))
        }catch(e:RuntimeException){failed("Вход недоступен")}
    }
}

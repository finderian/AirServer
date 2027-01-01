package ru.airserver.tv

import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.ParcelFileDescriptor
import android.view.*
import android.widget.*
import org.json.JSONObject
import java.io.*
import java.util.concurrent.Executors

internal class FileDialog(private val host:Activity,private val entry:JSONObject,private val source:(Long)->InputStream):
    Dialog(host,android.R.style.Theme_Material_NoActionBar_Fullscreen){
    private val name=entry.getString("name")
    private val mime=entry.optString("mime")
    private val ext=name.substringAfterLast('.',"").lowercase()
    private val size=entry.getLong("size")
    private val main=Handler(host.mainLooper)
    private val io=Executors.newSingleThreadExecutor()
    private val root=FrameLayout(host)
    private val image=ImageView(host)
    private val caption=TextView(host).apply{
        setTextColor(Color.WHITE);textSize=17f;gravity=Gravity.CENTER
        setPadding(22,16,22,16);setBackgroundColor(0xe511171a.toInt())
    }
    private var player:MediaPlayer?=null
    private var videoSource:RemoteBytes?=null
    private var ready=false
    @Volatile private var stopped=false
    @Volatile private var pending:InputStream?=null
    private var pdf:PdfRenderer?=null
    private var page=0
    private var pages=0
    private var changing=false
    private val hide=Runnable{if(ready&&player?.isPlaying==true)caption.visibility=View.INVISIBLE}
    private fun note(msg:String,auto:Boolean=false){
        caption.text=msg;caption.visibility=View.VISIBLE
        main.removeCallbacks(hide)
        if(auto)main.postDelayed(hide,3500)
    }
    override fun onStart(){
        super.onStart()
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root.setBackgroundColor(Color.BLACK)
        root.addView(image,FrameLayout.LayoutParams(-1,-1))
        root.addView(caption,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        setContentView(root)
        note("Открываю $name…")
        when{
            size<=0->note("Файл пуст или размер неизвестен")
            mime.startsWith("video/")||mime.startsWith("audio/")||ext in listOf("mp4","mkv","webm","avi","mp3","m4a","ogg","flac","wav","mov","aac","ts")->play()
            mime.startsWith("image/")||ext in listOf("jpg","jpeg","png","webp","bmp","heic")->load(false)
            mime=="application/pdf"||ext=="pdf"->load(true)
            mime.startsWith("text/")||ext in listOf("txt","md","log","json","csv")->readTextFile()
            else->note("$name\n$mime  •  $size байт\nДля этого формата нет просмотра на ТВ. Назад — к файлам.")
        }
    }
    private fun background(job:()->Unit){
        io.execute{
            try{job()}catch(e:Exception){main.post{if(!stopped){changing=false;note("Файл не открылся. Проверьте формат, связь и PIN.")}}}
            finally{pending=null}
        }
    }
    private fun readTextFile()=background{
        val text=source(0).use{
            pending=it
            val buffer=CharArray(64000)
            val length=it.reader().readFullyUpTo(buffer)
            String(buffer,0,length)+(if(length==buffer.size)"\n… Показано начало файла" else "")
        }
        main.post{
            if(!stopped){
                val scroll=ScrollView(host)
                scroll.addView(TextView(host).apply{textSize=18f;setTextColor(Color.WHITE);setPadding(55,40,55,120);setText(text)})
                root.addView(scroll,0,FrameLayout.LayoutParams(-1,-1));scroll.requestFocus()
                note(name)
            }
        }
    }
    private fun Reader.readFullyUpTo(buffer:CharArray):Int{
        var pos=0
        while(pos<buffer.size){
            val n=read(buffer,pos,buffer.size-pos)
            if(n<=0)break
            pos+=n
        }
        return pos
    }
    private fun load(document:Boolean){
        if(size>96L*1024*1024){note("Файл больше 96 МиБ. Предпросмотр недоступен.");return}
        background {
            val file=File.createTempFile("airview-",".cache",host.cacheDir)
            try{
                source(0).use { input->
                    pending=input
                    file.outputStream().use{output->check(input.copyTo(output,65536)==size)}
                }
                if(stopped)return@background
                if(document){
                    val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
                    pdf=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
                    pages=pdf!!.pageCount
                    renderPage(0)
                }else{
                    val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeFile(file.path,options)
                    options.inJustDecodeBounds=false
                    while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1)>2304)
                        options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
                    val bitmap=requireNotNull(BitmapFactory.decodeFile(file.path,options))
                    main.post{if(!stopped){image.setImageBitmap(bitmap);note(name);main.postDelayed({caption.visibility=View.INVISIBLE},2400)}}
                }
            }finally{file.delete()}
        }
    }
    private fun renderPage(index:Int){
        val bitmap=pdf!!.openPage(index).use{p->
            val scale=minOf(1840f/p.width,970f/p.height)
            Bitmap.createBitmap((p.width*scale).toInt(),(p.height*scale).toInt(),Bitmap.Config.ARGB_8888).apply{
                eraseColor(Color.WHITE);p.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
        main.post{if(!stopped){page=index;changing=false;image.setImageBitmap(bitmap);note("←   ${index+1} / $pages   →")}}
    }
    private fun play(){
        val surface=SurfaceView(host)
        root.addView(surface,0,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        val bytes=RemoteBytes(size,source)
        videoSource=bytes
        surface.holder.addCallback(object:SurfaceHolder.Callback{
            override fun surfaceCreated(holder:SurfaceHolder){
                if(stopped||player!=null)return
                try {
                    val mp=MediaPlayer()
                    player=mp
                    mp.setDisplay(holder)
                    mp.setOnVideoSizeChangedListener{_,w,h->
                        if(w>0&&h>0&&root.width>0){
                            val ratio=minOf(root.width.toFloat()/w,root.height.toFloat()/h)
                            surface.layoutParams=FrameLayout.LayoutParams((w*ratio).toInt(),(h*ratio).toInt(),Gravity.CENTER)
                        }
                    }
                    mp.setOnErrorListener{_,_,_->ready=false;note("Нет воспроизведения. Проверьте кодек или подключение.");true}
                    mp.setOnCompletionListener{note("Конец   •   OK — повторить")}
                    mp.setOnPreparedListener{
                        if(!stopped){
                            ready=true;it.start()
                            note("$name   •   OK — пауза    ← →  10 с",it.videoWidth>0)
                        }
                    }
                    mp.setDataSource(object:MediaDataSource(){
                        override fun getSize()=bytes.length
                        override fun close()=bytes.close()
                        override fun readAt(p:Long,b:ByteArray,o:Int,n:Int)=bytes.readAt(p,b,o,n)
                    })
                    mp.prepareAsync()
                }catch(e:Exception){note("Формат недоступен на этом телевизоре")}
            }
            override fun surfaceChanged(holder:SurfaceHolder,format:Int,w:Int,h:Int){}
            override fun surfaceDestroyed(holder:SurfaceHolder){player?.setDisplay(null)}
        })
    }
    override fun dispatchKeyEvent(e:KeyEvent):Boolean{
        val code=e.keyCode
        val direction=when(code){
            KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_MEDIA_REWIND->-1
            KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_MEDIA_FAST_FORWARD->1
            else->0
        }
        if(direction!=0&&pages>0){
            if(e.action==KeyEvent.ACTION_DOWN&&!changing){
                changing=true
                val next=(page+direction).coerceIn(0,pages-1)
                background{renderPage(next)}
            }
            return true
        }
        val mp=player
        if(mp!=null&&ready&&(direction!=0||code in listOf(KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE))){
            if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0)runCatching{
                if(direction!=0){
                    val to=(mp.currentPosition+10000*direction).coerceIn(0,maxOf(0,mp.duration))
                    mp.seekTo(to.toLong(),MediaPlayer.SEEK_CLOSEST_SYNC)
                    note("${to/1000} с / ${mp.duration/1000} с",true)
                }else if(code==KeyEvent.KEYCODE_MEDIA_PAUSE||mp.isPlaying&&code!=KeyEvent.KEYCODE_MEDIA_PLAY){
                    mp.pause();note("Пауза   •   OK — продолжить")
                }else{mp.start();note(name,mp.videoWidth>0)}
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }
    override fun onStop(){
        stopped=true;ready=false;main.removeCallbacksAndMessages(null)
        val mp=player;player=null
        val stream=pending
        Thread({videoSource?.close();runCatching{stream?.close()}},"stop-file").start()
        if(mp!=null) {
            mp.setOnPreparedListener(null);mp.setOnCompletionListener(null);mp.setOnErrorListener(null)
            Thread({mp.release()},"release-player").start()
        }
        io.execute{pdf?.close()};io.shutdown()
        image.setImageDrawable(null)
        super.onStop()
    }
}

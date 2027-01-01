package ru.airserver.tv

import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.*
import android.widget.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

internal class CatalogDialog(private val owner:Activity,private val api:LiveLink,private val files:Boolean):
    Dialog(owner,android.R.style.Theme_Material_NoActionBar_Fullscreen){
    private val u=owner.resources.displayMetrics.widthPixels/100
    private val main=android.os.Handler(owner.mainLooper)
    private val worker=Executors.newSingleThreadExecutor()
    private val title=text(2.2f,0xfff4f7fa.toInt())
    private val sub=text(1.4f,0xff93d9cf.toInt())
    private val summary=text(1.55f,0xffe0ecf3.toInt())
    private val tip=text(1.26f,0xffadbecc.toInt())
    private val list=ListView(owner)
    private var data=listOf<JSONObject>()
    private var session=""
    private var player:FileDialog?=null
    private data class Page(val path:String,val page:Int,val position:Int)
    private val history=ArrayDeque<Page>()
    private var path=""
    private var page=0
    private var serial=0
    private var waiting=false
    private var closed=false
    private val refresh=Runnable{if(!closed&&!waiting)load(true)}
    private fun text(size:Float,ink:Int)=TextView(owner).apply{
        setTextColor(ink);setTextSize(0,size*u);setPadding(u,u/2,u,u/2)
    }
    private fun size(n:Long):String{
        if(n<0)return "—"
        val units=arrayOf("Б","КиБ","МиБ","ГиБ","ТиБ")
        var v=n.toDouble();var i=0
        while(v>=1024&&i<units.lastIndex){i++;v/=1024}
        return String.format(Locale.getDefault(),"%.1f %s",v,units[i])
    }
    private fun time(n:Long)=if(n<=0)"—" else SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.ROOT).format(Date(n*1000))
    private fun name(j:JSONObject)=j.optString("name").replace(Regex("[\\p{Cntrl}\\u202a-\\u202e]")," ").take(250)
    private fun client(j:JSONObject):String{
        val rate=j.optJSONArray("rate")
        val usage=j.optJSONArray("usage")
        val route=when(j.optString("mode")){"smart"->"Автоматически";"direct"->"Напрямую";"vpn"->"VPN";else->"—"}
        val until=j.optLong("until")
        val policy=when{until<0->"Заблокирован";until>System.currentTimeMillis()/1000->"Пауза до "+time(until);else->route}
        val down=j.optInt("down");val up=j.optInt("up")
        return listOf(name(j).take(45),if(j.optBoolean("online"))"В сети" else "Вне сети",
            "IP   "+j.optString("ip"),"MAC   "+j.optString("mac"),
            "Последняя связь   "+time(j.optLong("seen")),
            "Приём   "+rate?.optDouble(0)+" Мбит/с","Отдача   "+rate?.optDouble(1)+" Мбит/с",
            "Получено   "+size(usage?.optLong(0)?:0L),"Отправлено   "+size(usage?.optLong(1)?:0L),
            "Маршрут   $policy","Лимит ↓ ↑   "+(if(down+up==0)"Нет" else "$down / $up Мбит/с")).joinToString("\n")
    }
    private fun details(pos:Int){
        val j=data.getOrNull(pos)?:return
        summary.text=when{
            j.has("nav")->j.getString("name")
            !files->client(j)
            else->name(j)+"\n\n"+(if(j.optBoolean("dir"))"Папка" else j.optString("mime"))+
                "\n"+size(j.optLong("size"))+"\nИзменено   "+time(j.optLong("modified"))
        }
    }
    private val adapter=object:BaseAdapter(){
        override fun getCount()=data.size
        override fun getItem(position:Int)=data[position]
        override fun getItemId(position:Int)=position.toLong()
        override fun getView(position:Int,old:View?,parent:ViewGroup):View{
            val v=old as? TextView?:text(1.6f,Color.WHITE).apply{
                isSingleLine=true;ellipsize=TextUtils.TruncateAt.MIDDLE;gravity=Gravity.CENTER_VERTICAL
                layoutParams=AbsListView.LayoutParams(-1,u*5)
            }
            val j=data[position]
            v.text=when{
                j.has("nav")->name(j)
                files->(if(j.optBoolean("dir"))"▸   " else "     ")+name(j)
                else->(if(j.optBoolean("online"))"●   " else "○   ")+name(j)+"     "+j.optString("ip")
            }
            return v
        }
    }
    override fun onStart(){
        super.onStart()
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val root=LinearLayout(owner).apply{
            orientation=LinearLayout.VERTICAL;setBackgroundColor(0xff101518.toInt());setPadding(3*u,2*u,3*u,2*u)
        }
        root.addView(title)
        sub.maxLines=1;sub.ellipsize=TextUtils.TruncateAt.START
        root.addView(sub)
        val body=LinearLayout(owner)
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        list.selector=GradientDrawable().apply{cornerRadius=u*.65f;setColor(0xffa8400b.toInt())}
        list.adapter=adapter
        list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onItemSelected(p:AdapterView<*>,v:View?,pos:Int,id:Long)=details(pos)
            override fun onNothingSelected(p:AdapterView<*>){}
        }
        list.setOnItemClickListener{_,_,pos,_->select(pos)}
        body.addView(list,LinearLayout.LayoutParams(53*u,-1))
        summary.setLineSpacing(u*.43f,1f)
        body.addView(ScrollView(owner).apply{isFocusable=false;addView(summary)},LinearLayout.LayoutParams(0,-1,1f))
        root.addView(tip)
        setContentView(root)
        title.text=if(files)"AirCloud   /   Все файлы" else "Сеть   /   Все клиенты"
        sub.text="Загрузка…"
        tip.text=if(files)"OK   открыть     •     →   обновить папку     •     Назад   вернуться" else "↑ ↓   выбор     •     OK   карточка клиента     •     Назад   к сети"
        list.requestFocus()
        if(!files)load()
    }
    fun unlock(pin:String){
        worker.execute{
            val j=runCatching{api.query(JSONObject().put("op","unlock").put("pin",pin))}.getOrNull()
            main.post{
                val key=j?.optString("session").orEmpty()
                if(closed){lock(key);return@post}
                if(key.isEmpty()){
                    sub.text=when(j?.optString("error")){
                        "pin"->"Неверный PIN. Нажмите «Назад» и повторите."
                        "limited"->"Слишком много попыток. Подождите 5 минут."
                        else->"Не удалось открыть AirCloud. Проверьте соединение."
                    }
                }else {session=key;load()}
            }
        }
    }
    private fun load(auto:Boolean=false,at:Int=0){
        main.removeCallbacks(refresh)
        val generation=++serial
        waiting=true
        if(!auto){
            sub.text="Загрузка…";data=emptyList();adapter.notifyDataSetChanged();summary.text=""
        }
        val q=if(files)JSONObject().put("op","list").put("session",session).put("path",path).put("offset",page*100)
            else JSONObject().put("op","clients")
        worker.execute{
            val reply=runCatching{api.query(q)}.getOrNull()
            main.post{
                if(closed||generation!=serial)return@post
                waiting=false
                val items=reply?.optJSONArray("items")
                if(items==null){
                    data=emptyList();adapter.notifyDataSetChanged();summary.text=""
                    sub.text=if(reply?.optString("error")=="locked")"Сеанс завершён. Откройте файлы заново." else "Данные недоступны. Нажмите → для повтора."
                }else{
                    val selected=data.getOrNull(list.selectedItemPosition)?.optString("mac")
                    val rows=MutableList(items.length()){items.getJSONObject(it)}
                    if(files){
                        val total=reply.optInt("count")
                        if(page>0)rows.add(0,JSONObject().put("nav",-1).put("name","Предыдущая страница"))
                        if(total>(page+1)*100)rows.add(JSONObject().put("nav",1).put("name","Следующая страница"))
                        sub.text=(if(path.isEmpty())"Главная папка" else path)+"   ·   "+(if(total==0)"Пусто" else "Элементов: $total")
                    }else sub.text="В сети: "+rows.count{it.optBoolean("online")}+"    •    Всего: "+rows.size
                    data=rows
                    val pos=if(auto)rows.indexOfFirst{it.optString("mac")==selected}.coerceAtLeast(0) else at
                    adapter.notifyDataSetChanged()
                    if(rows.isNotEmpty()){
                        val index=minOf(pos,rows.lastIndex)
                        if(list.selectedItemPosition!=index)list.setSelection(index)
                        details(index)
                        list.requestFocus()
                    }
                }
                if(!files)main.postDelayed(refresh,4000)
            }
        }
    }
    private var card:android.app.AlertDialog?=null
    private fun select(i:Int){
        val j=data.getOrNull(i)?:return
        if(!files){
            card=android.app.AlertDialog.Builder(owner).setTitle("Клиент сети").setMessage(client(j))
                .setPositiveButton("Назад",null).show()
            return
        }
        if(j.has("nav")){page+=j.getInt("nav");load();return}
        val child=(if(path.isEmpty())"" else "$path/")+j.getString("name")
        if(j.optBoolean("dir")){
            history.push(Page(path,page,i));path=child;page=0;load()
        }else{
            val key=session
            player=FileDialog(owner,j){offset->api.stream(JSONObject().put("op","read").put("path",child)
                .put("etag",j.getString("etag")).put("offset",offset).put("session",key))}.apply{show()}
        }
    }
    override fun dispatchKeyEvent(e:KeyEvent):Boolean{
        if(e.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT){
            if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0&&!waiting&&(!files||session.isNotEmpty()))load(false,list.selectedItemPosition.coerceAtLeast(0))
            return true
        }
        return super.dispatchKeyEvent(e)
    }
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION")
    override fun onBackPressed(){
        if(history.isEmpty()){dismiss();return}
        val p=history.pop()
        path=p.path;page=p.page;load(false,p.position)
    }
    private fun lock(key:String){
        if(key.isNotEmpty())Thread({runCatching{api.query(JSONObject().put("op","lock").put("session",key))}},"cloud-close").start()
    }
    override fun onStop(){
        closed=true;serial++;main.removeCallbacks(refresh)
        card?.dismiss();player?.dismiss();worker.shutdownNow();lock(session);session=""
        super.onStop()
    }
}

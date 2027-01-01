package ru.airserver.tv

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.app.AlertDialog
import android.widget.Toast
import android.view.KeyEvent

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private var panel: PanelView? = null
    private var feed:CameraFeed?=null
    private var switcher:Thread?=null
    private var skin="device"
    private val accent get()=Color.parseColor(when(skin){
        "pulse"->"#c2f577"; "horizon","circuit"->"#5dedff";"night"->"#edb8ff";else->"#ff823e"
    })
    private var loader: Thread? = null
    private var resumed = false
    private var live:LiveLink?=null
    private var dialog:android.app.Dialog?=null
    private var state=Snapshot.offline("Подключение…")
    private val prefs by lazy {getSharedPreferences("airserver_tv", MODE_PRIVATE)}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val splash = TextView(this).apply {
            text = "AirServer TV"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        setContentView(splash)
        loader = Thread({
            try {
                // The initial SharedPreferences read can wait for disk I/O.
                val prefs = getSharedPreferences("airserver_tv", MODE_PRIVATE)
                val initial = DisplayState(
                    ambient = prefs.getInt("ambient", 0).coerceIn(0, 2),
                    awake = prefs.getBoolean("awake", true),
                    pinned = prefs.getBoolean("pinCamera",prefs.contains("camera"))
                )
                val theme=prefs.getString("theme","device")?.takeIf { it in themes }?:"device"
                val demo = SceneLoader(assets,theme).load()
                val data = assets.open("sample.json").bufferedReader().use { it.readText() }
                val sample = Snapshot.parse(org.json.JSONObject(data))
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    skin=theme
                    val root=FrameLayout(this)
                    val ambient = Ambient(this,demo.wallpaper)
                    state=sample
                    val camera=CameraFeed(this,root,prefs){port,signal,hint->panel?.cameraState(port,signal,hint)}
                    feed=camera
                    val view = PanelView(this, demo, initial, prefs, ambient, camera, ::command, ::finish)
                    panel = view
                    root.addView(ambient)
                    root.addView(view)
                    setContentView(root)
                    camera.setActive(resumed)
                    view.requestFocus()
                    view.setInteractive(resumed && hasWindowFocus())
                    view.snapshot(sample)
                }
            } catch (_: InterruptedException) {
                return@Thread
            } catch (failure: Exception) {
                Log.e("AirServerTV", "Cannot load bundled demo", failure)
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) splash.text = "Не удалось открыть AirServer TV"
                }
            }
        }, "airserver-assets").apply { start() }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        feed?.setActive(true)
        live?.resume()
        panel?.setInteractive(hasWindowFocus())
    }

    override fun onPause() {
        resumed = false
        feed?.setActive(false)
        live?.pause()
        dialog?.dismiss()
        panel?.setInteractive(false)
        super.onPause()
    }

    private fun message(text:String){
        if(!isFinishing&&!isDestroyed)Toast.makeText(this,text,Toast.LENGTH_LONG).show()
    }

    private fun command(action:String){
        when {
            action=="themes" -> {
                dialog=TvSheet(this,1150,accent).picker(skin,::applyTheme).also{it.show()}
                return
            }
            action=="hdmi" -> {panel?.cameras();return}
            action=="source" -> {sourcePicker(false);return}
            action=="pinCamera" -> {
                val on=panel?.pinned!=true
                if(on&&feed?.selected()==null)sourcePicker(true)
                else {
                    panel?.setPinned(on)
                    message(if(on)"Камеры закреплены на главной" else "Обычный главный экран")
                }
                return
            }
            action=="full" -> {if(feed?.expand()!=true)sourcePicker(false);return}
            action.startsWith("info|") -> {
                val parts=action.split('|')
                val key=parts[2].removePrefix("$")
                val current=if(parts[2].startsWith('$')) state.fields[key]?:"Нет данных" else parts[2]
                val extra=when {
                    key.startsWith("ssd")||key.startsWith("hdd")->{
                        val k=key.take(3)
                        listOf("Объём" to k+"Total","Свободно" to k+"Free","SMART" to k+"Smart","Температура" to k+"Temp")
                    }
                    key in listOf("http","nginx","site","last")->listOf("Публикация" to "site","Ответ DecorX" to "http","Nginx" to "nginx","Последняя команда" to "last")
                    key in listOf("pg","php","redis","lanCloud","cloud","vault")->listOf("Nextcloud" to "version","Облако" to "cloud","PHP" to "php","PostgreSQL" to "pg","Redis" to "redis","Хранилище" to "vault")
                    parts[3]=="Резервная копия"->listOf("Итог" to "result","Последнее завершение" to "finished","Таймер" to "schedule")
                    parts[3] in listOf("Сеть","AirRouter","Локальная сеть","Приём","Отдача")->listOf("Шлюз" to "router","Клиенты онлайн" to "clients","Линия" to "speed","Приём" to "m3","Отдача" to "m4","VPN" to "vpn")
                    else->listOf("Система" to "spec","Время работы" to "uptime","Загрузка" to "m0","Температура" to "m1","Память" to "memory","Дата замера" to "time")
                }
                val desc=extra.filter{it.second!=key}.joinToString("\n"){it.first+"    "+(state.fields[it.second]?:"—")}
                dialog=AlertDialog.Builder(this).setTitle(parts[1]).setMessage("$current\n\n$desc").setPositiveButton("Назад",null).show()
                return
            }
        }
        val link=live ?: return message("Демо · команды сервера недоступны")
        if(action=="pair"){
            keypad("Код с компьютера","На ПК откройте «Код для ТВ». Введите 8 цифр с экрана ПК.",8){code->
                keypad("Придумайте PIN","6 цифр для подтверждения команд. Запомните их.",6){pin->
                    keypad("Повторите PIN","Подтвердите PIN для управления сервером.",6){again->
                        if(pin==again)link.send("pair",pin,code) else message("PIN не совпал. Повторите привязку в настройках")
                    }
                }
            }
            return
        }
        if(!link.connected){message("Нет соединения. Проверьте раздел настроек");return}
        if(action=="clients"){
            dialog=CatalogDialog(this,link,false).apply{show()}
            return
        }
        if(action=="files"){
            keypad("Файлы AirCloud","Введите PIN управления телевизором.",6){pin->
                dialog=CatalogDialog(this,link,true).apply{show();unlock(pin)}
            }
            return
        }
        val prompt=when(action){
            "backup"->"Запустить резервное копирование?"
            "check"->"Проверить конфигурацию Nginx?"
            "reload"->"Проверить и применить конфигурацию Nginx?"
            "site-on"->"Открыть доступ к DecorX?"
            "site-off"->"Закрыть доступ к DecorX для всех посетителей?"
            "reboot"->"Перезагрузить AirServer? Интернет и сайты временно отключатся."
            else->return
        }
        dialog=AlertDialog.Builder(this).setTitle("AirServer").setMessage(prompt)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Продолжить"){_,_-> keypad("PIN для команды",prompt,6){link.send(action,it)} }
            .show().also{it.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()}
    }

    private fun sourcePicker(pin:Boolean){
        val camera=feed?:return
        dialog=TvSheet(this,680,accent).sources(camera.inputs(),camera.selected()){input->
            camera.select(input)
            if(pin)panel?.setPinned(true)
        }.also{it.show()}
    }

    private fun applyTheme(id:String,box:TvSheet){
        switcher?.interrupt()
        switcher=Thread({
            val scene=runCatching{SceneLoader(assets,id).load()}.getOrNull()
            runOnUiThread {
                if(!resumed||isFinishing||isDestroyed||!box.isShowing||dialog!==box)return@runOnUiThread
                if(scene!=null){
                    skin=id
                    prefs.edit().putString("theme",id).apply()
                    panel?.changeTheme(scene)
                }else message("Не удалось загрузить оформление")
                box.dismiss()
            }
        },"tv-theme").apply{start()}
    }

    private fun keypad(title:String,hint:String,length:Int,submit:(String)->Unit) {
        if(!resumed||isFinishing||isDestroyed)return
        dialog=TvSheet(this,650,accent).pin(title,hint,length,submit).also{it.show()}
    }

    override fun dispatchKeyEvent(event:KeyEvent):Boolean{
        if(feed?.handle(event)==true)return true
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        panel?.setInteractive(resumed && hasFocus)
        if (hasFocus) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    @Deprecated("Compatibility with YaOS on Android 9")
    override fun onBackPressed() {
        val current = panel
        if (current == null) finish() else current.back()
    }

    override fun onDestroy() {
        panel?.setInteractive(false)
        feed?.setActive(false)
        switcher?.interrupt()
        loader?.interrupt()
        super.onDestroy()
    }
}

package ru.airserver.tv

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal class Snapshot(val fields: Map<String,String>, val series: List<List<Double>> = emptyList(),
                       val ratios: Map<String,Double> = emptyMap(), val online:Boolean=false) {
    companion object {
        fun offline(reason:String) = Snapshot(mapOf("badge" to "НЕТ", "health" to reason,
            "connection" to reason, "gateway" to "Данные недоступны"))
        private fun num(n:Double):String = String.format(Locale.US,"%.1f",n).removeSuffix(".0").replace('.',',')
        private fun gib(bytes:Long) = num(bytes / 1073741824.0)
        private fun date(seconds:Long,format:String) =
            SimpleDateFormat(format,Locale.ROOT).format(Date(seconds*1000))

        fun parse(j:JSONObject): Snapshot {
            val f=mutableMapOf<String,String>()
            val ratios=mutableMapOf<String,Double>()
            val raw=j.getJSONArray("series")
            val charts=List(5){ k -> (0 until raw.length()).mapNotNull{ i ->
                raw.getJSONArray(i).optDouble(k,Double.NaN).takeIf { it.isFinite() }
            } }
            f["badge"]="DEMO"
            f["connection"]="Демонстрационные данные"
            f["time"]=date(j.getLong("at"),"HH:mm:ss")
            f["last"]=j.optString("last","—")
            val up=j.getLong("uptime")
            f["uptime"]="В работе ${up/86400} д ${up/3600%24} ч ${up/60%60} мин"
            val total=j.getLong("total")
            val ram=j.getLong("ram")
            ratios["ram"]=ram.toDouble()/total
            f["ramPct"]=(100.0*ram/total).roundToInt().toString()+"%"
            f["total"]=gib(total)+" ГиБ"
            f["memUnit"]="/ "+f["total"]
            f["memory"]=gib(ram)+" из "+f["total"]
            f["free"]=gib(total-ram)+" ГиБ"
            f["spec"]="Ubuntu 26.04  •  i5-8400  •  6 ядер  •  "+f["total"]
            f["period"]="${(raw.length()-1).coerceAtLeast(0)} с назад"
            val units=listOf(" %"," °C"," %"," Мбит/с"," Мбит/с")
            for((k,a) in charts.withIndex()){
                val n=a.lastOrNull()?:continue
                val v=when(k){0,1->n.roundToInt().toString();2->gib(ram);else->num(n)}
                f["v$k"]=v
                f["m$k"]=v+if(k==2)" ГиБ" else units[k]
                val min=num(a.minOrNull()!!)
                val max=num(a.maxOrNull()!!)
                f["min$k"]=min+units[k]
                f["max$k"]=max+units[k]
                f["range$k"]="$min – $max"+units[k]
                if(k==1)ratios["temp"]=n/100
                if(k==0)ratios["cpu"]=n/100
            }
            val disks=j.optJSONArray("disks")
            val storage=j.optJSONArray("storage")
            for((i,d) in listOf("ssd","hdd").withIndex()){
                storage?.optJSONArray(i)?.let {
                    val used=it.getLong(0);val size=it.getLong(1)
                    val ratio=used.toDouble()/size
                    ratios[d]=ratio
                    f[d+"Size"]=gib(used)+" из "+gib(size)+" ГиБ"
                    f[d+"Used"]=gib(used)+" ГиБ"
                    f[d+"Free"]=gib(it.getLong(2))+" ГиБ"
                    f[d+"Total"]=gib(size)+" ГиБ"
                    f[d+"Avail"]="Свободно "+f[d+"Free"]
                    f[d+"Pct"]=(ratio*100).roundToInt().toString()+"%"
                }
                disks?.optJSONArray(i)?.let {
                    if(!it.isNull(1)) f[d+"Temp"]="${it.getInt(1)} °C"
                    if(!it.isNull(0)) f[d+"Smart"]=if(it.getBoolean(0))"В норме" else "Ошибка"
                }
            }
            val smart=listOf(f["ssdSmart"],f["hddSmart"])
            f["smart"]=when { "Ошибка" in smart->"SMART • ошибка";null in smart->"SMART • нет данных";else->"SMART в норме" }
            val services=mapOf("nginx" to "nginx","php" to "php8.5-fpm","pg" to "postgresql@18-main",
                "redis" to "redis-server","vault" to "aircloud-vault","lanCloud" to "aircloud-lan","devices" to "airpanel-devices")
            val sv=j.optJSONObject("services")
            var good=0
            if(sv!=null){
                for((id,unit) in services){
                    val on=sv.optBoolean(unit)
                    if(on)good++
                    f[id]=if(on)"Работает" else "Остановлена"
                }
                f["count"]="$good/${services.size}"
                f["backend"]=if(listOf("pg","php","redis").all{ f[it]=="Работает" })"В работе" else "Есть сбой"
            }
            j.optJSONObject("backup")?.let {
                f["result"]=when{
                    it.optBoolean("running")->"Идёт копирование"
                    it.isNull("finished")->"Нет истории"
                    it.optString("result")=="success"->"Успешно"
                    else->"Ошибка"
                }
                if(!it.isNull("finished")) f["finished"]=date(it.getLong("finished"),"dd.MM HH:mm")
                f["schedule"]=if(it.optBoolean("timer"))"Ежедневно" else "Таймер выключен"
            }
            j.optJSONObject("cloud")?.let {
                f["version"]="Nextcloud "+it.optString("versionstring")
                f["cloud"]=if(it.optBoolean("maintenance"))"Обслуживание" else if(it.optBoolean("installed"))"Доступен" else "Не настроен"
                f["maintenance"]=if(it.optBoolean("maintenance"))"Режим обслуживания" else "Обслуживание выключено"
            }
            j.optJSONObject("site")?.let {
                f["site"]=if(it.optBoolean("enabled"))"Включена" else "Отключена"
                f["http"]="HTTP "+it.optInt("http")
            }
            val serving=j.optString("router")=="serving"
            f["router"]=when {serving->"Шлюз";j.isNull("router")->"Нет данных";j.optString("router")=="standby"->"В резерве";else->j.optString("router")}
            f["gateway"]="AirRouter · "+f["router"]
            f["link"]=if(j.optString("link")=="up")"Ethernet" else "Нет связи"
            if(j.optInt("speed")>0)f["speed"]="${j.optInt("speed")} Мбит/с"
            if(!j.isNull("events"))f["event"]=j.optString("events")
            if(serving)j.optJSONObject("devices")?.let {
                if(it.has("online"))f["clients"]=it.getInt("online").toString()
                it.optJSONArray("vpn")?.let { v->f["vpn"]=num(v.getDouble(0))+" / "+num(v.getDouble(1))+" Мбит/с" }
            }
            f["health"]=when{
                "Ошибка" in smart||f["result"]=="Ошибка"||sv!=null&&good<6->"Проверьте сервер"
                sv==null||null in smart||ratios.size<3||f["cloud"]!="Доступен"||f["http"]!="HTTP 200"->"Сервер в сети"
                else->"Система в норме"
            }
            return Snapshot(f,charts,ratios,true)
        }
    }
}

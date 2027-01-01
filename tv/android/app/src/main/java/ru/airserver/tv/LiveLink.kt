package ru.airserver.tv

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLException

/** Encrypt the revocable TV credential locally. Neither PIN nor setup code is saved. */
internal class Vault(private val prefs:SharedPreferences){
    private val alias="airserver-tv-local"
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        val spec=KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        return KeyGenerator.getInstance("AES","AndroidKeyStore").run{init(spec);generateKey()}
    }
    fun load():String? {
        val data=prefs.getString("credential",null)?:return null
        return runCatching{
            val raw=Base64.decode(data,Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,raw,0,12))
            String(cipher.doFinal(raw,12,raw.size-12),Charsets.UTF_8)
        }.getOrNull()
    }
    fun save(token:String?){
        if(token==null){prefs.edit().remove("credential").apply();return}
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key())
        check(c.iv.size==12)
        check(prefs.edit().putString("credential",Base64.encodeToString(c.iv+c.doFinal(token.toByteArray()),Base64.NO_WRAP)).commit())
    }
}

internal class LiveLink(private val net:Transport,private val vault:Vault,
                       private val update:(Snapshot)->Unit,private val notify:(String)->Unit) {
    private val main=Handler(Looper.getMainLooper())
    @Volatile private var generation=0
    private var running=false
    private var working=false
    @Volatile private var token=vault.load()
    fun query(req:JSONObject)=net.single(req.put("token",token))
    fun stream(req:JSONObject)=net.stream(req.put("token",token))
    val paired get()=token!=null
    private var freshAt=0L
    val connected get()=running&&paired&&android.os.SystemClock.elapsedRealtime()-freshAt in 0L..5000L && freshAt>0
    fun pause(){running=false;generation++;freshAt=0}
    fun resume(){
        if(running)return
        running=true
        val id=++generation
        val key=token
        if(key==null){update(Snapshot.offline("Нужна привязка"));return}
        update(Snapshot.offline("Подключение…"))
        Thread({
            var delay=1000L
            while(id==generation){
                try {
                    net.exchange(JSONObject().put("op","watch").put("token",key)){ data->
                        if(id!=generation)return@exchange false
                        if(data.has("error")){
                            main.post { if(id==generation){
                                pause();token=null;vault.save(null)
                                update(Snapshot.offline("Привязка отозвана"))
                            }}
                            return@exchange false
                        }
                        val state=Snapshot.parse(data)
                        val arrival=android.os.SystemClock.elapsedRealtime()
                        main.post{if(id==generation){freshAt=arrival;update(state)}}
                        delay=1000L
                        id==generation
                    }
                    return@Thread
                }catch(e:Exception){
                    val reason=if(e is SSLException)"Ошибка сертификата" else "Нет связи с сервером"
                    main.post{if(id==generation){freshAt=0;update(Snapshot.offline(reason))}}
                    if(id!=generation)return@Thread
                    Thread.sleep(delay)
                    delay=minOf(10000L,delay*2)
                }
            }
        },"tv-watch").start()
    }
    fun send(action:String,pin:String,code:String=""){
        if(working){notify("Команда уже выполняется");return}
        val pairing=action=="pair"
        if(!pairing&&!connected){notify("Нет свежих данных. Команда не отправлена");return}
        val request=JSONObject().put("pin",pin)
        if(pairing)request.put("op","pair").put("code",code)
        else request.put("op","command").put("token",token).put("action",action).put("id",UUID.randomUUID().toString())
        working=true
        Thread({
            var newToken:String?=null
            val msg=try{
                val reply=net.single(request)
                when(reply.optString("error")){
                    "pin"->"Неверный PIN"
                    "limited"->"Слишком много попыток. Подождите 5 минут"
                    "code"->"Код недействителен. Получите новый на ПК"
                    "auth"->"Подключите телевизор заново"
                    "busy"->"Сервер занят"
                    "duplicate"->"Команда уже принята"
                    else->if(pairing){
                        val fresh=reply.getString("token")
                        vault.save(fresh);newToken=fresh
                        "Телевизор подключён"
                    }else if(!reply.optBoolean("success"))"Сервер не выполнил команду"
                    else when(action){
                        "backup"->"Запуск принят. Проверьте раздел копий"
                        "reboot"->"Запрос перезагрузки принят"
                        "check"->"Конфигурация Nginx проверена"
                        else->"Команда выполнена"
                    }
                }
            }catch(e:Exception){
                if(pairing)"Привязка не завершена. Проверьте сеть и код" else "Нет подтверждения. Проверьте журнал"
            }
            main.post{
                working=false
                if(newToken!=null){
                    val restart=running
                    pause();token=newToken
                    if(restart)resume()
                }
                if(running)notify(msg)
            }
        },"tv-action").start()
    }
}

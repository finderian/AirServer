package ru.airserver.tv

import java.io.InputStream
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.*
import org.json.JSONObject

internal class Transport(source:InputStream) {
    private val host="demo.invalid"
    private val cert=source.use{ CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
    private val factory=run {
        val roots=KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null,null)
            setCertificateEntry("airserver",cert)
        }
        val tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(roots) }
        SSLContext.getInstance("TLS").apply { init(null,tm.trustManagers,null) }.socketFactory
    }

    fun open(body:JSONObject): InputStream {
        val link=Socket()
        try {
            link.connect(InetSocketAddress(host,9447),3500)
            val tls=factory.createSocket(link,host,9447,true) as SSLSocket
                tls.soTimeout=if(body.optString("op")=="watch")5500 else 24000
                tls.sslParameters=tls.sslParameters.apply { endpointIdentificationAlgorithm="HTTPS" }
                tls.startHandshake()
                cert.checkValidity()
                check(tls.session.peerCertificates.first()==cert)
                tls.outputStream.write((body.toString()+"\n").toByteArray())
                tls.outputStream.flush()
                return object:FilterInputStream(BufferedInputStream(tls.inputStream,65536)){
                    override fun close(){link.close()}
                }
        }catch(e:Exception){link.close();throw e}
    }
    fun stream(body:JSONObject):InputStream{
        val pipe=open(body)
        try{
            val head=ByteArrayOutputStream()
            while(head.size()<2048){
                val b=pipe.read()
                if(b<0)throw java.io.EOFException()
                if(b==10)break
                head.write(b)
            }
            val reply=JSONObject(head.toString("UTF-8"))
            if(!reply.has("bytes"))throw java.io.IOException(reply.optString("error"))
            return pipe
        }catch(e:Exception){pipe.close();throw e}
    }
    fun exchange(body:JSONObject, receive:(JSONObject)->Boolean) {
        open(body).bufferedReader().use { input ->
            while(receive(JSONObject(input.readLine()?:throw java.io.EOFException()))) {}
        }
    }
    fun single(body:JSONObject):JSONObject{
        lateinit var response:JSONObject
        exchange(body){ response=it;false }
        return response
    }
}

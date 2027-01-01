package ru.airserver.tv

import java.io.Closeable
import java.io.InputStream
import java.io.IOException

/** Reuse the TLS stream for continuous playback. A seek opens a new range at the requested byte. */
internal class RemoteBytes(val length:Long,private val open:(Long)->InputStream):Closeable {
    @Volatile private var closed=false
    @Volatile private var input:InputStream?=null
    private var cursor=0L
    private val cache=ByteArray(256*1024)
    private var start=-1L
    private var count=0
    @Synchronized fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
        if(size==0)return 0
        if(closed||position<0||position>=length)return -1
        if(position>=start&&position<start+count){
            val n=minOf(size,count-(position-start).toInt())
            cache.copyInto(buffer,offset,(position-start).toInt(),(position-start).toInt()+n)
            return n
        }
        for(attempt in 0..1){
            try{
                if(input==null||cursor!=position){
                    input?.close()
                    input=open(position)
                    cursor=position
                }
                if(closed){input?.close();return -1}
                start=position;count=0
                val n=input!!.read(cache,0,minOf(cache.size.toLong(),length-position).toInt())
                if(n<=0)throw IOException("Stream ended early")
                count=n;cursor+=n
                val used=minOf(size,n)
                cache.copyInto(buffer,offset,0,used)
                return used
            }catch(e:Exception){
                runCatching{input?.close()};input=null
                if(closed)return -1
                if(attempt==1)throw IOException("Read failed",e)
            }
        }
        return -1
    }
    override fun close(){closed=true;runCatching{input?.close()}}
}

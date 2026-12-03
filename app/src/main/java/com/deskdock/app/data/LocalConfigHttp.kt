package com.deskdock.app.data
import java.io.*
import java.net.URLDecoder
import java.util.Locale

/** Bounded HTTP/1.x parser for ordinary browser form submissions. */
object LocalConfigHttp {
    const val PORT=8765
    class Invalid(val reason:String):IOException(reason)
    data class Request(val method:String,val path:String,val headers:Map<String,String>,val form:Map<String,String>)
    private fun bad(reason:String):Nothing=throw Invalid(reason)
    private fun line(input:InputStream,check:()->Unit,max:Int=8192):String{
        val bytes=ByteArrayOutputStream()
        while(bytes.size()<max){
            check()
            val ch=input.read()
            if(ch<0)bad("Conexão encerrada antes de completar a solicitação.")
            if(ch==10)return bytes.toString("ISO-8859-1").trimEnd('\r')
            bytes.write(ch)
        }
        bad("Cabeçalho excede o limite.")
    }
    fun read(input:InputStream,check:()->Unit={}):Request{
        val request=line(input,check).trim().split(Regex("\\s+"))
        if(request.size!=3 || request[2] !in listOf("HTTP/1.0","HTTP/1.1"))bad("Solicitação HTTP incompatível.")
        val method=request[0];val path=request[1].substringBefore('?')
        if(method !in listOf("GET","POST","HEAD") || !path.startsWith("/") || path.length>2048)bad("Método ou caminho HTTP inválido.")
        val headers=linkedMapOf<String,String>();var total=0
        while(true){
            val row=line(input,check)
            if(row.isEmpty())break
            total+=row.length
            if(total>32768 || !row.contains(':'))bad("Cabeçalhos HTTP inválidos.")
            val key=row.substringBefore(':').trim().lowercase(Locale.ROOT)
            val value=row.substringAfter(':').trim()
            if(key.isBlank())bad("Cabeçalho sem nome.")
            if(key in headers && key in listOf("host","content-length","transfer-encoding","origin","content-type"))bad("Cabeçalho de segurança duplicado.")
            if(key !in headers)headers[key]=value
        }
        if(headers.containsKey("transfer-encoding"))bad("Envio segmentado não suportado. Reabra a página.")
        if(method!="POST")return Request(method,path,headers,emptyMap())
        if(headers["content-type"]?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)!="application/x-www-form-urlencoded")bad("Formato de formulário inválido. Reabra a página.")
        val length=headers["content-length"]?.toIntOrNull() ?: bad("Tamanho do formulário ausente.")
        // 3.16: a restauração de backup envia o arquivo inteiro como campo do formulário.
        val max=if(path=="/restore")450_000 else 65536
        if(length !in 1..max)bad("Tamanho do formulário inválido.")
        val body=ByteArray(length);var offset=0
        while(offset<length){check();val n=input.read(body,offset,length-offset);if(n<0)bad("Envio incompleto.");offset+=n}
        val data=linkedMapOf<String,String>()
        try{
            body.toString(Charsets.UTF_8).split("&").filter{it.contains("=")}.forEach{
                val key=URLDecoder.decode(it.substringBefore("="),"UTF-8")
                val value=URLDecoder.decode(it.substringAfter("="),"UTF-8")
                if(key in data)bad("Campo duplicado no formulário.")
                data[key]=value
            }
        }catch(e:Invalid){throw e}catch(_:IllegalArgumentException){bad("Codificação do formulário inválida.")}
        return Request(method,path,headers,data)
    }
    fun allowedHost(request:Request,host:String,address:String):Boolean{
        val origin=request.headers["origin"]
        // Chromium can send the opaque origin "null" for an HTTP form. The session
        // code and explicit phone approval are still required for all writes.
        return request.headers["host"]==host && (origin==null || origin=="null" || origin==address)
    }
}

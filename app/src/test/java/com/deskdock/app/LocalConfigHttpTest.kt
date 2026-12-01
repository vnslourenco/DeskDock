package com.deskdock.app
import com.deskdock.app.data.LocalConfigHttp
import org.junit.Assert.*
import org.junit.Test

class LocalConfigHttpTest {
    private val host="192.168.0.7:8765"
    private val address="http://$host"
    private fun post(path:String,body:String,origin:String=address,extra:String=""):LocalConfigHttp.Request{
        val raw="POST $path HTTP/1.1\r\nHost: $host\r\nOrigin: $origin\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: "+body.toByteArray().size+"\r\nSec-Fetch-Mode: navigate\r\nAccept: text/html\r\nAccept: */*\r\n"+extra+"\r\n"+body
        return LocalConfigHttp.read(raw.byteInputStream())
    }
    @Test fun chromeLogin(){
        val req=post("/login","code=00123456")
        assertEquals("00123456",req.form["code"])
        assertTrue(LocalConfigHttp.allowedHost(req,host,address))
        assertTrue(LocalConfigHttp.allowedHost(post("/login","code=00123456","null"),host,address))
        assertFalse(LocalConfigHttp.allowedHost(post("/login","code=00123456","https://other.example"),host,address))
    }
    @Test fun saveForm(){
        val req=post("/save","code=00123456&module_weather=1&module_order=CLOCK%2CAGENDA")
        assertEquals("CLOCK,AGENDA",req.form["module_order"])
        assertEquals("1",req.form["module_weather"])
    }
    @Test(expected=LocalConfigHttp.Invalid::class) fun rejectsAmbiguousLength(){post("/login","code=12345678",extra="Content-Length: 1\r\n")}
    @Test(expected=LocalConfigHttp.Invalid::class) fun rejectsDuplicateCode(){post("/login","code=12345678&code=00000000")}
    @Test fun repeatedBrowserHeadersAndUtf8(){
        val req=post("/note-put","text=Reuni%C3%A3o+%26+lembrete&due=2026-12-01T17%3A00",extra="Cookie: deskdock=abcdef\r\n")
        assertEquals("Reunião & lembrete",req.form["text"]);assertEquals("deskdock=abcdef",req.headers["cookie"])
    }
    @Test fun headRequest(){val req=LocalConfigHttp.read("HEAD /status HTTP/1.1\r\nHost: $host\r\n\r\n".byteInputStream());assertEquals("HEAD",req.method);assertEquals("/status",req.path)}
    @Test fun fixedPort(){assertEquals(8765,LocalConfigHttp.PORT)}
}

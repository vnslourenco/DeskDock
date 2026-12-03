package com.deskdock.app.data
import com.deskdock.app.model.ExchangeQuote
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ExchangeRepository {
    fun fetch():ExchangeQuote {
        val c=URL("https://economia.awesomeapi.com.br/last/USD-BRL").openConnection() as HttpURLConnection
        c.connectTimeout=8000;c.readTimeout=8000;c.setRequestProperty("User-Agent","DeskDock/3.5")
        return try {
            check(c.responseCode in 200..299)
            val item=JSONObject(c.inputStream.bufferedReader().use{it.readText()}).getJSONObject("USDBRL")
            val bid=item.getString("bid").toDouble()
            val time=item.getString("timestamp").toLong()*1000L
            check(bid.isFinite() && bid>0 && time>0)
            ExchangeQuote(bid,time)
        } finally {c.disconnect()}
    }
}

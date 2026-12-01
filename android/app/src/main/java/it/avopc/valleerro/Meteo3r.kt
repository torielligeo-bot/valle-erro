package it.avopc.valleerro

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class Punto(val t: Long, val v: Double)

data class DatiStazione(
    val id: String,
    val nome: String,
    val comune: String,
    val tipo: String,
    val lat: Double?,
    val lon: Double?,
    val serie: Map<String, List<Punto>>,
)

/** Legge i file pubblici di Meteo 3R (ARPA Piemonte), gli stessi usati dal servizio di controllo. */
object Meteo3r {
    private val HOSTS = listOf(
        "https://staticm3r.arpa.piemonte.it/meteo3r_production/",
        "https://www.meteo3r.it/dati/",
    )
    private val CHIAVI = listOf("I", "P_1H", "P_3H", "P_24H", "T")

    /** Da chiamare fuori dal thread principale. */
    fun scarica(id: String): DatiStazione {
        var ultimo: Exception? = null
        for (h in HOSTS) {
            try {
                return leggi(id, get(h + "misure/misure_" + id + ".json"))
            } catch (e: Exception) {
                ultimo = e
            }
        }
        throw ultimo ?: IOException("Nessuna risposta")
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "ValleErro-app (AVOPC Acqui Terme)")
        try {
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun leggi(id: String, corpo: String): DatiStazione {
        val o = JSONObject(corpo)
        val anag = o.optJSONObject("ANAGRAFICA") ?: JSONObject()
        val dati = o.optJSONObject("DATI") ?: JSONObject()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ITALY).apply { timeZone = TimeZone.getTimeZone("Europe/Rome") }
        val ta = dati.optJSONArray("DATA_ORA") ?: JSONArray()
        val tempi = LongArray(ta.length()) { i ->
            try { fmt.parse(ta.getString(i))?.time ?: 0L } catch (e: Exception) { 0L }
        }
        val serie = HashMap<String, List<Punto>>()
        for (k in CHIAVI) {
            val a = dati.optJSONArray(k) ?: continue
            val punti = ArrayList<Punto>()
            for (i in 0 until minOf(a.length(), tempi.size)) {
                if (a.isNull(i) || tempi[i] == 0L) continue
                val v = a.optDouble(i, Double.NaN)
                if (!v.isNaN()) punti.add(Punto(tempi[i], v))
            }
            if (punti.isNotEmpty()) serie[k] = punti
        }
        val tipo = anag.optString("TIPO", "")
        return DatiStazione(
            id = id,
            nome = anag.optString("DENOMINAZIONE", id),
            comune = anag.optString("COMUNE", ""),
            tipo = if (tipo.contains("I")) "I" else "P",
            lat = if (anag.has("LAT")) anag.optDouble("LAT") else null,
            lon = if (anag.has("LON")) anag.optDouble("LON") else null,
            serie = serie,
        )
    }
}

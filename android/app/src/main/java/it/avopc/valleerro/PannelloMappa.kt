package it.avopc.valleerro

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.io.File

/** Mappa OpenStreetMap con il perimetro del bacino dell'Erro e le stazioni colorate per stato. */
class PannelloMappa(private val a: MainActivity) : Aggiornabile {

    private val mappa: MapView
    private val marcatori = mutableListOf<Marker>()
    val vista: View

    init {
        val conf = Configuration.getInstance()
        conf.userAgentValue = a.packageName
        conf.osmdroidBasePath = File(a.filesDir, "osmdroid")
        conf.osmdroidTileCache = File(a.cacheDir, "tiles")

        mappa = MapView(a).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(10.6)
            controller.setCenter(GeoPoint(44.56, 8.44))
        }
        caricaBacino()
        vista = FrameLayout(a).apply {
            addView(mappa)
            val legenda = a.testo("  © OpenStreetMap · $FONTE  ", 10f, Colori.GRIGIO).apply {
                setBackgroundColor(Color.argb(200, 255, 255, 255))
            }
            addView(legenda, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.START
            ))
            tag = this@PannelloMappa
        }
    }

    private fun caricaBacino() {
        try {
            val testo = a.assets.open("bacino_erro.geojson").bufferedReader().use { it.readText() }
            val features = JSONObject(testo).optJSONArray("features") ?: return
            for (i in 0 until features.length()) {
                val g = features.getJSONObject(i).optJSONObject("geometry") ?: continue
                val coords = g.optJSONArray("coordinates") ?: continue
                when (g.optString("type")) {
                    "Polygon" -> aggiungiPoligono(coords)
                    "MultiPolygon" -> for (j in 0 until coords.length()) aggiungiPoligono(coords.getJSONArray(j))
                }
            }
        } catch (_: Exception) {
            // Senza perimetro la mappa funziona lo stesso
        }
    }

    private fun aggiungiPoligono(anelli: JSONArray) {
        val esterno = anelli.optJSONArray(0) ?: return
        val punti = ArrayList<GeoPoint>()
        for (k in 0 until esterno.length()) {
            val p = esterno.getJSONArray(k)
            punti.add(GeoPoint(p.getDouble(1), p.getDouble(0)))
        }
        val poligono = Polygon(mappa).apply {
            setPoints(punti)
            fillPaint.color = Color.argb(40, 46, 117, 182)
            outlinePaint.color = Colori.BLU
            outlinePaint.strokeWidth = a.dp(2).toFloat()
            title = "Bacino del torrente Erro"
        }
        mappa.overlays.add(0, poligono)
    }

    override fun aggiorna() {
        marcatori.forEach { mappa.overlays.remove(it) }
        marcatori.clear()
        for (s in a.stazioni) {
            if (s.lat == 0.0) continue
            val colore = if (s.muta) Colori.SPENTO else Colori.livello(s.livello)
            val m = Marker(mappa).apply {
                position = GeoPoint(s.lat, s.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = GradientDrawable().apply {
                    shape = if (s.idrometro) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
                    setColor(colore)
                    setStroke(a.dp(2), Color.WHITE)
                    setSize(a.dp(if (s.idrometro) 22 else 18), a.dp(if (s.idrometro) 22 else 18))
                }
                title = s.nome
                val valore = if (s.idrometro) "${numero(s.valore)} m" else "${numero(s.valori["P_1H"] ?: s.valore)} mm/1h"
                snippet = "$valore · ${Colori.nomeLivello(s.livello)}"
                setOnMarkerClickListener { _, _ -> a.apriStazione(s.id); true }
            }
            marcatori.add(m)
            mappa.overlays.add(m)
        }
        mappa.invalidate()
    }

    fun onResume() = mappa.onResume()
    fun onPause() = mappa.onPause()
}

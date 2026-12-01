package it.avopc.valleerro

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.ListenerRegistration
import java.util.concurrent.Executors

/** Scheda di una stazione: stato, soglie e grafico delle ultime 48 ore. */
class StationActivity : AppCompatActivity() {

    private val esecutore = Executors.newSingleThreadExecutor()
    private var ascolto: ListenerRegistration? = null
    private lateinit var id: String
    private lateinit var corpo: android.widget.LinearLayout
    private lateinit var statoBox: android.widget.LinearLayout
    private var stazione: Stazione? = null
    private var dati: DatiStazione? = null
    private var admin = false
    private lateinit var titolo: android.widget.TextView
    private lateinit var sottotitolo: android.widget.TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra("id") ?: run { finish(); return }
        val radice = colonna()
        val testa = intestazione("Stazione", id)
        titolo = testa.getChildAt(0) as android.widget.TextView
        sottotitolo = testa.getChildAt(1) as android.widget.TextView
        radice.addView(testa)
        corpo = colonna().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        statoBox = corpo.aggiungi(colonna())
        radice.addView(scorrevole(corpo))
        setContentView(radice)

        ascolto = Fb.db.collection("stations").document(id).addSnapshotListener { doc, _ ->
            if (doc != null && doc.exists()) {
                stazione = Stazione.da(doc)
                disegna()
            }
        }
        Fb.uid?.let { uid ->
            Fb.db.collection("users").document(uid).get().addOnSuccessListener { u ->
                if (u.exists()) { admin = Utente.da(u).admin; disegna() }
            }
        }
        scarica()
    }

    private fun scarica() {
        // Le stazioni Dati Meteo Asti hanno lo storico salvato dal servizio: niente da scaricare
        if (id.startsWith("DMA_")) return
        esecutore.execute {
            try {
                val d = Meteo3r.scarica(id)
                suUi { dati = d; disegna() }
            } catch (e: Exception) {
                suUi { avviso("Non riesco a scaricare i dati: ${e.message}") }
            }
        }
    }

    private fun disegna() {
        val s = stazione
        val d = dati
        statoBox.removeAllViews()
        titolo.text = s?.nome ?: d?.nome ?: id
        sottotitolo.text = s?.comune ?: d?.comune ?: ""
        if (s == null && d == null) {
            statoBox.aggiungi(testo("Carico...", 15f, Colori.GRIGIO))
            return
        }

        if (s != null) {
            val colore = if (s.muta) Colori.SPENTO else Colori.livello(s.livello)
            val c = scheda().apply { background = sfondoArrotondato(colore, 14) }
            val chiaro = s.livello == 1
            val tc = if (chiaro) Colori.TESTO else android.graphics.Color.WHITE
            c.addView(testo(if (s.muta) "Stazione muta" else Colori.nomeLivello(s.livello), 22f, tc, true))
            val valore = if (s.idrometro) s.valore else (s.valori["P_1H"] ?: s.valore)
            c.addView(testo("${numero(valore)} ${s.unita}${if (s.idrometro) "" else " nell'ultima ora"}", 30f, tc, true))
            if (s.motivo.isNotBlank()) c.addView(testo(s.motivo, 15f, tc))
            c.addView(testo("Dato delle ${Ora.breve(s.oraDato)} · controllato ${Ora.fa(s.aggiornato)}", 13f, tc))
            statoBox.aggiungi(c)

            val soglie = scheda()
            soglie.addView(testo("Soglie", 16f, Colori.TESTO, true))
            if (s.idrometro) {
                s.soglie.forEachIndexed { i, v ->
                    soglie.addView(testo("${Colori.nomeLivello(i + 1)}: ${numero(v)} m", 15f, Colori.livello(i + 1), true))
                }
                s.crescita?.let { soglie.addView(testo("Crescita rapida: +${numero(it, 0)} cm in un'ora", 15f)) }
                s.tendenza?.let { soglie.addView(testo("Tendenza attuale: ${if (it > 0) "+" else ""}${numero(it, 0)} cm/h", 15f, Colori.GRIGIO)) }
            } else {
                for ((k, nome) in listOf("P_1H" to "1 ora", "P_3H" to "3 ore", "P_24H" to "24 ore")) {
                    val l = s.pioggia[k] ?: continue
                    soglie.addView(testo("$nome: ${l.joinToString(" / ") { numero(it, 0) }} mm · ora ${numero(s.valori[k], 1)} mm", 15f))
                }
            }
            if (s.note.isNotBlank()) soglie.aggiungi(testo(s.note, 13f, Colori.GRIGIO), 6)
            statoBox.aggiungi(soglie, 10)
        }

        val g = scheda()
        g.addView(testo(if (s?.amatoriale == true) "Ultime 24 ore" else "Ultime 48 ore", 16f, Colori.TESTO, true))
        if (s != null && s.amatoriale) {
            if (s.storico.size < 3) {
                g.addView(testo("Lo storico si riempie man mano che il servizio legge la stazione (una lettura ogni 5 minuti).", 14f, Colori.GRIGIO))
            } else {
                val g1 = Grafico(this)
                g1.imposta(cumulateMobili(s.storico, 1), s.pioggia["P_1H"] ?: emptyList(), false, "mm/1h")
                g.aggiungi(g1, 6)
                g.aggiungi(testo("Pioggia cumulata su 3 ore", 14f, Colori.GRIGIO, true), 10)
                val g3 = Grafico(this)
                g3.imposta(cumulateMobili(s.storico, 3), s.pioggia["P_3H"] ?: emptyList(), false, "mm/3h")
                g.aggiungi(g3, 4)
            }
            s.valori["INT"]?.let { g.aggiungi(testo("Intensità attuale: ${numero(it, 1)} mm/h", 14f), 8) }
        } else if (d == null) {
            g.addView(testo("Scarico i dati...", 14f, Colori.GRIGIO))
        } else {
            val idro = s?.idrometro ?: (d.tipo == "I")
            val grafico = Grafico(this)
            if (idro) {
                grafico.imposta(d.serie["I"] ?: emptyList(), s?.soglie ?: emptyList(), false, "m")
                g.aggiungi(grafico, 6)
            } else {
                grafico.imposta(d.serie["P_1H"] ?: emptyList(), s?.pioggia?.get("P_1H") ?: emptyList(), true, "mm/1h")
                g.aggiungi(grafico, 6)
                g.aggiungi(testo("Pioggia cumulata su 3 ore", 14f, Colori.GRIGIO, true), 10)
                val g3 = Grafico(this)
                g3.imposta(d.serie["P_3H"] ?: emptyList(), s?.pioggia?.get("P_3H") ?: emptyList(), false, "mm/3h")
                g.aggiungi(g3, 4)
            }
        }
        if (s?.amatoriale != true) g.aggiungi(bottone("Aggiorna il grafico", Colori.SPENTO) { scarica() }, 10)
        statoBox.aggiungi(g, 10)
        val fonteTesto = if (s?.amatoriale == true)
            "Fonte: rete amatoriale Dati Meteo Asti, dati ogni pochi minuti. Stazioni private, da usare con cautela."
        else "Fonte: ARPA Piemonte / ARPAL tramite Meteo 3R. I dati arrivano con 30-60 minuti di ritardo."
        statoBox.aggiungi(testo(fonteTesto, 12f, Colori.GRIGIO), 12)

        if ((admin || Fb.superAdmin) && s != null) {
            statoBox.aggiungi(bottone("Modifica soglie", Colori.NAVY) {
                startActivity(Intent(this, StationEditActivity::class.java).putExtra("id", id))
            }, 10)
        }
    }

    override fun onDestroy() {
        ascolto?.remove()
        esecutore.shutdownNow()
        super.onDestroy()
    }
}

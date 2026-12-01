package it.avopc.valleerro

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.util.concurrent.Executors

/**
 * Gestione stazioni (solo amministratori).
 * Senza "id": elenco di tutte le stazioni, anche spente, e aggiunta di una nuova.
 * Con "id": modifica di soglie, attivazione e note.
 */
class StationEditActivity : AppCompatActivity() {

    private val esecutore = Executors.newSingleThreadExecutor()
    private val NUM = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id")
        if (id == null) elenco() else modifica(id)
    }

    override fun onDestroy() {
        esecutore.shutdownNow()
        super.onDestroy()
    }

    // ---------- Elenco ----------

    private fun elenco() {
        val radice = colonna()
        radice.addView(intestazione("Stazioni e soglie", "Tocca una stazione per modificarla"))
        val corpo = colonna().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)

        corpo.aggiungi(bottone("Aggiungi una stazione da Meteo 3R", Colori.NAVY) { chiediNuova() })
        Fb.db.collection("stations").addSnapshotListener(this) { snap, err ->
            if (err != null) { avviso("Errore: ${err.message}"); return@addSnapshotListener }
            while (corpo.childCount > 1) corpo.removeViewAt(1)
            val tutte = snap?.documents?.map { Stazione.da(it) }?.sortedWith(compareBy({ !it.enabled }, { it.ordine })) ?: emptyList()
            for (s in tutte) {
                val c = scheda()
                c.addView(testo(s.nome, 16f, if (s.enabled) Colori.TESTO else Colori.SPENTO, true))
                val tipo = if (s.idrometro) "Idrometro" else "Pluviometro"
                val stato = if (s.enabled) "attiva" else "spenta"
                val soglie = if (s.idrometro) s.soglie.joinToString(" / ") { numero(it) } + " m"
                else s.pioggia["P_1H"]?.joinToString(" / ") { numero(it, 0) }?.let { "1h: $it mm" } ?: ""
                c.addView(testo("$tipo · ${s.comune} · $stato\nSoglie $soglie", 13f, Colori.GRIGIO))
                c.setOnClickListener { startActivity(Intent(this, StationEditActivity::class.java).putExtra("id", s.id)) }
                corpo.aggiungi(c, 8)
            }
        }
    }

    private fun chiediNuova() {
        val casella = campo("Codice, es. PIE_284 oppure LIG_SASSL")
        AlertDialog.Builder(this)
            .setTitle("Nuova stazione")
            .setMessage("Scrivi il codice della stazione come in Meteo 3R: rete (PIE o LIG), trattino basso, codice.")
            .setView(casella)
            .setPositiveButton("Cerca") { _, _ ->
                val codice = casella.text.toString().trim().uppercase()
                if (!Regex("^(PIE|LIG|VDA)_[0-9A-Z]+$").matches(codice)) { avviso("Codice non valido"); return@setPositiveButton }
                esecutore.execute {
                    try {
                        val d = Meteo3r.scarica(codice)
                        suUi { creaNuova(codice, d) }
                    } catch (e: Exception) {
                        suUi { avviso("Stazione non trovata: ${e.message}") }
                    }
                }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun creaNuova(codice: String, d: DatiStazione) {
        val idro = d.tipo == "I"
        val doc = HashMap<String, Any?>()
        doc["nome"] = d.nome
        doc["comune"] = d.comune
        doc["tipo"] = d.tipo
        doc["lat"] = d.lat
        doc["lon"] = d.lon
        doc["rete"] = codice.substringBefore('_')
        doc["codice"] = codice.substringAfter('_')
        doc["enabled"] = false
        doc["ordine"] = 50
        doc["mutaMin"] = 120
        doc["isteresiMin"] = 30
        doc["note"] = "Aggiunta dall'app. Imposta le soglie prima di attivarla."
        doc["state"] = mapOf("level" to 0)
        if (idro) {
            doc["soglie"] = listOf(null, null, null)
            doc["crescita"] = 30
        } else {
            doc["pioggia"] = mapOf("P_1H" to listOf(20, 35, 50), "P_3H" to listOf(40, 70, 100), "P_24H" to listOf(80, 130, 180))
        }
        Fb.db.collection("stations").document(codice).set(doc)
            .addOnSuccessListener {
                startActivity(Intent(this, StationEditActivity::class.java).putExtra("id", codice))
            }
            .addOnFailureListener { avviso("Errore: ${it.message}") }
    }

    // ---------- Modifica ----------

    private fun modifica(id: String) {
        val radice = colonna()
        radice.addView(intestazione("Modifica stazione", id))
        val corpo = colonna().apply { setPadding(dp(16), dp(12), dp(16), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)
        corpo.aggiungi(testo("Carico...", 15f, Colori.GRIGIO))

        Fb.db.collection("stations").document(id).get().addOnSuccessListener { doc ->
            if (!doc.exists()) { avviso("Stazione non trovata"); finish(); return@addOnSuccessListener }
            val s = Stazione.da(doc)
            corpo.removeAllViews()
            corpo.aggiungi(testo(s.nome, 20f, Colori.TESTO, true))
            corpo.aggiungi(testo("${if (s.idrometro) "Idrometro" else "Pluviometro"} · ${s.comune}", 14f, Colori.GRIGIO))

            val attiva = corpo.aggiungi(SwitchCompat(this).apply {
                text = "Stazione attiva (controllata e visibile a tutti)"
                isChecked = s.enabled
            }, 12)

            val campiSoglie = ArrayList<EditText>()
            val campiPioggia = HashMap<String, List<EditText>>()
            var crescita: EditText? = null

            if (s.idrometro) {
                corpo.aggiungi(testo("Soglie di livello (metri sullo zero idrometrico)", 15f, Colori.TESTO, true), 16)
                for (i in 0..2) {
                    corpo.aggiungi(testo(Colori.nomeLivello(i + 1), 13f, Colori.livello(i + 1), true), 6)
                    campiSoglie.add(corpo.aggiungi(campo("metri", NUM, s.soglie.getOrNull(i)?.toString() ?: "")))
                }
                corpo.aggiungi(testo("Crescita rapida (cm in un'ora): fa scattare Attenzione anche sotto soglia", 13f, Colori.GRIGIO), 10)
                crescita = corpo.aggiungi(campo("cm/ora (vuoto = spento)", NUM, s.crescita?.let { numero(it, 0) } ?: ""))
            } else {
                corpo.aggiungi(testo("Soglie di pioggia (mm): Attenzione / Preallarme / Allarme", 15f, Colori.TESTO, true), 16)
                for ((k, nome) in listOf("P_1H" to "In 1 ora", "P_3H" to "In 3 ore", "P_24H" to "In 24 ore")) {
                    corpo.aggiungi(testo(nome, 13f, Colori.GRIGIO, true), 8)
                    val r = riga()
                    val tre = (0..2).map { i ->
                        r.aggiungiPeso(campo(Colori.nomeLivello(i + 1), NUM, s.pioggia[k]?.getOrNull(i)?.let { numero(it, 1).replace(',', '.') } ?: ""), 1f, if (i == 0) 0 else 6)
                    }
                    corpo.aggiungi(r)
                    campiPioggia[k] = tre
                }
            }

            corpo.aggiungi(testo("Minuti senza dati prima di segnalare la stazione muta", 13f, Colori.GRIGIO), 14)
            val muta = corpo.aggiungi(campo("minuti", InputType.TYPE_CLASS_NUMBER, s.mutaMin.toString()))
            corpo.aggiungi(testo("Note", 13f, Colori.GRIGIO), 10)
            val note = corpo.aggiungi(campo("note", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, s.note))

            corpo.aggiungi(bottone("Salva") {
                val agg = HashMap<String, Any?>()
                agg["enabled"] = attiva.isChecked
                agg["mutaMin"] = muta.text.toString().toIntOrNull() ?: 120
                agg["note"] = note.text.toString()
                if (s.idrometro) {
                    val v = campiSoglie.map { leggi(it) }
                    if (!crescente(v)) { avviso("Le soglie devono crescere: Attenzione < Preallarme < Allarme"); return@bottone }
                    if (attiva.isChecked && v.all { it == null }) { avviso("Per attivarla serve almeno una soglia"); return@bottone }
                    agg["soglie"] = v
                    agg["crescita"] = crescita?.let { leggi(it) }
                } else {
                    val p = HashMap<String, List<Double?>>()
                    for ((k, campi) in campiPioggia) {
                        val v = campi.map { leggi(it) }
                        if (!crescente(v)) { avviso("Le soglie di pioggia devono crescere"); return@bottone }
                        p[k] = v
                    }
                    agg["pioggia"] = p
                }
                Fb.db.collection("stations").document(id).update(agg)
                    .addOnSuccessListener { avviso("Salvato. Vale dal prossimo controllo."); finish() }
                    .addOnFailureListener { avviso("Errore: ${it.message}") }
            }, 20)

            corpo.aggiungi(bottone("Elimina la stazione", Colori.ROSSO) {
                AlertDialog.Builder(this)
                    .setTitle("Eliminare ${s.nome}?")
                    .setMessage("Se vuoi solo smettere di controllarla, spegnila invece di eliminarla.")
                    .setPositiveButton("Elimina") { _, _ ->
                        // Segno la stazione come eliminata, così il servizio non la ricarica tra quelle di partenza
                        Fb.db.collection("config").document("app").set(
                            mapOf("stazioniEliminate" to com.google.firebase.firestore.FieldValue.arrayUnion(id)),
                            com.google.firebase.firestore.SetOptions.merge()
                        )
                        Fb.db.collection("stations").document(id).delete().addOnSuccessListener { finish() }
                    }
                    .setNegativeButton("Annulla", null)
                    .show()
            }, 30)
        }
    }

    private fun leggi(e: EditText): Double? = e.text.toString().trim().replace(',', '.').toDoubleOrNull()

    private fun crescente(v: List<Double?>): Boolean {
        val n = v.filterNotNull()
        return n.zipWithNext().all { (x, y) -> x < y }
    }
}

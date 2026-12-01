package it.avopc.valleerro

import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Backup e ripristino (solo amministratori).
 * L'esportazione salva un file JSON dove vuoi: memoria del telefono, Google Drive, email...
 * Il ripristino ricarica stazioni, configurazione e profili utente da quel file.
 */
class BackupActivity : AppCompatActivity() {

    private val esecutore = Executors.newSingleThreadExecutor()
    private var contenuto: String = ""

    private val salva = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scrivi(uri)
    }
    private val apri = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) chiediRipristino(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val radice = colonna()
        radice.addView(intestazione("Backup e ripristino"))
        val corpo = colonna().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)

        corpo.aggiungi(testo(
            "I dati dell'app (stazioni, soglie, utenti, allarmi) sono salvati online su Firebase, non sul telefono: " +
                "se cambi telefono basta installare l'app e accedere con lo stesso account.\n\n" +
                "Ogni settimana il servizio ti manda anche un backup per email. Da qui puoi farne uno subito " +
                "e salvarlo dove vuoi, per esempio su Google Drive.", 15f))
        corpo.aggiungi(bottone("Esporta backup ora") { esporta() }, 18)
        corpo.aggiungi(bottone("Ripristina da un file di backup", Colori.ARANCIO) {
            apri.launch(arrayOf("application/json", "text/plain", "*/*"))
        }, 10)
    }

    override fun onDestroy() {
        esecutore.shutdownNow()
        super.onDestroy()
    }

    private fun esporta() {
        avviso("Preparo il backup...")
        esecutore.execute {
            try {
                val db = Fb.db
                val stazioni = Tasks.await(db.collection("stations").get())
                val utenti = Tasks.await(db.collection("users").get())
                val allarmi = Tasks.await(db.collection("alarms").orderBy("createdAt", Query.Direction.DESCENDING).limit(500).get())
                val config = Tasks.await(db.collection("config").document("app").get())
                val o = JSONObject()
                o.put("app", "Valle Erro")
                o.put("creato", System.currentTimeMillis())
                o.put("config", json(config.data ?: emptyMap<String, Any>()))
                o.put("stazioni", JSONArray(stazioni.documents.map { json(it.data ?: emptyMap<String, Any>()).put("id", it.id) }))
                o.put("utenti", JSONArray(utenti.documents.map { json(it.data ?: emptyMap<String, Any>()).put("uid", it.id) }))
                o.put("allarmi", JSONArray(allarmi.documents.map { json(it.data ?: emptyMap<String, Any>()).put("id", it.id) }))
                contenuto = o.toString(2)
                val giorno = SimpleDateFormat("yyyy-MM-dd", Locale.ITALY).format(Date())
                suUi { salva.launch("valle-erro-backup-$giorno.json") }
            } catch (e: Exception) {
                suUi { avviso("Backup non riuscito: ${e.message}") }
            }
        }
    }

    private fun scrivi(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(contenuto.toByteArray()) }
            avviso("Backup salvato")
        } catch (e: Exception) {
            avviso("Non riesco a salvare: ${e.message}")
        }
    }

    private fun chiediRipristino(uri: Uri) {
        val testo = try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
        } catch (e: Exception) { "" }
        val o = try { JSONObject(testo) } catch (e: Exception) { null }
        if (o == null || o.optString("app") != "Valle Erro") { avviso("Questo non è un backup dell'app Valle Erro"); return }
        val st = o.optJSONArray("stazioni")?.length() ?: 0
        val ut = o.optJSONArray("utenti")?.length() ?: 0
        AlertDialog.Builder(this)
            .setTitle("Ripristinare il backup?")
            .setMessage("Il file contiene $st stazioni e $ut utenti. Le stazioni e i profili con lo stesso codice verranno sovrascritti. Gli allarmi passati non vengono ricaricati.")
            .setPositiveButton("Ripristina") { _, _ -> ripristina(o) }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun ripristina(o: JSONObject) {
        esecutore.execute {
            try {
                val db = Fb.db
                val batch = db.batch()
                o.optJSONArray("stazioni")?.let { a ->
                    for (i in 0 until a.length()) {
                        val s = a.getJSONObject(i)
                        val id = s.getString("id")
                        val m = mappa(s).toMutableMap()
                        m.remove("id")
                        batch.set(db.collection("stations").document(id), m)
                    }
                }
                o.optJSONArray("utenti")?.let { a ->
                    for (i in 0 until a.length()) {
                        val u = a.getJSONObject(i)
                        val uid = u.getString("uid")
                        val m = mappa(u).toMutableMap()
                        m.remove("uid")
                        m.remove("fcmToken")
                        batch.set(db.collection("users").document(uid), m, SetOptions.merge())
                    }
                }
                o.optJSONObject("config")?.let { batch.set(db.collection("config").document("app"), mappa(it), SetOptions.merge()) }
                Tasks.await(batch.commit())
                suUi { avviso("Ripristino completato") }
            } catch (e: Exception) {
                suUi { avviso("Ripristino non riuscito: ${e.message}") }
            }
        }
    }

    // ---------- Conversioni JSON <-> mappe Firestore ----------

    private fun json(m: Map<String, Any?>): JSONObject {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, valoreJson(v))
        return o
    }

    private fun valoreJson(v: Any?): Any? = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put(k.toString(), valoreJson(x)) } }
        is List<*> -> JSONArray(v.map { valoreJson(it) })
        is Timestamp -> v.toDate().time
        else -> v
    }

    private fun mappa(o: JSONObject): Map<String, Any?> {
        val m = HashMap<String, Any?>()
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            m[k] = valoreMappa(o.get(k))
        }
        return m
    }

    private fun valoreMappa(v: Any?): Any? = when (v) {
        JSONObject.NULL, null -> null
        is JSONObject -> mappa(v)
        is JSONArray -> (0 until v.length()).map { valoreMappa(v.get(it)) }
        else -> v
    }
}

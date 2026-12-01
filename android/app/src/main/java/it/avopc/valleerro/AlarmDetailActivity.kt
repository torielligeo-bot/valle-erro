package it.avopc.valleerro

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.Timestamp

/** Dettaglio di un allarme: chi ha confermato e chi no (solo amministratori). */
class AlarmDetailActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id") ?: run { finish(); return }
        val radice = colonna()
        val testa = intestazione("Allarme", "")
        radice.addView(testa)
        val corpo = colonna().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)

        val ref = Fb.db.collection("alarms").document(id)
        ref.get().addOnSuccessListener { a ->
            val livello = a.getLong("level")?.toInt() ?: 0
            (testa.getChildAt(0) as android.widget.TextView).text = "${a.getString("label") ?: ""}: ${a.getString("stationName") ?: ""}"
            (testa.getChildAt(1) as android.widget.TextView).text = Ora.breve(a.getLong("createdAt"))
            val info = scheda().apply { background = sfondoArrotondato(Colori.livello(livello), 14) }
            info.addView(testo(a.getString("reason") ?: "", 16f, if (livello == 1) Colori.TESTO else android.graphics.Color.WHITE, true))
            corpo.aggiungi(info)

            // Ascolto le conferme e le confronto con gli utenti che dovevano riceverlo
            ref.collection("acks").addSnapshotListener(this) { acks, _ ->
                val confermati = acks?.documents?.associate {
                    it.id to ((it.get("at") as? Timestamp)?.toDate()?.time ?: it.getLong("atLocal"))
                } ?: emptyMap()
                Fb.db.collection("users").whereEqualTo("status", "approved").get().addOnSuccessListener { us ->
                    while (corpo.childCount > 1) corpo.removeViewAt(1)
                    val utenti = us.documents.map { Utente.da(it) }
                    val attesi = utenti.filter { it.alarmsEnabled && it.haToken }
                    val si = attesi.filter { it.uid in confermati }
                    val no = attesi.filter { it.uid !in confermati }
                    corpo.aggiungi(testo("Hanno confermato: ${si.size} su ${attesi.size}", 17f, Colori.TESTO, true), 14)
                    si.forEach {
                        corpo.aggiungi(testo("✓ ${it.nomeCompleto} (${it.comune}) alle ${Ora.soloOra(confermati[it.uid])}", 15f, Colori.VERDE), 6)
                    }
                    if (no.isNotEmpty()) {
                        corpo.aggiungi(testo("Non hanno ancora confermato", 15f, Colori.ROSSO, true), 16)
                        no.forEach { u ->
                            corpo.aggiungi(testo("✗ ${u.nomeCompleto} (${u.comune}) · tocca per chiamare ${u.telefono}", 15f, Colori.ROSSO).apply {
                                setOnClickListener { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + u.telefono))) }
                            }, 6)
                        }
                    }
                    val spenti = utenti.filter { !it.alarmsEnabled || !it.haToken }
                    if (spenti.isNotEmpty()) {
                        corpo.aggiungi(testo("Senza allarmi (spenti o telefono non registrato): " +
                            spenti.joinToString { it.nomeCompleto }, 13f, Colori.GRIGIO), 16)
                    }
                }
            }
        }
    }
}

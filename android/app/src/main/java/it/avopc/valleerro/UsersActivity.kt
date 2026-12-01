package it.avopc.valleerro

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Utenti: approvazione delle richieste, amministratori, sospensioni (solo amministratori). */
class UsersActivity : AppCompatActivity() {

    private lateinit var corpo: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val radice = colonna()
        radice.addView(intestazione("Utenti", "Richieste di accesso e permessi"))
        corpo = colonna().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)

        Fb.db.collection("users").addSnapshotListener(this) { snap, err ->
            corpo.removeAllViews()
            if (err != null) { corpo.aggiungi(testo("Errore: ${err.message}", 15f, Colori.ROSSO)); return@addSnapshotListener }
            val tutti = snap?.documents?.map { Utente.da(it) } ?: emptyList()
            sezione("In attesa di approvazione", tutti.filter { it.status == "pending" })
            sezione("Approvati", tutti.filter { it.status == "approved" }.sortedWith(compareBy({ !it.admin }, { it.comune }, { it.cognome })))
            sezione("Sospesi o rifiutati", tutti.filter { it.status == "rejected" })
        }
    }

    private fun sezione(titolo: String, utenti: List<Utente>) {
        if (utenti.isEmpty()) return
        corpo.aggiungi(testo("$titolo (${utenti.size})", 15f, Colori.GRIGIO, true), 14)
        utenti.forEach { corpo.aggiungi(schedaUtente(it), 8) }
    }

    private fun schedaUtente(u: Utente): LinearLayout {
        val c = scheda()
        c.addView(testo(u.nomeCompleto.ifBlank { u.email } + if (u.admin) "  · amministratore" else "", 16f, Colori.TESTO, true))
        c.addView(testo("${u.comune} · ${u.ruolo}", 14f))
        c.addView(testo("${u.telefono} · ${u.email}", 13f, Colori.BLU).apply {
            setOnClickListener {
                if (u.telefono.isNotBlank()) startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + u.telefono)))
            }
        })
        if (u.status == "approved") {
            val allarmi = when {
                !u.alarmsEnabled -> "Allarmi spenti dall'utente"
                !u.haToken -> "Allarmi attivi ma telefono non registrato (app da riaprire)"
                else -> "Allarmi attivi"
            }
            c.addView(testo("$allarmi · ultimo accesso ${Ora.breve(u.lastSeen)}", 13f,
                if (u.alarmsEnabled && u.haToken) Colori.VERDE else Colori.ARANCIO))
        }

        val azioni = riga().apply { setPadding(0, dp(8), 0, 0) }
        val ref = Fb.db.collection("users").document(u.uid)
        val principale = u.email.lowercase() == SUPER_ADMIN
        when (u.status) {
            "pending" -> {
                azioni.aggiungiPeso(bottone("Approva", Colori.VERDE) { ref.update("status", "approved") })
                azioni.aggiungiPeso(bottone("Rifiuta", Colori.ROSSO) { conferma("Rifiutare ${u.nomeCompleto}?") { ref.update("status", "rejected") } }, 1f, 8)
            }
            "approved" -> if (!principale) {
                if (u.role == "admin") {
                    azioni.aggiungiPeso(bottone("Togli amministratore", Colori.SPENTO) { ref.update("role", "user") })
                } else {
                    azioni.aggiungiPeso(bottone("Rendi amministratore", Colori.NAVY) {
                        conferma("${u.nomeCompleto} potrà approvare utenti e cambiare le soglie. Procedo?") { ref.update("role", "admin") }
                    })
                }
                azioni.aggiungiPeso(bottone("Sospendi", Colori.ROSSO) {
                    conferma("Sospendere ${u.nomeCompleto}? Non riceverà più allarmi.") {
                        ref.update(mapOf("status" to "rejected", "role" to "user"))
                    }
                }, 1f, 8)
            }
            else -> {
                azioni.aggiungiPeso(bottone("Riattiva", Colori.VERDE) { ref.update("status", "approved") })
                azioni.aggiungiPeso(bottone("Elimina", Colori.ROSSO) {
                    conferma("Eliminare definitivamente il profilo di ${u.nomeCompleto}?") { ref.delete() }
                }, 1f, 8)
            }
        }
        if (azioni.childCount > 0) c.addView(azioni)
        return c
    }

    private fun conferma(msg: String, azione: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(msg)
            .setPositiveButton("Sì") { _, _ -> azione() }
            .setNegativeButton("No", null)
            .show()
    }
}

package it.avopc.valleerro

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.app.NotificationManager
import androidx.appcompat.widget.SwitchCompat
import com.google.firebase.firestore.ListenerRegistration

// ======================= Stazioni =======================

class PannelloStazioni(private val a: MainActivity) : Aggiornabile {
    private val lista = a.colonna().apply { setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(24)) }
    val vista: View = a.scorrevole(lista).also { it.tag = this }

    override fun aggiorna() {
        lista.removeAllViews()
        if (a.stazioni.isEmpty()) {
            lista.aggiungi(a.testo("Nessuna stazione ancora. Il servizio di controllo le carica al primo avvio.", 15f, Colori.GRIGIO))
            return
        }
        val inAllerta = a.stazioni.filter { it.livello > 0 }
        if (inAllerta.isNotEmpty()) {
            lista.aggiungi(a.testo("${inAllerta.size} stazion${if (inAllerta.size == 1) "e" else "i"} oltre soglia", 16f, Colori.ROSSO, true), 0)
        }
        val idro = a.stazioni.filter { it.idrometro }
        val pluvio = a.stazioni.filter { !it.idrometro }
        if (idro.isNotEmpty()) {
            lista.aggiungi(a.testo("Idrometri", 14f, Colori.GRIGIO, true), 8)
            idro.forEach { lista.aggiungi(schedaStazione(it), 8) }
        }
        if (pluvio.isNotEmpty()) {
            lista.aggiungi(a.testo("Pluviometri", 14f, Colori.GRIGIO, true), 18)
            pluvio.forEach { lista.aggiungi(schedaStazione(it), 8) }
        }
        lista.aggiungi(a.testo(FONTE, 12f, Colori.GRIGIO), 18)
    }

    private fun schedaStazione(s: Stazione): View {
        val colore = if (s.muta) Colori.SPENTO else Colori.livello(s.livello)
        val r = a.riga().apply {
            background = a.sfondoArrotondato(Color.WHITE, 14)
            elevation = a.dp(2).toFloat()
            setOnClickListener { a.apriStazione(s.id) }
        }
        r.addView(View(a).apply { background = a.sfondoArrotondato(colore, 6) }, LinearLayout.LayoutParams(a.dp(10), a.dp(78)))
        val c = a.colonna().apply { setPadding(a.dp(12), a.dp(10), a.dp(8), a.dp(10)) }
        c.addView(a.testo(s.nome, 17f, Colori.TESTO, true))
        c.addView(a.testo(s.comune + if (s.amatoriale) " · rete amatoriale" else "", 13f, Colori.GRIGIO))
        val stato = when {
            s.muta -> "Stazione muta: ultimo dato ${Ora.breve(s.oraDato)}"
            s.livello > 0 -> s.motivo.ifBlank { Colori.nomeLivello(s.livello) }
            else -> "Dato delle ${Ora.breve(s.oraDato)}"
        }
        c.addView(a.testo(stato, 13f, if (s.livello > 0) colore else Colori.GRIGIO, s.livello > 0))
        r.aggiungiPeso(c)
        val v = a.colonna().apply {
            gravity = Gravity.END
            setPadding(0, 0, a.dp(14), 0)
        }
        val valore = if (s.idrometro) s.valore else (s.valori["P_1H"] ?: s.valore)
        v.addView(a.testo("${numero(valore)} ${s.unita}", 20f, Colori.TESTO, true).apply { gravity = Gravity.END })
        val sotto = if (s.idrometro) {
            s.tendenza?.let { "${if (it > 0) "+" else ""}${numero(it, 0)} cm/h" } ?: ""
        } else {
            "3h ${numero(s.valori["P_3H"], 1)} · 24h ${numero(s.valori["P_24H"], 1)}"
        }
        v.addView(a.testo(sotto, 12f, Colori.GRIGIO).apply { gravity = Gravity.END })
        v.addView(a.testo(Colori.nomeLivello(s.livello), 12f, colore, true).apply { gravity = Gravity.END })
        r.addView(v)
        return r
    }
}

// ======================= Allarmi =======================

class PannelloAllarmi(private val a: MainActivity) : Aggiornabile {
    private val lista = a.colonna().apply { setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(24)) }
    val vista: View = a.scorrevole(lista).also { it.tag = this }
    private var ascolto: ListenerRegistration? = null

    init {
        lista.aggiungi(a.testo("Carico lo storico...", 15f, Colori.GRIGIO))
        ascolto = MainActivity.ordinaAllarmi().addSnapshotListener { snap, err ->
            lista.removeAllViews()
            if (err != null) { lista.aggiungi(a.testo("Errore: ${err.message}", 15f, Colori.ROSSO)); return@addSnapshotListener }
            val docs = snap?.documents ?: emptyList()
            if (docs.isEmpty()) lista.aggiungi(a.testo("Nessun allarme registrato.", 15f, Colori.GRIGIO))
            val admin = a.utente?.admin == true
            for (d in docs) {
                val livello = d.getLong("level")?.toInt() ?: 0
                val prova = d.getBoolean("test") == true
                val card = a.scheda()
                val r = a.riga()
                r.addView(View(a).apply { background = a.sfondoArrotondato(if (prova) Colori.BLU else Colori.livello(livello), 8) },
                    LinearLayout.LayoutParams(a.dp(14), a.dp(14)))
                r.aggiungiPeso(a.testo("${d.getString("label") ?: ""} · ${d.getString("stationName") ?: ""}", 16f, Colori.TESTO, true), 1f, 10)
                card.addView(r)
                val valore = d.getDouble("value")
                val txt = buildString {
                    append(Ora.breve(d.getLong("createdAt")))
                    if (valore != null) append(" · ${numero(valore)} ${d.getString("unit") ?: ""}")
                }
                card.aggiungi(a.testo(txt, 13f, Colori.GRIGIO), 4)
                d.getString("reason")?.takeIf { it.isNotBlank() }?.let { card.aggiungi(a.testo(it, 14f), 4) }
                if (admin) {
                    card.aggiungi(a.testo("Tocca per vedere chi ha confermato", 13f, Colori.BLU), 6)
                    card.setOnClickListener {
                        a.startActivity(Intent(a, AlarmDetailActivity::class.java).putExtra("id", d.id))
                    }
                }
                lista.aggiungi(card, 8)
            }
        }
        vista.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { ascolto?.remove() }
        })
    }

    override fun aggiorna() {}
}

// ======================= Impostazioni =======================

class PannelloImpostazioni(private val a: MainActivity) : Aggiornabile {
    private val col = a.colonna().apply { setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(24)) }
    val vista: View = a.scorrevole(col).also { it.tag = this }

    init { costruisci() }

    override fun aggiorna() {}

    private fun costruisci() {
        col.removeAllViews()
        val u = a.utente

        // Allarmi on/off
        val c1 = a.scheda()
        val sw = SwitchCompat(a).apply {
            text = "Ricevi gli allarmi"
            textSize = 17f
            isChecked = Preferenze.allarmiAttivi(a)
            setOnCheckedChangeListener { _, attivo ->
                Preferenze.setAllarmiAttivi(a, attivo)
                Fb.uid?.let { Fb.db.collection("users").document(it).update("alarmsEnabled", attivo) }
            }
        }
        c1.addView(sw)
        c1.aggiungi(a.testo("Se li spegni l'app resta completa per il monitoraggio (mappa, stazioni, grafici), ma non suona.", 13f, Colori.GRIGIO), 4)
        c1.aggiungi(a.bottone("Prova l'allarme su questo telefono", Colori.ARANCIO) { Allarmi.prova(a) }, 12)
        col.aggiungi(c1)

        // Permessi
        val c2 = a.scheda()
        c2.addView(a.testo("Perché l'allarme suoni davvero", 16f, Colori.TESTO, true))
        permesso(c2, "Notifiche", Allarmi.puoNotificare(a)) {
            a.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = a.getSystemService(NotificationManager::class.java)
            permesso(c2, "Schermata a tutto schermo", nm.canUseFullScreenIntent()) {
                a.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + a.packageName)))
            }
        }
        val nm = a.getSystemService(NotificationManager::class.java)
        permesso(c2, "Suona anche con Non disturbare", nm.isNotificationPolicyAccessGranted) {
            a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        val pm = a.getSystemService(PowerManager::class.java)
        permesso(c2, "Nessun blocco dal risparmio batteria", pm.isIgnoringBatteryOptimizations(a.packageName)) {
            try {
                a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.packageName)))
            } catch (e: Exception) {
                a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        c2.aggiungi(a.testo("Dopo aver cambiato un permesso torna qui e tocca Aggiorna.", 13f, Colori.GRIGIO), 8)
        c2.aggiungi(a.bottone("Aggiorna", Colori.SPENTO) { costruisci() }, 8)
        col.aggiungi(c2, 12)

        // Profilo
        val c3 = a.scheda()
        c3.addView(a.testo("Il tuo profilo", 16f, Colori.TESTO, true))
        if (u != null) {
            c3.aggiungi(a.testo("${u.nomeCompleto}\n${u.comune} · ${u.ruolo}\n${u.email} · ${u.telefono}" +
                if (u.admin) "\nAmministratore" else "", 14f), 4)
        }
        c3.aggiungi(a.bottone("Esci dall'app", Colori.SPENTO) {
            // Tolgo il token prima di uscire, così questo telefono non riceve più allarmi
            val esci = {
                Fb.auth.signOut()
                a.startActivity(Intent(a, StartActivity::class.java))
                a.finish()
            }
            val uid = Fb.uid
            if (uid == null) esci()
            else Fb.db.collection("users").document(uid).update("fcmToken", null).addOnCompleteListener { esci() }
        }, 10)
        col.aggiungi(c3, 12)

        col.aggiungi(a.testo(AVVERTENZA, 13f, Colori.GRIGIO), 16)
        col.aggiungi(a.testo("Versione ${Fb.versione(a)} · AVOPC Acqui Terme", 12f, Colori.GRIGIO), 8)
    }

    private fun permesso(dove: LinearLayout, nome: String, ok: Boolean, apri: () -> Unit) {
        val r = a.riga().apply { setPadding(0, a.dp(8), 0, 0) }
        r.aggiungiPeso(a.testo((if (ok) "✓ " else "✗ ") + nome, 15f, if (ok) Colori.VERDE else Colori.ROSSO, !ok))
        if (!ok) r.addView(a.bottone("Attiva", Colori.BLU) { apri() })
        dove.addView(r)
    }
}

// ======================= Gestione (solo amministratori) =======================

class PannelloGestione(private val a: MainActivity) : Aggiornabile {
    private val col = a.colonna().apply { setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(24)) }
    val vista: View = a.scorrevole(col).also { it.tag = this }
    private val riepilogo = a.testo("", 14f)
    private var ascolto: ListenerRegistration? = null

    init {
        val c0 = a.scheda()
        c0.addView(a.testo("Stato del sistema", 16f, Colori.TESTO, true))
        c0.aggiungi(riepilogo, 4)
        col.aggiungi(c0)

        col.aggiungi(a.bottone("Utenti e richieste di accesso") {
            a.startActivity(Intent(a, UsersActivity::class.java))
        }, 12)
        col.aggiungi(a.bottone("Stazioni e soglie") {
            a.startActivity(Intent(a, StationEditActivity::class.java))
        }, 8)
        col.aggiungi(a.bottone("Comunicazioni agli utenti", Colori.NAVY) {
            a.startActivity(Intent(a, ComunicazioniActivity::class.java))
        }, 8)
        col.aggiungi(a.bottone("Invia una prova di allarme a tutti", Colori.ARANCIO) {
            androidx.appcompat.app.AlertDialog.Builder(a)
                .setTitle("Prova a tutti")
                .setMessage("Entro 5-10 minuti suonerà il telefono di tutti gli utenti con gli allarmi attivi. Poi nello storico vedi chi ha confermato. Procedo?")
                .setPositiveButton("Invia") { _, _ ->
                    Fb.db.collection("requests").add(mapOf("type" to "test-all", "by" to Fb.email, "at" to System.currentTimeMillis()))
                        .addOnSuccessListener { a.avviso("Richiesta inviata al servizio di controllo") }
                        .addOnFailureListener { a.avviso("Errore: ${it.message}") }
                }
                .setNegativeButton("Annulla", null)
                .show()
        }, 8)
        col.aggiungi(a.bottone("Backup e ripristino", Colori.NAVY) {
            a.startActivity(Intent(a, BackupActivity::class.java))
        }, 8)

        ascolto = Fb.db.collection("users").addSnapshotListener { snap, _ ->
            val utenti = snap?.documents?.map { Utente.da(it) } ?: return@addSnapshotListener
            val attesa = utenti.count { it.status == "pending" }
            val approvati = utenti.filter { it.status == "approved" }
            val conAllarmi = approvati.count { it.alarmsEnabled && it.haToken }
            riepilogo.text = buildString {
                append("Utenti approvati: ${approvati.size}\n")
                append("Con allarmi attivi e telefono raggiungibile: $conAllarmi\n")
                append("Richieste in attesa: $attesa\n")
                append("Ultimo controllo: ${Ora.breve(a.ultimoControllo)} (${Ora.fa(a.ultimoControllo)})")
            }
            riepilogo.setTextColor(if (attesa > 0) Colori.ARANCIO else Colori.TESTO)
        }
        vista.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { ascolto?.remove() }
        })
    }

    override fun aggiorna() {}
}

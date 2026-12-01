package it.avopc.valleerro

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions

/**
 * Comunicazioni degli amministratori a tutti gli utenti o a utenti scelti.
 * L'amministratore scrive il messaggio su Firestore (messages, stato "pending"),
 * il servizio di controllo lo spedisce al giro successivo (entro 5 minuti).
 * Se è chiesta la conferma, il telefono segna "consegnato" appena arriva e "letto" quando si preme Ho letto.
 */
object Comunicazioni {
    const val MAX_TESTO = 1500

    fun idNotifica(messageId: String): Int = 5000 + (messageId.hashCode() and 0xFFFF)

    /** Arrivo della notifica push. */
    fun ricevuta(c: Context, d: Map<String, String>) {
        val id = d["messageId"] ?: return
        if (d["confirm"] == "1") conferma(id, "deliveredAt", c)
        mostra(c, d)
    }

    private fun mostra(c: Context, d: Map<String, String>) {
        val id = d["messageId"] ?: return
        val nid = idNotifica(id)
        // Le comunicazioni urgenti suonano come un allarme, ma solo per chi ha gli allarmi attivi
        val urgente = d["urgent"] == "1" && Preferenze.allarmiAttivi(c)
        val intent = Intent(c, MessaggioActivity::class.java).apply {
            for ((k, v) in d) putExtra(k, v)
            putExtra("notifId", nid)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(c, nid, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val titolo = d["title"]?.takeIf { it.isNotBlank() } ?: "Comunicazione"
        val testo = d["body"] ?: ""
        val b = NotificationCompat.Builder(c, if (urgente) Allarmi.CANALE_ALLARMI else Allarmi.CANALE_INFO)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setColor(if (urgente) Colori.ROSSO else Colori.NAVY)
            .setContentTitle((if (urgente) "URGENTE: " else "") + titolo)
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo + firma(d)))
            .setContentIntent(pi)
            .setAutoCancel(true)
        if (urgente) {
            b.setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setFullScreenIntent(pi, true)
        }
        val n = b.build()
        if (urgente) n.flags = n.flags or Notification.FLAG_INSISTENT
        if (!Allarmi.puoNotificare(c)) return
        try { NotificationManagerCompat.from(c).notify(nid, n) } catch (_: SecurityException) { }
    }

    fun firma(d: Map<String, String>): String {
        val da = d["from"]?.takeIf { it.isNotBlank() } ?: return ""
        return "\n\n$da"
    }

    /** Scrive la propria conferma ("deliveredAt" o "readAt"). */
    fun conferma(messageId: String, campo: String, c: Context) {
        val uid = Fb.uid ?: return
        Fb.db.collection("messages").document(messageId).collection("receipts").document(uid).set(
            mapOf("uid" to uid, "nome" to Preferenze.nome(c), campo to FieldValue.serverTimestamp(), "${campo}Local" to System.currentTimeMillis()),
            SetOptions.merge()
        )
    }

    fun ultime(): Query = Fb.db.collection("messages").orderBy("createdAt", Query.Direction.DESCENDING).limit(30)

    fun quando(d: DocumentSnapshot?, campo: String): Long? =
        (d?.get(campo) as? Timestamp)?.toDate()?.time ?: d?.getLong("${campo}Local")
}

/** Schermata della comunicazione ricevuta. */
class MessaggioActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        carica(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        carica(intent)
    }

    private fun carica(i: Intent) {
        val extras = i.extras
        val d = extras?.keySet()?.mapNotNull { k -> extras.getString(k)?.let { k to it } }?.toMap() ?: emptyMap()
        val id = d["messageId"] ?: run { finish(); return }
        val urgente = d["urgent"] == "1"
        val chiediConferma = d["confirm"] == "1"
        NotificationManagerCompat.from(this).cancel(i.getIntExtra("notifId", Comunicazioni.idNotifica(id)))
        if (urgente) {
            if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }

        val radice = colonna()
        radice.addView(intestazione(if (urgente) "Comunicazione urgente" else "Comunicazione",
            listOfNotNull(d["from"]?.takeIf { it.isNotBlank() }, d["createdAt"]?.toLongOrNull()?.let { Ora.breve(it) }).joinToString(" · ")
        ).apply { if (urgente) setBackgroundColor(Colori.ROSSO) })
        val corpo = colonna().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
        corpo.aggiungi(testo(d["title"] ?: "", 22f, Colori.TESTO, true))
        corpo.aggiungi(testo(d["body"] ?: "", 18f).apply { setTextIsSelectable(true) }, 12)
        if (chiediConferma) {
            corpo.aggiungi(testo("Chi ha inviato questo messaggio ha chiesto una conferma di lettura.", 14f, Colori.GRIGIO), 24)
            corpo.aggiungi(bottone("HO LETTO", Colori.VERDE) {
                Comunicazioni.conferma(id, "readAt", this)
                avviso("Conferma inviata")
                finish()
            }.apply { textSize = 20f; setPadding(dp(16), dp(18), dp(16), dp(18)) }, 10)
        } else {
            corpo.aggiungi(bottone("Chiudi", Colori.SPENTO) { finish() }, 24)
        }
        radice.addView(scorrevole(corpo))
        setContentView(radice)
    }
}

/** Amministratori: scrivere una comunicazione e vedere quelle inviate. */
class ComunicazioniActivity : AppCompatActivity() {

    private lateinit var lista: LinearLayout
    private var utenti: List<Utente> = emptyList()
    private val scelti = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val radice = colonna()
        radice.addView(intestazione("Comunicazioni", "Avvisi e messaggi agli utenti"))
        val corpo = colonna().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)

        // ---- Nuova comunicazione ----
        val c = scheda()
        c.addView(testo("Nuova comunicazione", 16f, Colori.TESTO, true))
        val titolo = c.aggiungi(campo("Oggetto (es. Riunione, Allerta meteo)"), 6)
        val messaggio = c.aggiungi(campo("Testo del messaggio",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply {
            minLines = 4; gravity = Gravity.TOP
            filters = arrayOf(android.text.InputFilter.LengthFilter(Comunicazioni.MAX_TESTO))
        }, 6)

        c.aggiungi(testo("A chi", 15f, Colori.TESTO, true), 12)
        val gruppo = RadioGroup(this)
        val rbTutti = RadioButton(this).apply { id = View.generateViewId(); text = "Tutti gli utenti approvati"; isChecked = true }
        val rbScelti = RadioButton(this).apply { id = View.generateViewId(); text = "Solo gli utenti che scelgo" }
        gruppo.addView(rbTutti); gruppo.addView(rbScelti)
        c.addView(gruppo)
        val elenco = colonna().apply { visibility = View.GONE; setPadding(dp(8), 0, 0, 0) }
        c.addView(elenco)
        gruppo.setOnCheckedChangeListener { _, quale -> elenco.visibility = if (quale == rbScelti.id) View.VISIBLE else View.GONE }

        val swConferma = SwitchCompat(this).apply {
            text = "Chiedi la conferma di consegna e lettura"; textSize = 15f; isChecked = true
        }
        c.aggiungi(swConferma, 12)
        c.aggiungi(testo("Vedrai chi l'ha ricevuto (✓) e chi ha premuto Ho letto (✓✓).", 13f, Colori.GRIGIO), 2)
        val swUrgente = SwitchCompat(this).apply { text = "Urgente: suona come un allarme"; textSize = 15f }
        c.aggiungi(swUrgente, 10)
        c.aggiungi(testo("Da usare solo per avvisi operativi: sveglia anche di notte chi ha gli allarmi attivi.", 13f, Colori.GRIGIO), 2)

        c.aggiungi(bottone("Invia", Colori.NAVY) {
            val t = titolo.text.toString().trim()
            val m = messaggio.text.toString().trim()
            val tutti = rbTutti.isChecked
            when {
                t.isBlank() -> { avviso("Scrivi l'oggetto"); return@bottone }
                m.isBlank() -> { avviso("Scrivi il testo del messaggio"); return@bottone }
                !tutti && scelti.isEmpty() -> { avviso("Scegli almeno un utente"); return@bottone }
            }
            val quanti = if (tutti) utenti.size else scelti.size
            AlertDialog.Builder(this)
                .setTitle("Inviare la comunicazione?")
                .setMessage("Destinatari: $quanti.\nParte entro 5 minuti, al prossimo giro del servizio di controllo." +
                    if (swUrgente.isChecked) "\n\nÈ URGENTE: suonerà come un allarme." else "")
                .setPositiveButton("Invia") { _, _ ->
                    val uid = Fb.uid ?: return@setPositiveButton
                    Fb.db.collection("messages").add(mapOf(
                        "title" to t, "body" to m,
                        "to" to if (tutti) listOf("*") else scelti.toList(),
                        "confirm" to swConferma.isChecked, "urgent" to swUrgente.isChecked,
                        "by" to uid, "byName" to Preferenze.nome(this).ifBlank { Fb.email },
                        "createdAt" to System.currentTimeMillis(), "status" to "pending",
                    )).addOnSuccessListener {
                        avviso("Comunicazione in partenza")
                        titolo.setText(""); messaggio.setText("")
                    }.addOnFailureListener { avviso("Errore: ${it.message}") }
                }
                .setNegativeButton("Annulla", null)
                .show()
        }, 14)
        corpo.aggiungi(c)

        // Utenti approvati da scegliere
        Fb.db.collection("users").whereEqualTo("status", "approved").get().addOnSuccessListener { us ->
            utenti = us.documents.map { Utente.da(it) }.sortedWith(compareBy({ it.comune }, { it.cognome }))
            elenco.removeAllViews()
            utenti.forEach { u ->
                elenco.addView(CheckBox(this).apply {
                    text = "${u.nomeCompleto.ifBlank { u.email }} · ${u.comune}" + if (!u.haToken) " (telefono non registrato)" else ""
                    setOnCheckedChangeListener { _, si -> if (si) scelti.add(u.uid) else scelti.remove(u.uid) }
                })
            }
        }

        // ---- Inviate ----
        corpo.aggiungi(testo("Comunicazioni inviate", 15f, Colori.GRIGIO, true), 18)
        lista = corpo.aggiungi(colonna(), 4)
        Comunicazioni.ultime().addSnapshotListener(this) { snap, err ->
            lista.removeAllViews()
            if (err != null) { lista.aggiungi(testo("Errore: ${err.message}", 14f, Colori.ROSSO)); return@addSnapshotListener }
            val docs = snap?.documents ?: emptyList()
            if (docs.isEmpty()) lista.aggiungi(testo("Nessuna comunicazione.", 14f, Colori.GRIGIO))
            docs.forEach { d -> lista.aggiungi(schedaInviata(d), 8) }
        }
    }

    private fun schedaInviata(d: DocumentSnapshot): View {
        val c = scheda()
        val urgente = d.getBoolean("urgent") == true
        c.addView(testo((if (urgente) "URGENTE · " else "") + (d.getString("title") ?: ""), 16f,
            if (urgente) Colori.ROSSO else Colori.TESTO, true))
        c.aggiungi(testo(d.getString("body") ?: "", 14f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, 2)
        val stato = when (d.getString("status")) {
            "pending" -> "In partenza (entro 5 minuti)"
            "sending" -> "In invio..."
            else -> "Inviata a ${d.getLong("sentTo") ?: 0} il ${Ora.breve(d.getLong("sentAt"))}"
        }
        c.aggiungi(testo("${Ora.breve(d.getLong("createdAt"))} · ${d.getString("byName") ?: ""} · $stato", 13f, Colori.GRIGIO), 4)
        c.aggiungi(testo(if (d.getBoolean("confirm") == true) "Tocca per vedere le conferme" else "Tocca per i dettagli", 13f, Colori.BLU), 4)
        c.setOnClickListener { startActivity(Intent(this, ComunicazioneDettaglioActivity::class.java).putExtra("id", d.id)) }
        return c
    }
}

/** Amministratori: chi ha ricevuto e chi ha letto una comunicazione. */
class ComunicazioneDettaglioActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id") ?: run { finish(); return }
        val radice = colonna()
        val testa = intestazione("Comunicazione", "")
        radice.addView(testa)
        val corpo = colonna().apply { setPadding(dp(12), dp(12), dp(12), dp(24)) }
        radice.addView(scorrevole(corpo))
        setContentView(radice)
        val ref = Fb.db.collection("messages").document(id)

        ref.addSnapshotListener(this) { m, _ ->
            if (m == null || !m.exists()) { corpo.removeAllViews(); corpo.aggiungi(testo("Comunicazione eliminata.", 15f, Colori.GRIGIO)); return@addSnapshotListener }
            (testa.getChildAt(0) as TextView).text = m.getString("title") ?: "Comunicazione"
            (testa.getChildAt(1) as TextView).text = "${Ora.breve(m.getLong("createdAt"))} · ${m.getString("byName") ?: ""}"
            ref.collection("receipts").get().addOnSuccessListener { rs ->
                Fb.db.collection("users").get().addOnSuccessListener { us -> disegna(corpo, ref, m, rs.documents.associateBy { it.id }, us.documents.map { Utente.da(it) }) }
            }
        }
    }

    private fun disegna(
        corpo: LinearLayout, ref: com.google.firebase.firestore.DocumentReference, m: DocumentSnapshot,
        ricevute: Map<String, DocumentSnapshot>, tuttiGliUtenti: List<Utente>,
    ) {
        corpo.removeAllViews()
        val info = scheda()
        info.addView(testo(m.getString("body") ?: "", 15f).apply { setTextIsSelectable(true) })
        corpo.aggiungi(info)
        val stato = m.getString("status")
        if (stato == "pending") {
            corpo.aggiungi(testo("Non ancora partita: il servizio la spedisce al prossimo giro (entro 5 minuti).", 14f, Colori.ARANCIO, true), 12)
            corpo.aggiungi(bottone("Annulla l'invio", Colori.ROSSO) {
                AlertDialog.Builder(this).setMessage("Annullare questa comunicazione?")
                    .setPositiveButton("Sì") { _, _ -> ref.delete(); finish() }
                    .setNegativeButton("No", null).show()
            }, 8)
            return
        }
        val perUid = tuttiGliUtenti.associateBy { it.uid }
        @Suppress("UNCHECKED_CAST")
        val previsti = (m.get("recipientUids") as? List<String> ?: emptyList()).mapNotNull { perUid[it] }
        @Suppress("UNCHECKED_CAST")
        val irraggiungibili = (m.get("unreachableUids") as? List<String> ?: emptyList()).toSet()
        val conConferma = m.getBoolean("confirm") == true

        if (!conConferma) {
            corpo.aggiungi(testo("Inviata a ${m.getLong("sentTo") ?: 0} telefoni su ${previsti.size} destinatari, il ${Ora.breve(m.getLong("sentAt"))}.", 15f, Colori.TESTO, true), 14)
            corpo.aggiungi(testo("Per questa comunicazione non è stata chiesta la conferma.", 13f, Colori.GRIGIO), 4)
        } else {
            val letto = previsti.filter { Comunicazioni.quando(ricevute[it.uid], "readAt") != null }
            val consegnato = previsti.filter { it !in letto && Comunicazioni.quando(ricevute[it.uid], "deliveredAt") != null }
            val nessuna = previsti.filter { it !in letto && it !in consegnato }
            corpo.aggiungi(testo("Letto ${letto.size} · consegnato ${letto.size + consegnato.size} · destinatari ${previsti.size}", 17f, Colori.TESTO, true), 14)
            corpo.aggiungi(testo("✓✓ letto   ✓ consegnato sul telefono   ✗ nessuna conferma", 13f, Colori.GRIGIO), 4)
            letto.forEach { riga(corpo, "✓✓ ${it.nomeCompleto} (${it.comune}) letto alle ${Ora.soloOra(Comunicazioni.quando(ricevute[it.uid], "readAt"))}", Colori.VERDE, null) }
            consegnato.forEach { riga(corpo, "✓ ${it.nomeCompleto} (${it.comune}) consegnato alle ${Ora.soloOra(Comunicazioni.quando(ricevute[it.uid], "deliveredAt"))}", Colori.BLU, it) }
            nessuna.forEach {
                val perche = if (it.uid in irraggiungibili) " · telefono non registrato" else ""
                riga(corpo, "✗ ${it.nomeCompleto} (${it.comune})$perche · tocca per chiamare", Colori.ROSSO, it)
            }
        }
        corpo.aggiungi(bottone("Elimina dallo storico", Colori.SPENTO) {
            AlertDialog.Builder(this).setMessage("Eliminare questa comunicazione dallo storico?")
                .setPositiveButton("Elimina") { _, _ -> ref.delete(); finish() }
                .setNegativeButton("No", null).show()
        }, 24)
    }

    private fun riga(corpo: LinearLayout, t: String, colore: Int, chiama: Utente?) {
        corpo.aggiungi(testo(t, 15f, colore).apply {
            if (chiama != null && chiama.telefono.isNotBlank()) setOnClickListener {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + chiama.telefono)))
            }
        }, 6)
    }
}

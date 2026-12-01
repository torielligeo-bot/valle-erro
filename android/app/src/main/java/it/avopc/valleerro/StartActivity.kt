package it.avopc.valleerro

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.ListenerRegistration

/** Accesso, registrazione e attesa dell'approvazione. */
class StartActivity : AppCompatActivity() {

    private var ascolto: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Preferenze.avvertenzaLetta(this)) mostraAvvertenza() else verifica()
    }

    override fun onDestroy() {
        ascolto?.remove()
        super.onDestroy()
    }

    private fun mostraAvvertenza() {
        AlertDialog.Builder(this)
            .setTitle("Prima di iniziare")
            .setMessage(AVVERTENZA)
            .setCancelable(false)
            .setPositiveButton("Ho capito") { _, _ ->
                Preferenze.setAvvertenzaLetta(this)
                verifica()
            }
            .show()
    }

    private fun verifica() {
        val uid = Fb.uid
        if (uid == null) {
            schermataAccesso()
            return
        }
        schermataAttesa("Controllo il tuo profilo...", false)
        ascolto?.remove()
        ascolto = Fb.db.collection("users").document(uid).addSnapshotListener { doc, err ->
            if (err != null) {
                schermataAttesa("Non riesco a leggere il profilo: ${err.message}", true)
                return@addSnapshotListener
            }
            if (doc == null || !doc.exists()) {
                if (Fb.superAdmin) creaProfiloAmministratore() else schermataRegistrazione()
                return@addSnapshotListener
            }
            val u = Utente.da(doc)
            Preferenze.setNome(this, u.nomeCompleto)
            when (u.status) {
                "approved" -> {
                    ascolto?.remove()
                    Fb.aggiornaToken(this)
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                }
                "rejected" -> schermataAttesa("La tua richiesta non è stata approvata. Per informazioni contatta il coordinatore.", true)
                else -> schermataAttesa(
                    "Richiesta inviata. L'amministratore deve approvarla: appena lo fa, questa schermata si apre da sola.",
                    true
                )
            }
        }
    }

    // ---------- Accesso ----------

    private fun schermataAccesso() {
        val col = colonna()
        col.addView(intestazione("Valle Erro", "Allerta idrometri e pluviometri della valle dell'Erro"))
        val corpo = colonna().apply { setPadding(dp(20), dp(20), dp(20), dp(20)) }
        val email = corpo.aggiungi(campo("Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        val pass = corpo.aggiungi(campo("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD), 8)
        corpo.aggiungi(bottone("Accedi") {
            val e = email.text.toString().trim()
            val p = pass.text.toString()
            if (e.isEmpty() || p.isEmpty()) { avviso("Scrivi email e password"); return@bottone }
            Fb.auth.signInWithEmailAndPassword(e, p)
                .addOnSuccessListener { verifica() }
                .addOnFailureListener { avviso("Accesso non riuscito: controlla email e password") }
        }, 16)
        corpo.aggiungi(bottone("Sono nuovo: registrati", Colori.NAVY) { schermataRegistrazione() }, 10)
        corpo.aggiungi(testo("Password dimenticata?", 15f, Colori.BLU).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
            setOnClickListener {
                val e = email.text.toString().trim()
                if (e.isEmpty()) { avviso("Scrivi prima la tua email"); return@setOnClickListener }
                Fb.auth.sendPasswordResetEmail(e)
                    .addOnSuccessListener { avviso("Ti ho mandato un'email per reimpostare la password") }
                    .addOnFailureListener { avviso("Email non trovata") }
            }
        })
        corpo.aggiungi(testo(AVVERTENZA, 13f, Colori.GRIGIO), 28)
        col.aggiungi(corpo)
        setContentView(scorrevole(col))
    }

    // ---------- Registrazione ----------

    private fun schermataRegistrazione() {
        val giaAutenticato = Fb.uid != null
        val col = colonna()
        col.addView(intestazione("Registrazione", "I dati li vede solo l'amministratore"))
        val corpo = colonna().apply { setPadding(dp(20), dp(16), dp(20), dp(20)) }
        val nome = corpo.aggiungi(campo("Nome", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS))
        val cognome = corpo.aggiungi(campo("Cognome", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS), 4)
        val telefono = corpo.aggiungi(campo("Telefono", InputType.TYPE_CLASS_PHONE), 4)
        val email = corpo.aggiungi(
            campo("Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, Fb.auth.currentUser?.email ?: ""), 4
        ).apply { isEnabled = !giaAutenticato }
        corpo.aggiungi(testo("Comune", 13f, Colori.GRIGIO), 12)
        val comune = corpo.aggiungi(Spinner(this).apply {
            adapter = ArrayAdapter(this@StartActivity, android.R.layout.simple_spinner_dropdown_item, COMUNI)
        })
        val ruolo = corpo.aggiungi(campo("Ruolo (es. sindaco, volontario, tecnico comunale)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES), 8)
        val pass = if (giaAutenticato) null else
            corpo.aggiungi(campo("Scegli una password (almeno 6 caratteri)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD), 8)

        corpo.aggiungi(bottone("Invia la richiesta") {
            val dati = mapOf(
                "nome" to nome.text.toString().trim(),
                "cognome" to cognome.text.toString().trim(),
                "telefono" to telefono.text.toString().trim(),
                "email" to email.text.toString().trim().lowercase(),
                "comune" to comune.selectedItem.toString(),
                "ruolo" to ruolo.text.toString().trim(),
            )
            if (dati.values.any { it.isEmpty() }) { avviso("Compila tutti i campi"); return@bottone }
            if (giaAutenticato) {
                salvaProfilo(dati)
            } else {
                val p = pass?.text.toString()
                if (p.length < 6) { avviso("La password deve avere almeno 6 caratteri"); return@bottone }
                Fb.auth.createUserWithEmailAndPassword(dati.getValue("email"), p)
                    .addOnSuccessListener { salvaProfilo(dati) }
                    .addOnFailureListener { avviso("Registrazione non riuscita: ${it.message}") }
            }
        }, 18)
        corpo.aggiungi(bottone("Indietro", Colori.SPENTO) {
            if (giaAutenticato) Fb.auth.signOut()
            schermataAccesso()
        }, 10)
        col.aggiungi(corpo)
        setContentView(scorrevole(col))
    }

    private fun salvaProfilo(dati: Map<String, String>) {
        val uid = Fb.uid ?: return
        val profilo = HashMap<String, Any>(dati)
        val superAdmin = Fb.superAdmin
        profilo["status"] = if (superAdmin) "approved" else "pending"
        profilo["role"] = if (superAdmin) "admin" else "user"
        profilo["alarmsEnabled"] = true
        profilo["createdAt"] = System.currentTimeMillis()
        Fb.db.collection("users").document(uid).set(profilo)
            .addOnSuccessListener { verifica() }
            .addOnFailureListener { avviso("Non riesco a salvare: ${it.message}") }
    }

    private fun creaProfiloAmministratore() {
        // Primo accesso dell'amministratore principale: chiedo i dati una volta sola
        schermataRegistrazione()
    }

    // ---------- Attesa ----------

    private fun schermataAttesa(messaggio: String, conEsci: Boolean) {
        val col = colonna()
        col.addView(intestazione("Valle Erro"))
        val corpo = colonna().apply {
            setPadding(dp(24), dp(40), dp(24), dp(24))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        corpo.aggiungi(testo(messaggio, 17f).apply { gravity = Gravity.CENTER })
        if (conEsci) {
            corpo.aggiungi(bottone("Esci", Colori.SPENTO) {
                ascolto?.remove()
                Fb.auth.signOut()
                schermataAccesso()
            }, 24)
        }
        col.addView(corpo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(col)
    }
}

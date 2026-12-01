package it.avopc.valleerro

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query

/** Schermata principale con le schede in basso: Mappa, Stazioni, Allarmi, Impostazioni, Gestione. */
class MainActivity : AppCompatActivity() {

    private lateinit var contenitore: FrameLayout
    private lateinit var sottotitolo: android.widget.TextView
    private var mappa: PannelloMappa? = null
    private val ascolti = mutableListOf<ListenerRegistration>()

    var stazioni: List<Stazione> = emptyList()
        private set
    var utente: Utente? = null
        private set
    var ultimoControllo: Long? = null
        private set
    private var schedaAttiva = ID_STAZIONI

    private val permessoNotifiche = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = Fb.uid
        if (uid == null) {
            startActivity(Intent(this, StartActivity::class.java))
            finish()
            return
        }

        val radice = colonna()
        val testa = intestazione("Valle Erro", "")
        sottotitolo = testa.getChildAt(1) as android.widget.TextView
        radice.addView(testa)
        contenitore = FrameLayout(this)
        radice.addView(contenitore, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val nav = BottomNavigationView(this).apply {
            labelVisibilityMode = com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED
            menu.add(0, ID_MAPPA, 0, "Mappa").setIcon(android.R.drawable.ic_dialog_map)
            menu.add(0, ID_STAZIONI, 1, "Stazioni").setIcon(android.R.drawable.ic_menu_sort_by_size)
            menu.add(0, ID_ALLARMI, 2, "Allarmi").setIcon(android.R.drawable.ic_lock_idle_alarm)
            menu.add(0, ID_IMPOSTAZIONI, 3, "Impostazioni").setIcon(android.R.drawable.ic_menu_preferences)
            setOnItemSelectedListener { mostra(it.itemId); true }
        }
        radice.addView(nav)
        setContentView(radice)

        if (Build.VERSION.SDK_INT >= 33) permessoNotifiche.launch(Manifest.permission.POST_NOTIFICATIONS)

        // Profilo: se l'utente viene sospeso o promosso, l'app si adegua
        ascolti += Fb.db.collection("users").document(uid).addSnapshotListener { doc, _ ->
            if (doc == null || !doc.exists()) return@addSnapshotListener
            val u = Utente.da(doc)
            val primaVolta = utente == null
            utente = u
            Preferenze.setAllarmiAttivi(this, u.alarmsEnabled)
            if (u.status != "approved" && !Fb.superAdmin) {
                startActivity(Intent(this, StartActivity::class.java))
                finish()
                return@addSnapshotListener
            }
            val haGestione = nav.menu.findItem(ID_GESTIONE) != null
            if (u.admin && !haGestione) nav.menu.add(0, ID_GESTIONE, 4, "Gestione").setIcon(android.R.drawable.ic_menu_manage)
            if (!u.admin && haGestione) nav.menu.removeItem(ID_GESTIONE)
            if (primaVolta) nav.selectedItemId = ID_STAZIONI
        }
        ascolti += Fb.db.collection("stations").whereEqualTo("enabled", true)
            .addSnapshotListener { snap, err ->
                if (err != null) { avviso("Errore stazioni: ${err.message}"); return@addSnapshotListener }
                stazioni = snap?.documents?.map { Stazione.da(it) }?.sortedBy { it.ordine } ?: emptyList()
                aggiorna()
            }
        ascolti += Fb.db.collection("status").document("checker").addSnapshotListener { doc, _ ->
            ultimoControllo = doc?.getLong("lastRun")
            aggiornaSottotitolo()
            aggiorna()
        }
    }

    private fun aggiornaSottotitolo() {
        val t = ultimoControllo
        sottotitolo.text = when {
            t == null -> "Servizio di controllo non ancora partito"
            System.currentTimeMillis() - t > 20 * 60000 -> "ATTENZIONE: il controllo non risponde dalle ${Ora.breve(t)}"
            else -> "Ultimo controllo alle ${Ora.soloOra(t)}"
        }
        sottotitolo.setTextColor(
            if (t == null || System.currentTimeMillis() - t > 20 * 60000) Colori.GIALLO else android.graphics.Color.parseColor("#C9D6EA")
        )
    }

    private fun mostra(id: Int) {
        schedaAttiva = id
        mappa?.onPause()
        mappa = null
        contenitore.removeAllViews()
        val vista: View = when (id) {
            ID_MAPPA -> PannelloMappa(this).also { mappa = it; it.onResume() }.vista
            ID_ALLARMI -> PannelloAllarmi(this).vista
            ID_IMPOSTAZIONI -> PannelloImpostazioni(this).vista
            ID_GESTIONE -> PannelloGestione(this).vista
            else -> PannelloStazioni(this).vista
        }
        contenitore.addView(vista)
        aggiorna()
    }

    /** Ridisegna il pannello attivo con i dati nuovi. */
    private fun aggiorna() {
        val v = contenitore.getChildAt(0) ?: return
        (v.tag as? Aggiornabile)?.aggiorna()
    }

    fun apriStazione(id: String) = startActivity(Intent(this, StationActivity::class.java).putExtra("id", id))

    override fun onResume() {
        super.onResume()
        mappa?.onResume()
        if (::sottotitolo.isInitialized) aggiornaSottotitolo()
    }

    override fun onPause() {
        mappa?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        ascolti.forEach { it.remove() }
        super.onDestroy()
    }

    companion object {
        const val ID_MAPPA = 1
        const val ID_STAZIONI = 2
        const val ID_ALLARMI = 3
        const val ID_IMPOSTAZIONI = 4
        const val ID_GESTIONE = 5

        fun ordinaAllarmi() = Fb.db.collection("alarms").orderBy("createdAt", Query.Direction.DESCENDING).limit(40)
    }
}

/** Un pannello che sa ridisegnarsi quando arrivano dati nuovi. */
interface Aggiornabile {
    fun aggiorna()
}

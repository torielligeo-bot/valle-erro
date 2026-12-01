package it.avopc.valleerro

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging

/** Email dell'amministratore principale: deve coincidere con quella in firestore.rules. */
const val SUPER_ADMIN = "torielli.geo@gmail.com"

val COMUNI = listOf("Pareto", "Cartosio", "Malvicino", "Ponzone", "Melazzo", "Acqui Terme", "Altro")

const val AVVERTENZA = "Valle Erro è un monitoraggio integrativo per l'informazione locale. " +
    "Non sostituisce i bollettini di allerta di ARPA Piemonte e ARPAL né le procedure dei piani " +
    "comunali di protezione civile. I dati arrivano con 30-60 minuti di ritardo."

const val FONTE = "Dati: ARPA Piemonte e ARPAL tramite Meteo 3R (CC BY 4.0) e rete amatoriale Dati Meteo Asti"

object Fb {
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val uid: String? get() = auth.currentUser?.uid
    val email: String get() = auth.currentUser?.email?.lowercase() ?: ""
    val superAdmin: Boolean get() = email == SUPER_ADMIN

    fun aggiornaToken(context: Context) {
        val u = uid ?: return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            db.collection("users").document(u).update(
                mapOf("fcmToken" to token, "lastSeen" to System.currentTimeMillis(), "appVersion" to versione(context))
            )
        }
    }

    fun versione(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }
}

data class Utente(
    val uid: String,
    val nome: String,
    val cognome: String,
    val telefono: String,
    val email: String,
    val comune: String,
    val ruolo: String,
    val status: String,
    val role: String,
    val alarmsEnabled: Boolean,
    val haToken: Boolean,
    val lastSeen: Long?,
) {
    val admin: Boolean get() = role == "admin" || email.lowercase() == SUPER_ADMIN
    val nomeCompleto: String get() = "$nome $cognome".trim()

    companion object {
        fun da(d: DocumentSnapshot) = Utente(
            uid = d.id,
            nome = d.getString("nome") ?: "",
            cognome = d.getString("cognome") ?: "",
            telefono = d.getString("telefono") ?: "",
            email = d.getString("email") ?: "",
            comune = d.getString("comune") ?: "",
            ruolo = d.getString("ruolo") ?: "",
            status = d.getString("status") ?: "pending",
            role = d.getString("role") ?: "user",
            alarmsEnabled = d.getBoolean("alarmsEnabled") ?: true,
            haToken = !d.getString("fcmToken").isNullOrEmpty(),
            lastSeen = d.getLong("lastSeen"),
        )
    }
}

data class Stazione(
    val id: String,
    val nome: String,
    val comune: String,
    val tipo: String,
    val lat: Double,
    val lon: Double,
    val enabled: Boolean,
    val ordine: Int,
    val soglie: List<Double?>,
    val pioggia: Map<String, List<Double?>>,
    val crescita: Double?,
    val mutaMin: Int,
    val note: String,
    val livello: Int,
    val valore: Double?,
    val unita: String,
    val chiave: String?,
    val valori: Map<String, Double?>,
    val oraDato: Long?,
    val aggiornato: Long?,
    val muta: Boolean,
    val motivo: String,
    val tendenza: Double?,
    val errore: String?,
    val fonte: String,
    val storico: List<Punto>,
) {
    val idrometro: Boolean get() = tipo == "I"
    val amatoriale: Boolean get() = fonte == "DMA"

    companion object {
        private fun lista(v: Any?): List<Double?> =
            (v as? List<*>)?.map { (it as? Number)?.toDouble() } ?: listOf(null, null, null)

        fun da(d: DocumentSnapshot): Stazione {
            val stato = d.get("state") as? Map<*, *> ?: emptyMap<String, Any>()
            val pioggia = (d.get("pioggia") as? Map<*, *>)?.entries
                ?.associate { it.key.toString() to lista(it.value) } ?: emptyMap()
            val valori = (stato["values"] as? Map<*, *>)?.entries
                ?.associate { it.key.toString() to (it.value as? Number)?.toDouble() } ?: emptyMap()
            val tipo = d.getString("tipo") ?: "P"
            return Stazione(
                id = d.id,
                nome = d.getString("nome") ?: d.id,
                comune = d.getString("comune") ?: "",
                tipo = tipo,
                lat = d.getDouble("lat") ?: 0.0,
                lon = d.getDouble("lon") ?: 0.0,
                enabled = d.getBoolean("enabled") ?: false,
                ordine = d.getLong("ordine")?.toInt() ?: 99,
                soglie = lista(d.get("soglie")),
                pioggia = pioggia,
                crescita = d.getDouble("crescita"),
                mutaMin = d.getLong("mutaMin")?.toInt() ?: 120,
                note = d.getString("note") ?: "",
                livello = (stato["level"] as? Number)?.toInt() ?: 0,
                valore = (stato["value"] as? Number)?.toDouble(),
                unita = stato["unit"] as? String ?: if (tipo == "I") "m" else "mm",
                chiave = stato["key"] as? String,
                valori = valori,
                oraDato = (stato["dataTime"] as? Number)?.toLong(),
                aggiornato = (stato["updated"] as? Number)?.toLong(),
                muta = stato["muta"] as? Boolean ?: false,
                motivo = stato["reason"] as? String ?: "",
                tendenza = (stato["trend"] as? Number)?.toDouble(),
                errore = stato["errore"] as? String,
                fonte = d.getString("fonte") ?: if (d.id.startsWith("DMA_")) "DMA" else "M3R",
                storico = (stato["hist"] as? List<*>)?.mapNotNull { p ->
                    val m = p as? Map<*, *> ?: return@mapNotNull null
                    val t = (m["t"] as? Number)?.toLong() ?: return@mapNotNull null
                    val r = (m["r"] as? Number)?.toDouble() ?: return@mapNotNull null
                    Punto(t, r)
                } ?: emptyList(),
            )
        }
    }
}

object Preferenze {
    private fun p(c: Context) = c.getSharedPreferences("valleerro", Context.MODE_PRIVATE)
    fun allarmiAttivi(c: Context) = p(c).getBoolean("allarmi", true)
    fun setAllarmiAttivi(c: Context, v: Boolean) = p(c).edit().putBoolean("allarmi", v).apply()
    fun nome(c: Context) = p(c).getString("nome", "") ?: ""
    fun setNome(c: Context, v: String) = p(c).edit().putString("nome", v).apply()
    fun avvertenzaLetta(c: Context) = p(c).getBoolean("avvertenza", false)
    fun setAvvertenzaLetta(c: Context) = p(c).edit().putBoolean("avvertenza", true).apply()
}

/** Dallo storico del totale giornaliero (rete Dati Meteo Asti) ricava la pioggia caduta nelle "ore" precedenti a ogni lettura. */
fun cumulateMobili(storico: List<Punto>, ore: Int): List<Punto> {
    val out = ArrayList<Punto>()
    val incrementi = storico.mapIndexed { i, p ->
        if (i == 0) Punto(p.t, 0.0) else {
            val prima = storico[i - 1].v
            Punto(p.t, if (p.v >= prima) p.v - prima else p.v)
        }
    }
    for (p in incrementi) {
        val inizio = p.t - ore * 3600_000L
        val somma = incrementi.filter { it.t > inizio && it.t <= p.t }.sumOf { it.v }
        out.add(Punto(p.t, Math.round(somma * 10) / 10.0))
    }
    return out
}

package it.avopc.valleerro

import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions

/** Schermata a tutto schermo che suona finché non si preme "Ricevuto". */
class AlarmActivity : AppCompatActivity() {

    private var player: MediaPlayer? = null
    private var vibratore: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var dati: Map<String, String> = emptyMap()
    private var notifId = 0
    private var confermato = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mostraSopraBlocco()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                avviso("Premi Ricevuto per fermare l'allarme")
            }
        })
        carica(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        carica(intent)
    }

    private fun carica(i: Intent) {
        val extras = i.extras
        dati = extras?.keySet()?.mapNotNull { k -> extras.getString(k)?.let { k to it } }?.toMap() ?: emptyMap()
        notifId = i.getIntExtra("notifId", Allarmi.idNotifica(dati["alarmId"] ?: "prova"))
        costruisci()
        // La notifica smette di suonare: da qui il suono lo gestisce questa schermata
        Allarmi.annulla(this, notifId)
        Allarmi.promemoriaSilenzioso(this, dati, notifId)
        avviaSuono()
    }

    private fun mostraSopraBlocco() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
    }

    private fun costruisci() {
        val livello = dati["level"]?.toIntOrNull() ?: 1
        val colore = Colori.livello(livello)
        window.statusBarColor = colore
        val col = colonna().apply {
            setBackgroundColor(colore)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(32))
        }
        val testoScuro = livello == 1
        val c = if (testoScuro) Colori.TESTO else Color.WHITE

        col.aggiungi(testo((dati["label"] ?: Colori.nomeLivello(livello)).uppercase(), 40f, c, true).apply { gravity = Gravity.CENTER })
        col.aggiungi(testo(dati["stationName"] ?: "", 26f, c, true).apply { gravity = Gravity.CENTER }, 12)
        dati["comune"]?.takeIf { it.isNotBlank() }?.let {
            col.aggiungi(testo(it, 17f, c).apply { gravity = Gravity.CENTER }, 2)
        }

        val valore = dati["value"]?.toDoubleOrNull()
        if (valore != null) {
            val unita = dati["unit"] ?: ""
            col.aggiungi(testo("${numero(valore)} $unita", 54f, c, true).apply { gravity = Gravity.CENTER }, 24)
            dati["threshold"]?.toDoubleOrNull()?.let {
                col.aggiungi(testo("Soglia superata: ${numero(it)} $unita", 17f, c).apply { gravity = Gravity.CENTER }, 4)
            }
        }
        dati["trend"]?.toDoubleOrNull()?.let {
            val segno = if (it > 0) "+" else ""
            col.aggiungi(testo("Tendenza: $segno${numero(it, 0)} cm nell'ultima ora", 17f, c).apply { gravity = Gravity.CENTER }, 4)
        }
        col.aggiungi(testo(dati["reason"] ?: "", 17f, c).apply { gravity = Gravity.CENTER }, 18)
        dati["dataTime"]?.toLongOrNull()?.let {
            col.aggiungi(testo("Dato delle ${Ora.breve(it)}", 15f, c).apply { gravity = Gravity.CENTER }, 8)
        }

        val spazio = android.view.View(this)
        col.addView(spazio, android.widget.LinearLayout.LayoutParams(1, 0, 1f))

        col.aggiungi(bottone("RICEVUTO", Colori.NAVY) { conferma() }.apply {
            textSize = 24f
            setPadding(dp(16), dp(22), dp(16), dp(22))
        }, 24)
        val stazioneId = dati["stationId"]
        if (!stazioneId.isNullOrBlank() && stazioneId != "TEST" && dati["local"] != "1") {
            col.aggiungi(bottone("Ricevuto e apri la stazione", Color.parseColor("#33000000")) {
                conferma()
                startActivity(Intent(this, StationActivity::class.java).putExtra("id", stazioneId))
            }, 12)
        }
        setContentView(col)
    }

    private fun avviaSuono() {
        if (player != null || dati["silenzioso"] == "1") return
        val am = getSystemService(AudioManager::class.java)
        // Se il volume sveglia è a zero lo alzo: è un allarme di protezione civile
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max * 0.7) {
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, (max * 0.85).toInt(), 0) } catch (_: Exception) { }
        }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) { }

        vibratore = getSystemService(Vibrator::class.java)
        try {
            vibratore?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 500, 800, 500), 0))
        } catch (_: Exception) { }

        // Dopo 15 minuti smetto di suonare da qui, resta il promemoria nelle notifiche
        handler.postDelayed({ fermaSuono() }, 15 * 60 * 1000L)
    }

    private fun fermaSuono() {
        try { player?.stop() } catch (_: Exception) { }
        player?.release()
        player = null
        vibratore?.cancel()
    }

    private fun conferma() {
        confermato = true
        fermaSuono()
        Allarmi.annulla(this, notifId)
        val alarmId = dati["alarmId"]
        val uid = Fb.uid
        if (alarmId != null && uid != null && dati["local"] != "1") {
            Fb.db.collection("alarms").document(alarmId).collection("acks").document(uid).set(
                mapOf(
                    "uid" to uid,
                    "nome" to Preferenze.nome(this),
                    "at" to FieldValue.serverTimestamp(),
                    "atLocal" to System.currentTimeMillis(),
                ),
                SetOptions.merge()
            )
        }
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        fermaSuono()
        super.onDestroy()
    }
}

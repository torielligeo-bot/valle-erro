package it.avopc.valleerro

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Notifiche dell'app.
 * - Canale "allarmi": suono di sveglia sul flusso allarme, vibrazione, ignora il Non disturbare
 *   (se l'utente lo concede), notifica a tutto schermo che apre AlarmActivity.
 * - Canale "info": avvisi normali (rientri, nuove registrazioni, stazioni mute).
 */
object Allarmi {
    const val CANALE_ALLARMI = "allarmi_v1"
    const val CANALE_INFO = "info_v1"
    const val CANALE_IN_CORSO = "in_corso_v1"

    fun creaCanali(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val suono = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val attr = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val allarmi = NotificationChannel(CANALE_ALLARMI, "Allarmi idrometri e pluviometri", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Suona come una sveglia quando una stazione supera una soglia"
            setSound(suono, attr)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val info = NotificationChannel(CANALE_INFO, "Avvisi", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Rientri sotto soglia, nuove registrazioni, stazioni mute"
        }
        val inCorso = NotificationChannel(CANALE_IN_CORSO, "Allarme in corso", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Promemoria silenzioso finché l'allarme non viene confermato"
            setSound(null, null)
        }
        nm.createNotificationChannels(listOf(allarmi, info, inCorso))
    }

    fun puoNotificare(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(c).areNotificationsEnabled()
    }

    fun idNotifica(alarmId: String): Int = 1000 + (alarmId.hashCode() and 0xFFFF)

    /** Mostra l'allarme: notifica insistente + schermata a tutto schermo. */
    fun mostra(c: Context, dati: Map<String, String>) {
        val alarmId = dati["alarmId"] ?: "prova"
        val id = idNotifica(alarmId)
        val livello = dati["level"]?.toIntOrNull() ?: 1
        val etichetta = dati["label"] ?: Colori.nomeLivello(livello)
        val stazione = dati["stationName"] ?: "Stazione"
        val testo = dati["reason"]?.takeIf { it.isNotBlank() } ?: "Valore oltre soglia"

        val intent = Intent(c, AlarmActivity::class.java).apply {
            for ((k, v) in dati) putExtra(k, v)
            putExtra("notifId", id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val n = NotificationCompat.Builder(c, CANALE_ALLARMI)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setColor(Colori.livello(livello))
            .setContentTitle("$etichetta: $stazione")
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT

        if (!puoNotificare(c)) {
            // Senza permesso notifiche provo almeno ad aprire la schermata (funziona se l'app è in primo piano)
            try { c.startActivity(intent) } catch (_: Exception) { }
            return
        }
        try {
            NotificationManagerCompat.from(c).notify(id, n)
        } catch (_: SecurityException) { }
    }

    /** Sostituisce la notifica che suona con un promemoria silenzioso (il suono lo gestisce AlarmActivity). */
    fun promemoriaSilenzioso(c: Context, dati: Map<String, String>, id: Int) {
        if (!puoNotificare(c)) return
        val intent = Intent(c, AlarmActivity::class.java).apply {
            for ((k, v) in dati) putExtra(k, v)
            putExtra("notifId", id)
            putExtra("silenzioso", "1")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, CANALE_IN_CORSO)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle("Allarme da confermare: ${dati["stationName"] ?: ""}")
            .setContentText("Tocca e premi Ricevuto")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        try { NotificationManagerCompat.from(c).notify(id, n) } catch (_: SecurityException) { }
    }

    fun info(c: Context, titolo: String, testo: String) {
        if (!puoNotificare(c)) return
        val pi = PendingIntent.getActivity(
            c, 0, Intent(c, StartActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(c, CANALE_INFO)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setColor(Colori.NAVY)
            .setContentTitle(titolo)
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(c).notify((titolo + testo).hashCode(), n)
        } catch (_: SecurityException) { }
    }

    fun annulla(c: Context, id: Int) = NotificationManagerCompat.from(c).cancel(id)

    /** Allarme di prova solo su questo telefono. */
    fun prova(c: Context) = mostra(
        c,
        mapOf(
            "alarmId" to "prova-locale",
            "stationName" to "Prova su questo telefono",
            "level" to "2",
            "label" to "PROVA",
            "reason" to "Se senti suonare e vedi questa schermata, gli allarmi funzionano. Premi Ricevuto.",
            "test" to "1",
            "local" to "1",
        )
    )
}

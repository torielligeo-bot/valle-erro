package it.avopc.valleerro

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val uid = Fb.uid ?: return
        Fb.db.collection("users").document(uid).update("fcmToken", token)
    }

    override fun onMessageReceived(msg: RemoteMessage) {
        val d = msg.data
        when (d["type"]) {
            "alarm" -> {
                // Il servizio manda gli allarmi solo a chi li ha attivi; qui ricontrollo l'impostazione locale
                if (Preferenze.allarmiAttivi(this) || d["test"] == "1") Allarmi.mostra(this, d)
            }
            "message" -> Comunicazioni.ricevuta(this, d)
            "info" -> Allarmi.info(this, d["title"] ?: "Valle Erro", d["body"] ?: "")
            else -> msg.notification?.let { Allarmi.info(this, it.title ?: "Valle Erro", it.body ?: "") }
        }
    }
}

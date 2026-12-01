package it.avopc.valleerro

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Colori e piccoli aiuti per costruire le schermate da codice. */
object Colori {
    val NAVY = Color.parseColor("#1F3864")
    val BLU = Color.parseColor("#2E75B6")
    val SFONDO = Color.parseColor("#F3F5F9")
    val TESTO = Color.parseColor("#1B1F27")
    val GRIGIO = Color.parseColor("#5B6475")
    val VERDE = Color.parseColor("#2E7D32")
    val GIALLO = Color.parseColor("#F9A825")
    val ARANCIO = Color.parseColor("#EF6C00")
    val ROSSO = Color.parseColor("#C62828")
    val SPENTO = Color.parseColor("#9E9E9E")

    fun livello(l: Int): Int = when (l) {
        1 -> GIALLO
        2 -> ARANCIO
        3 -> ROSSO
        else -> VERDE
    }

    fun nomeLivello(l: Int): String = when (l) {
        1 -> "Attenzione"
        2 -> "Preallarme"
        3 -> "Allarme"
        else -> "Normale"
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.colonna(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.riga(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.testo(t: String, size: Float = 15f, color: Int = Colori.TESTO, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

fun Context.sfondoArrotondato(color: Int, raggioDp: Int = 12, bordo: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(raggioDp).toFloat()
        if (bordo != null) setStroke(dp(1), bordo)
    }

fun Context.bottone(t: String, colore: Int = Colori.BLU, azione: () -> Unit): Button = Button(this).apply {
    text = t
    isAllCaps = false
    textSize = 15f
    setTextColor(Color.WHITE)
    background = sfondoArrotondato(colore, 10)
    setPadding(dp(16), dp(10), dp(16), dp(10))
    stateListAnimator = null
    setOnClickListener { azione() }
}

fun Context.scheda(): LinearLayout = colonna().apply {
    background = sfondoArrotondato(Color.WHITE, 14)
    setPadding(dp(14), dp(12), dp(14), dp(12))
    elevation = dp(2).toFloat()
}

fun Context.campo(hint: String, tipo: Int = InputType.TYPE_CLASS_TEXT, valore: String = ""): EditText =
    EditText(this).apply {
        this.hint = hint
        inputType = tipo
        setText(valore)
        setSingleLine(tipo != (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
    }

fun Context.scorrevole(contenuto: View): ScrollView = ScrollView(this).apply {
    isFillViewport = true
    addView(contenuto)
}

/** Aggiunge una vista a tutta larghezza con un margine sopra. */
fun <T : View> LinearLayout.aggiungi(v: T, sopraDp: Int = 0): T {
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.topMargin = context.dp(sopraDp)
    addView(v, lp)
    return v
}

/** Aggiunge una vista che occupa lo spazio rimasto in una riga. */
fun <T : View> LinearLayout.aggiungiPeso(v: T, peso: Float = 1f, sinistraDp: Int = 0): T {
    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, peso)
    lp.leftMargin = context.dp(sinistraDp)
    addView(v, lp)
    return v
}

fun Context.intestazione(titolo: String, sottotitolo: String? = null): LinearLayout = colonna().apply {
    setBackgroundColor(Colori.NAVY)
    setPadding(dp(16), dp(14), dp(16), dp(12))
    addView(testo(titolo, 20f, Color.WHITE, true))
    if (sottotitolo != null) addView(testo(sottotitolo, 13f, Color.parseColor("#C9D6EA")))
}

fun Context.avviso(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

fun Activity.suUi(azione: () -> Unit) = runOnUiThread { if (!isFinishing && !isDestroyed) azione() }

object Ora {
    private val zona = TimeZone.getTimeZone("Europe/Rome")
    fun breve(ms: Long?): String {
        if (ms == null || ms <= 0) return "-"
        return SimpleDateFormat("dd/MM HH:mm", Locale.ITALY).apply { timeZone = zona }.format(Date(ms))
    }
    fun soloOra(ms: Long?): String {
        if (ms == null || ms <= 0) return "-"
        return SimpleDateFormat("HH:mm", Locale.ITALY).apply { timeZone = zona }.format(Date(ms))
    }
    fun fa(ms: Long?): String {
        if (ms == null || ms <= 0) return ""
        val min = (System.currentTimeMillis() - ms) / 60000
        return when {
            min < 1 -> "adesso"
            min < 60 -> "$min min fa"
            min < 60 * 24 -> "${min / 60} h ${min % 60} min fa"
            else -> "${min / 1440} giorni fa"
        }
    }
}

fun numero(v: Double?, cifre: Int = 2): String {
    if (v == null) return "-"
    val s = String.format(Locale.ITALY, "%.${cifre}f", v)
    return if (s.contains(',')) s.trimEnd('0').trimEnd(',') else s
}

package it.avopc.valleerro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

/** Grafico semplice: linea (livello) o barre (pioggia), con le soglie tratteggiate. */
class Grafico(context: Context) : View(context) {

    private var punti: List<Punto> = emptyList()
    private var soglie: List<Double?> = emptyList()
    private var barre = false
    private var unita = ""

    private val pLinea = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colori.BLU; strokeWidth = context.dp(2).toFloat(); style = Paint.Style.STROKE }
    private val pBarre = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colori.BLU; style = Paint.Style.FILL }
    private val pAssi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D5DAE3"); strokeWidth = 1f }
    private val pTesto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colori.GRIGIO; textSize = context.dp(11).toFloat() }
    private val pSoglia = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = context.dp(1).toFloat() * 1.5f
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val fmtOra = SimpleDateFormat("HH:mm", Locale.ITALY).apply { timeZone = TimeZone.getTimeZone("Europe/Rome") }
    private val fmtGiorno = SimpleDateFormat("dd/MM", Locale.ITALY).apply { timeZone = TimeZone.getTimeZone("Europe/Rome") }

    fun imposta(punti: List<Punto>, soglie: List<Double?>, barre: Boolean, unita: String) {
        val inizio = System.currentTimeMillis() - 48 * 3600 * 1000L
        this.punti = punti.filter { it.t >= inizio }
        this.soglie = soglie
        this.barre = barre
        this.unita = unita
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, context.dp(220))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sx = context.dp(44).toFloat()
        val dx = width - context.dp(8).toFloat()
        val alto = context.dp(10).toFloat()
        val basso = height - context.dp(24).toFloat()
        if (punti.size < 2) {
            canvas.drawText("Dati insufficienti per il grafico", sx, height / 2f, pTesto)
            return
        }
        val t0 = punti.first().t.toDouble()
        val t1 = punti.last().t.toDouble()
        val valori = punti.map { it.v }
        val sogliaVisibile = soglie.filterNotNull()
        var vmin = if (barre) 0.0 else valori.minOrNull() ?: 0.0
        var vmax = valori.maxOrNull() ?: 1.0
        // Mostro la prima soglia se è vicina, così si capisce quanto manca
        sogliaVisibile.firstOrNull()?.let { if (it <= vmax * 1.6 + 0.5) vmax = max(vmax, it) }
        if (vmax - vmin < 0.2) { vmax += 0.1; vmin -= 0.1 }
        val margine = (vmax - vmin) * 0.08
        vmax += margine
        if (!barre) vmin -= margine

        fun x(t: Long) = (sx + (t - t0) / max(1.0, t1 - t0) * (dx - sx)).toFloat()
        fun y(v: Double) = (basso - (v - vmin) / (vmax - vmin) * (basso - alto)).toFloat()

        // Griglia orizzontale con etichette
        for (i in 0..4) {
            val v = vmin + (vmax - vmin) * i / 4
            val yy = y(v)
            canvas.drawLine(sx, yy, dx, yy, pAssi)
            canvas.drawText(numero(v, if (vmax - vmin < 3) 2 else 0), context.dp(2).toFloat(), yy + context.dp(4), pTesto)
        }
        // Etichette del tempo ogni 12 ore
        val passo = 12 * 3600 * 1000L
        var t = (punti.first().t / passo + 1) * passo
        while (t < punti.last().t) {
            val xx = x(t)
            canvas.drawLine(xx, alto, xx, basso, pAssi)
            val etichetta = fmtGiorno.format(Date(t)) + " " + fmtOra.format(Date(t))
            canvas.drawText(etichetta, min(xx - context.dp(26), dx - context.dp(60)), height - context.dp(6).toFloat(), pTesto)
            t += passo
        }

        // Soglie
        soglie.forEachIndexed { i, s ->
            if (s != null && s in vmin..vmax) {
                pSoglia.color = Colori.livello(i + 1)
                canvas.drawLine(sx, y(s), dx, y(s), pSoglia)
            }
        }

        if (barre) {
            val larghezza = max(2f, (dx - sx) / punti.size * 0.7f)
            for (p in punti) {
                val xx = x(p.t)
                pBarre.color = Colori.livello(livelloDi(p.v))
                if (pBarre.color == Colori.VERDE) pBarre.color = Colori.BLU
                canvas.drawRect(xx - larghezza / 2, y(p.v), xx + larghezza / 2, y(0.0), pBarre)
            }
        } else {
            val path = Path()
            punti.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.t), y(p.v)) else path.lineTo(x(p.t), y(p.v)) }
            canvas.drawPath(path, pLinea)
        }
        canvas.drawText(unita, sx + context.dp(4), alto + context.dp(10), pTesto)
    }

    private fun livelloDi(v: Double): Int {
        var l = 0
        soglie.forEachIndexed { i, s -> if (s != null && v >= s) l = i + 1 }
        return l
    }
}

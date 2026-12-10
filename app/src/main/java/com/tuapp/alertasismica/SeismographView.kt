package com.tuapp.alertasismica

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

class SeismographView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val samples = ArrayDeque<Float>(120).apply {
        repeat(120) { addLast(0f) }
    }

    // Umbral por defecto en m/s² (0.18f = 18 en SeekBar de 5 a 100 dividido entre 100)
    var threshold: Float = 0.18f
        set(value) {
            field = value
            invalidate()
        }

    private val gridPaint = Paint().apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 2f
    }

    private val thresholdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }

    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }

    fun pushSample(magnitude: Float) {
        if (samples.size >= 120) {
            samples.removeFirst()
        }
        samples.addLast(magnitude.coerceIn(0f, 4f))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#0B1120"))

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Líneas guía horizontales
        for (i in 1..3) {
            val y = (h / 4f) * i
            canvas.drawLine(0f, y, w, y, gridPaint)
        }

        // Línea de umbral de sensibilidad (escala máxima de 4.0 m/s²)
        val maxScale = 4.0f
        val thresholdY = h - ((threshold / maxScale) * h).coerceIn(0f, h)
        canvas.drawLine(0f, thresholdY, w, thresholdY, thresholdPaint)

        // Curva del sismógrafo
        val path = Path()
        val stepX = if (samples.size > 1) w / (samples.size - 1) else w
        samples.forEachIndexed { index, value ->
            val x = index * stepX
            val y = h - ((value / maxScale) * h).coerceIn(0f, h)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        // Cambiar a rojo si el último valor supera el umbral
        wavePaint.color = if ((samples.lastOrNull() ?: 0f) >= threshold) {
            Color.parseColor("#EF4444")
        } else {
            Color.parseColor("#00E5FF")
        }

        canvas.drawPath(path, wavePaint)
    }
}
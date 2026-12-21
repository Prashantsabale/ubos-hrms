package com.ubos.hr.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.ubos.hr.R
import kotlin.math.max

/** Dependency-free Material-style bar chart for live attendance status distribution. */
class DashboardChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var values: List<Pair<String, Int>> = emptyList()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.ubos_red)
    }
    private val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.ubos_gold)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.ubos_ink)
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.ubos_track)
    }

    fun submit(newValues: List<Pair<String, Int>>) {
        values = newValues.take(5)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 40 || h < 40) return
        val pad = 24f
        val baseline = h - pad - 34f
        canvas.drawRoundRect(RectF(0f, 0f, w, h), 18f, 18f, trackPaint)
        if (values.isEmpty()) {
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("No attendance data yet", w / 2, h / 2, labelPaint)
            return
        }
        val maxValue = max(1, values.maxOf { it.second })
        val slot = (w - pad * 2) / values.size
        val barWidth = (slot * 0.58f).coerceAtMost(72f)
        values.forEachIndexed { index, (label, count) ->
            val center = pad + slot * index + slot / 2
            val barHeight = ((baseline - pad) * count / maxValue).coerceAtLeast(6f)
            val left = center - barWidth / 2
            val top = baseline - barHeight
            canvas.drawRoundRect(RectF(left, top, left + barWidth, baseline), 10f, 10f,
                if (index % 2 == 0) barPaint else goldPaint)
            valuePaint.color = if (index % 2 == 0) Color.WHITE else ContextCompat.getColor(context, R.color.ubos_ink)
            canvas.drawText(count.toString(), center, top - 8f, valuePaint)
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(label, center, h - 10f, labelPaint)
        }
    }
}

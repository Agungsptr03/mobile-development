package com.asik.ai.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.asik.ai.data.model.HealthStatus
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class HealthGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private var animatedScore = 0f
    private var activeStatus = HealthStatus.HEALTHY
    private var animator: ValueAnimator? = null

    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EDF3F1")
        style = Paint.Style.FILL
    }

    private val innerDiscPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        setShadowLayer(14f * density, 0f, 5f * density, Color.parseColor("#18073B2E"))
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD9D4")
        strokeWidth = 1.4f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DCE6E3")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 12f * density
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 12f * density
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 22f * density
    }

    private val tipDotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val tipDotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D9458")
        style = Paint.Style.FILL
    }

    private val scoreTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E1B18")
        textSize = 44f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val unitTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6D827C")
        textSize = 11f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val arcRect = RectF()
    private val shaderMatrix = Matrix()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setScore(targetScore: Int, status: HealthStatus, animate: Boolean = true) {
        activeStatus = status
        val clamped = targetScore.coerceIn(0, 100).toFloat()
        animator?.cancel()

        if (!animate) {
            animatedScore = clamped
            invalidate()
            return
        }

        val startVal = if (animatedScore == clamped) 0f else animatedScore
        animator = ValueAnimator.ofFloat(startVal, clamped).apply {
            duration = 920L
            interpolator = DecelerateInterpolator(2.4f)
            addUpdateListener { anim ->
                animatedScore = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun configureShaders(cx: Float, cy: Float) {
        val (c1, c2, glow, tip) = when (activeStatus) {
            HealthStatus.HEALTHY -> Quad("#075E49", "#10B981", "#2410B981", "#0D9458")
            HealthStatus.WARNING -> Quad("#B45309", "#F59E0B", "#26F59E0B", "#D97706")
            HealthStatus.CRITICAL -> Quad("#9F1239", "#FB7185", "#24E11D48", "#E11D48")
        }

        val sweep = SweepGradient(
            cx,
            cy,
            intArrayOf(Color.parseColor(c1), Color.parseColor(c2), Color.parseColor(c2)),
            floatArrayOf(0f, 0.72f, 1f)
        )
        shaderMatrix.reset()
        shaderMatrix.postRotate(140f, cx, cy)
        sweep.setLocalMatrix(shaderMatrix)
        progressPaint.shader = sweep
        glowPaint.color = Color.parseColor(glow)
        tipDotInnerPaint.color = Color.parseColor(tip)
    }

    private data class Quad(val c1: String, val c2: String, val glow: String, val tip: String)

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val size = min(width, height).toFloat()
        if (size <= 0f) return

        val cx = width / 2f
        val cy = height / 2f
        configureShaders(cx, cy)

        val outerRadius = (size / 2f) - (10f * density)
        val arcRadius = outerRadius - (11f * density)
        val innerDiscRadius = arcRadius - (14f * density)

        canvas.drawCircle(cx, cy, outerRadius, outerRingPaint)

        // Subtle radial tick marks around inner ring
        val startAngle = 145f
        val maxSweep = 250f
        val tickCount = 24
        for (i in 0..tickCount) {
            val angleDeg = startAngle + (maxSweep * i / tickCount)
            val rad = Math.toRadians(angleDeg.toDouble())
            val rInner = innerDiscRadius - (2f * density)
            val rOuter = innerDiscRadius + (3f * density)
            val x1 = cx + (rInner * cos(rad)).toFloat()
            val y1 = cy + (rInner * sin(rad)).toFloat()
            val x2 = cx + (rOuter * cos(rad)).toFloat()
            val y2 = cy + (rOuter * sin(rad)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, tickPaint)
        }

        canvas.drawCircle(cx, cy, innerDiscRadius - (2f * density), innerDiscPaint)

        arcRect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)
        val activeSweep = (animatedScore / 100f) * maxSweep

        canvas.drawArc(arcRect, startAngle, maxSweep, false, trackPaint)

        if (activeSweep > 1f) {
            canvas.drawArc(arcRect, startAngle, activeSweep, false, glowPaint)
            canvas.drawArc(arcRect, startAngle, activeSweep, false, progressPaint)

            // Glowing tip indicator riding the arc tip
            val tipRad = Math.toRadians((startAngle + activeSweep).toDouble())
            val tipX = cx + (arcRadius * cos(tipRad)).toFloat()
            val tipY = cy + (arcRadius * sin(tipRad)).toFloat()
            canvas.drawCircle(tipX, tipY, 7.5f * density, tipDotOuterPaint)
            canvas.drawCircle(tipX, tipY, 4.5f * density, tipDotInnerPaint)
        }

        val displayedScore = animatedScore.roundToInt().toString()
        canvas.drawText(displayedScore, cx, cy + (11f * density), scoreTextPaint)
        canvas.drawText("SKOR / 100", cx, cy + (30f * density), unitTextPaint)
    }
}
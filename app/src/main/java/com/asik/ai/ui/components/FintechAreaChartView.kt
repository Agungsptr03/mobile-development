package com.asik.ai.ui.components

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.asik.ai.data.model.PeriodCashflow
import com.asik.ai.util.FormatUtils
import kotlin.math.max
import kotlin.math.min

class FintechAreaChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class MetricType {
        NET_PROFIT,
        INCOME,
        EXPENSE
    }

    private var data: List<PeriodCashflow> = emptyList()
    private var metricType: MetricType = MetricType.NET_PROFIT
    private var selectedIndex: Int = -1

    // Normalized Y values (0f = bottom, 1f = top) for smooth point-to-point morphing
    private var startNormYs: FloatArray = FloatArray(0)
    private var targetNormYs: FloatArray = FloatArray(0)
    private var currentNormYs: FloatArray = FloatArray(0)
    private var targetZeroNorm: Float = 0f
    private var startZeroNorm: Float = 0f
    private var currentZeroNorm: Float = 0f

    private var revealProgress: Float = 1f
    private var morphAnimator: ValueAnimator? = null
    private var revealAnimator: ValueAnimator? = null

    var onSelectionChanged: ((PeriodCashflow, MetricType) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private val dotGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD8D4")
        style = Paint.Style.FILL
    }

    private val zeroLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        strokeWidth = 1.2f * density
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 5f * density), 0f)
    }

    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#590E1B18")
        strokeWidth = 1.2f * density
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
    }

    private val lineGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val nodeHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val nodeCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#738781")
        textSize = 10.5f * scaledDensity
        textAlign = Paint.Align.CENTER
    }

    private val axisLabelActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E1B18")
        textSize = 11f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val hintLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8CA09A")
        textSize = 9.5f * scaledDensity
        textAlign = Paint.Align.LEFT
    }

    private val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#81948E")
        textSize = 12f * scaledDensity
        textAlign = Paint.Align.CENTER
    }

    private val linePath = Path()
    private val areaPath = Path()
    private var chartLeft = 0f
    private var chartRight = 0f
    private var cachedMaxVal = 0.0
    private var cachedMinVal = 0.0

    fun setData(periods: List<PeriodCashflow>, animate: Boolean = true) {
        data = periods
        selectedIndex = if (periods.isNotEmpty()) periods.lastIndex else -1
        computeTargets()
        currentNormYs = targetNormYs.copyOf()
        currentZeroNorm = targetZeroNorm

        morphAnimator?.cancel()
        revealAnimator?.cancel()

        if (animate && periods.isNotEmpty()) {
            revealProgress = 0f
            revealAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 780L
                interpolator = DecelerateInterpolator(2.2f)
                addUpdateListener {
                    revealProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            revealProgress = 1f
            invalidate()
        }

        emitSelection()
    }

    fun setMetricType(type: MetricType) {
        if (metricType == type) return
        metricType = type
        if (data.isEmpty()) return

        startNormYs = if (currentNormYs.size == data.size) currentNormYs.copyOf() else FloatArray(data.size) { 0f }
        startZeroNorm = currentZeroNorm
        computeTargets()

        morphAnimator?.cancel()
        revealAnimator?.cancel()
        revealProgress = 1f

        morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 480L
            interpolator = DecelerateInterpolator(2.3f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                if (currentNormYs.size != targetNormYs.size) {
                    currentNormYs = FloatArray(targetNormYs.size)
                }
                for (i in targetNormYs.indices) {
                    val s = startNormYs.getOrElse(i) { 0f }
                    currentNormYs[i] = s + (targetNormYs[i] - s) * t
                }
                currentZeroNorm = startZeroNorm + (targetZeroNorm - startZeroNorm) * t
                invalidate()
            }
            start()
        }

        emitSelection()
    }

    fun getCurrentMetricType(): MetricType = metricType

    private fun extractValue(item: PeriodCashflow, type: MetricType): Double {
        return when (type) {
            MetricType.NET_PROFIT -> item.netCashflow
            MetricType.INCOME -> item.income
            MetricType.EXPENSE -> item.expense
        }
    }

    private fun computeTargets() {
        if (data.isEmpty()) {
            targetNormYs = FloatArray(0)
            targetZeroNorm = 0f
            return
        }

        val vals = data.map { extractValue(it, metricType) }
        val rawMax = vals.maxOrNull() ?: 0.0
        val rawMin = vals.minOrNull() ?: 0.0

        val upper: Double
        val lower: Double
        if (metricType == MetricType.NET_PROFIT) {
            val spread = max(rawMax - rawMin, max(kotlin.math.abs(rawMax), kotlin.math.abs(rawMin)) * 0.4).coerceAtLeast(1.0)
            upper = max(rawMax, 0.0) + spread * 0.16
            lower = min(rawMin, 0.0) - (if (rawMin < 0.0) spread * 0.16 else spread * 0.06)
        } else {
            val top = rawMax.coerceAtLeast(1.0)
            upper = top * 1.14
            lower = (rawMin * 0.72).coerceAtLeast(0.0).let { if (top - it < top * 0.25) 0.0 else it }
        }

        cachedMaxVal = upper
        cachedMinVal = lower
        val range = (upper - lower).coerceAtLeast(1.0)

        targetNormYs = FloatArray(vals.size) { i ->
            ((vals[i] - lower) / range).toFloat().coerceIn(0.04f, 0.96f)
        }
        targetZeroNorm = ((0.0 - lower) / range).toFloat().coerceIn(0f, 1f)
    }

    private fun emitSelection() {
        if (selectedIndex in data.indices) {
            onSelectionChanged?.invoke(data[selectedIndex], metricType)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        morphAnimator?.cancel()
        revealAnimator?.cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (data.isEmpty()) return super.onTouchEvent(event)
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val span = (chartRight - chartLeft).coerceAtLeast(1f)
            val ratio = ((event.x - chartLeft) / span).coerceIn(0f, 1f)
            val idx = if (data.size == 1) 0 else Math.round(ratio * (data.size - 1)).coerceIn(0, data.lastIndex)
            if (idx != selectedIndex) {
                selectedIndex = idx
                invalidate()
                emitSelection()
            }
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (data.isEmpty() || currentNormYs.size != data.size) {
            canvas.drawText("Belum ada data mingguan", w / 2f, h / 2f, emptyTextPaint)
            return
        }

        val leftPad = 18f * density
        val rightPad = 18f * density
        val topPad = 18f * density
        val bottomPad = 30f * density

        chartLeft = leftPad
        chartRight = w - rightPad
        val chartTop = topPad
        val chartBottom = h - bottomPad
        val chartW = (chartRight - chartLeft).coerceAtLeast(1f)
        val chartH = (chartBottom - chartTop).coerceAtLeast(1f)

        // Subtle modern dot-matrix backdrop (pengganti grid garis putus-putus kaku)
        val cols = 13
        val rows = 5
        val dx = chartW / (cols - 1)
        val dy = chartH / (rows - 1)
        val dotRadius = 1.25f * density
        for (r in 0 until rows) {
            val y = chartTop + (r * dy)
            for (c in 0 until cols) {
                val x = chartLeft + (c * dx)
                canvas.drawCircle(x, y, dotRadius, dotGridPaint)
            }
        }

        // Subtle min/max scale hints at top-left
        val maxHint = FormatUtils.formatCompactRupiah(cachedMaxVal).replace("Rp ", "")
        canvas.drawText("Maks $maxHint", chartLeft, chartTop - (5f * density), hintLabelPaint)

        // Baseline zero reference when Net Profit has negative periods
        val hasNegative = metricType == MetricType.NET_PROFIT && data.any { it.netCashflow < 0.0 }
        val zeroY = chartBottom - (currentZeroNorm * chartH)
        if (hasNegative && currentZeroNorm in 0.05f..0.95f) {
            canvas.drawLine(chartLeft, zeroY, chartRight, zeroY, zeroLinePaint)
            canvas.drawText("Rp 0", chartLeft, zeroY - (4f * density), hintLabelPaint)
        }

        // Palette based on metric & health polarity
        val isDeficitNet = metricType == MetricType.NET_PROFIT && data.sumOf { it.netCashflow } < 0.0
        val (strokeHex, glowHex, fillTopHex, fillBotHex) = when {
            isDeficitNet -> Quad("#E11D48", "#24E11D48", "#3CE11D48", "#00E11D48")
            metricType == MetricType.EXPENSE -> Quad("#D97706", "#24F59E0B", "#3BF59E0B", "#00F59E0B")
            else -> Quad("#075E49", "#2410B981", "#4010B981", "#0010B981")
        }

        linePaint.color = Color.parseColor(strokeHex)
        lineGlowPaint.color = Color.parseColor(glowHex)
        nodeCorePaint.color = Color.parseColor(strokeHex)
        nodeHaloPaint.color = Color.parseColor(glowHex)

        areaPaint.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            Color.parseColor(fillTopHex),
            Color.parseColor(fillBotHex),
            Shader.TileMode.CLAMP
        )

        // Compute pixel coordinates
        val points = ArrayList<PointF>(data.size)
        val stepX = if (data.size == 1) 0f else chartW / (data.size - 1)
        for (i in data.indices) {
            val x = if (data.size == 1) chartLeft + chartW / 2f else chartLeft + (stepX * i)
            val y = chartBottom - (currentNormYs[i] * chartH)
            points.add(PointF(x, y))
        }

        // Monotone cubic Hermite spline (halus tanpa overshoot aneh)
        val baselineY = if (hasNegative) zeroY else chartBottom
        buildMonotonePath(points, baselineY)

        val save = canvas.save()
        canvas.clipRect(chartLeft - (6f * density), 0f, chartLeft + ((chartW + 16f * density) * revealProgress), h)

        canvas.drawPath(areaPath, areaPaint)
        canvas.drawPath(linePath, lineGlowPaint)
        canvas.drawPath(linePath, linePaint)

        // Subtle vertices
        for (i in points.indices) {
            if (i != selectedIndex) {
                val pt = points[i]
                canvas.drawCircle(pt.x, pt.y, 4.2f * density, nodeRingPaint)
                canvas.drawCircle(pt.x, pt.y, 2.5f * density, nodeCorePaint)
            }
        }

        // Active vertical crosshair + luminous beacon node
        if (selectedIndex in points.indices && revealProgress > 0.55f) {
            val activePt = points[selectedIndex]
            canvas.drawLine(activePt.x, chartTop, activePt.x, chartBottom, crosshairPaint)
            canvas.drawCircle(activePt.x, activePt.y, 14f * density, nodeHaloPaint)
            canvas.drawCircle(activePt.x, activePt.y, 7f * density, nodeRingPaint)
            canvas.drawCircle(activePt.x, activePt.y, 4.4f * density, nodeCorePaint)
        }

        canvas.restoreToCount(save)

        // X-axis human-readable date ranges (1-7 Okt, 8-14 Okt, ...)
        for (i in data.indices) {
            val isSelected = i == selectedIndex
            val labelX = points[i].x.coerceIn(chartLeft + (18f * density), chartRight - (18f * density))
            canvas.drawText(
                data[i].periodLabel,
                labelX,
                h - (6f * density),
                if (isSelected) axisLabelActivePaint else axisLabelPaint
            )
        }
    }

    private fun buildMonotonePath(points: List<PointF>, baselineY: Float) {
        linePath.reset()
        areaPath.reset()
        val n = points.size
        if (n == 0) return

        linePath.moveTo(points[0].x, points[0].y)
        areaPath.moveTo(points[0].x, baselineY)
        areaPath.lineTo(points[0].x, points[0].y)

        if (n == 1) {
            areaPath.lineTo(points[0].x, baselineY)
            areaPath.close()
            return
        }

        // Compute secant slopes & tangents (Fritsch-Carlson monotone interpolation)
        val dx = FloatArray(n - 1)
        val dy = FloatArray(n - 1)
        val slopes = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            dx[i] = (points[i + 1].x - points[i].x).coerceAtLeast(1f)
            dy[i] = points[i + 1].y - points[i].y
            slopes[i] = dy[i] / dx[i]
        }

        val tangents = FloatArray(n)
        tangents[0] = slopes[0]
        tangents[n - 1] = slopes[n - 2]
        for (i in 1 until n - 1) {
            tangents[i] = if (slopes[i - 1] * slopes[i] <= 0f) {
                0f
            } else {
                (slopes[i - 1] + slopes[i]) * 0.5f
            }
        }

        for (i in 0 until n - 1) {
            val p0 = points[i]
            val p1 = points[i + 1]
            val c1x = p0.x + dx[i] / 3f
            val c1y = p0.y + tangents[i] * dx[i] / 3f
            val c2x = p1.x - dx[i] / 3f
            val c2y = p1.y - tangents[i + 1] * dx[i] / 3f
            linePath.cubicTo(c1x, c1y, c2x, c2y, p1.x, p1.y)
            areaPath.cubicTo(c1x, c1y, c2x, c2y, p1.x, p1.y)
        }

        areaPath.lineTo(points.last().x, baselineY)
        areaPath.close()
    }

    private data class Quad(val stroke: String, val glow: String, val fillTop: String, val fillBot: String)
}
package com.asik.ai.ui.components

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.asik.ai.data.model.CategoryBreakdown
import com.asik.ai.util.FormatUtils
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

class ExpenseDonutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private var categories: List<CategoryBreakdown> = emptyList()
    private var totalExpense: Double = 0.0
    private var selectedIdx: Int = -1
    private var sweepProgress: Float = 1f
    private var animator: ValueAnimator? = null

    var onCategorySelected: ((Int) -> Unit)? = null

    private val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E1EAE7")
        style = Paint.Style.STROKE
        strokeWidth = 18f * density
    }

    private val centerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6E827C")
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.CENTER
    }

    private val centerValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E1B18")
        textSize = 15.5f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val arcRect = RectF()
    private val segmentAngles = mutableListOf<Pair<Float, Float>>()

    fun setData(list: List<CategoryBreakdown>, total: Double, animate: Boolean = true) {
        categories = list.take(5)
        totalExpense = total
        selectedIdx = -1
        animator?.cancel()

        if (animate && categories.isNotEmpty()) {
            sweepProgress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 820L
                interpolator = DecelerateInterpolator(2.3f)
                addUpdateListener {
                    sweepProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            sweepProgress = 1f
            invalidate()
        }
    }

    fun selectIndex(index: Int) {
        selectedIdx = if (index == selectedIdx) -1 else index
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && categories.isNotEmpty()) {
            val cx = width / 2f
            val cy = height / 2f
            val dx = event.x - cx
            val dy = event.y - cy
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            val radius = (min(width, height) / 2f) - (18f * density)

            if (dist in (radius - 26f * density)..(radius + 26f * density)) {
                var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                deg = (deg + 90f + 360f) % 360f
                val hitIdx = segmentAngles.indexOfFirst { (start, end) -> deg in start..end }
                if (hitIdx >= 0) {
                    selectedIdx = if (selectedIdx == hitIdx) -1 else hitIdx
                    invalidate()
                    onCategorySelected?.invoke(selectedIdx)
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val size = min(width, height).toFloat()
        if (size <= 0f) return

        val cx = width / 2f
        val cy = height / 2f
        val baseStroke = 18f * density
        val radius = (size / 2f) - (18f * density)
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawCircle(cx, cy, radius, trackPaint)
        segmentAngles.clear()

        if (categories.isEmpty()) {
            canvas.drawText("Belum ada", cx, cy, centerLabelPaint)
            return
        }

        val totalPct = categories.sumOf { it.percentage }.coerceAtLeast(1.0)
        var cursorAngle = -90f
        var normalizedCursor = 0f
        val gapDeg = if (categories.size > 1) 3.2f else 0f

        categories.forEachIndexed { idx, item ->
            val rawSweep = ((item.percentage / totalPct).toFloat() * 360f)
            val drawnSweep = (rawSweep - gapDeg).coerceAtLeast(2f) * sweepProgress
            segmentAngles.add(normalizedCursor to (normalizedCursor + rawSweep))

            val isSelected = idx == selectedIdx
            segmentPaint.color = Color.parseColor(PALETTE[idx % PALETTE.size])
            segmentPaint.strokeWidth = if (isSelected) baseStroke + (5f * density) else baseStroke
            segmentPaint.alpha = if (selectedIdx == -1 || isSelected) 255 else 110

            canvas.drawArc(arcRect, cursorAngle, drawnSweep, false, segmentPaint)
            cursorAngle += rawSweep
            normalizedCursor += rawSweep
        }

        val activeItem = categories.getOrNull(selectedIdx)
        if (activeItem != null) {
            canvas.drawText(activeItem.category.take(14), cx, cy - (4f * density), centerLabelPaint)
            canvas.drawText(FormatUtils.formatPercent(activeItem.percentage), cx, cy + (15f * density), centerValuePaint)
        } else {
            canvas.drawText("TOTAL BIAYA", cx, cy - (4f * density), centerLabelPaint)
            canvas.drawText(FormatUtils.formatCompactRupiah(totalExpense), cx, cy + (15f * density), centerValuePaint)
        }
    }

    companion object {
        val PALETTE = listOf("#075E49", "#10B981", "#0EA5E9", "#E07A16", "#64748B")
    }
}
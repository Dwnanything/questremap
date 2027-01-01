package com.questremap.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.questremap.app.model.Control
import com.questremap.app.model.Hand

data class ControllerVisualState(
    val hand: Hand,
    val connected: Boolean,
    val deviceName: String?,
    val pressed: Set<Control>,
    val observedButtons: Set<Control>,
    val stickX: Float?,
    val stickY: Float?,
    val trigger: Float?,
    val grip: Float?,
    val stickAvailable: Boolean,
    val triggerAvailable: Boolean,
    val gripAvailable: Boolean
)

class ControllerMonitorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    var state: ControllerVisualState? = null
        set(value) {
            field = value
            invalidate()
        }

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff232840.toInt() }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff596080.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val inactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff343b5b.toInt() }
    private val unknownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff252a40.toInt() }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffa879ff.toInt() }
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff424a6a.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xfff1efff.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 15f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xffc2c7e2.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 11f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = state ?: return
        val scale = minOf(width / 360f, height / 285f)
        if (scale <= 0f) return
        val save = canvas.save()
        canvas.translate((width - 360f * scale) / 2f, (height - 285f * scale) / 2f)
        canvas.scale(scale, scale)

        val body = Path().apply {
            moveTo(120f, 76f)
            cubicTo(93f, 82f, 77f, 108f, 89f, 140f)
            lineTo(119f, 219f)
            cubicTo(127f, 237f, 148f, 235f, 156f, 214f)
            lineTo(171f, 176f)
            lineTo(189f, 176f)
            lineTo(204f, 214f)
            cubicTo(212f, 235f, 233f, 237f, 241f, 219f)
            lineTo(271f, 140f)
            cubicTo(283f, 108f, 267f, 82f, 240f, 76f)
            cubicTo(207f, 70f, 153f, 70f, 120f, 76f)
            close()
        }
        canvas.drawPath(body, bodyPaint)
        canvas.drawPath(body, outlinePaint)

        val trigger = if (current.hand == Hand.LEFT) Control.LEFT_TRIGGER else Control.RIGHT_TRIGGER
        val grip = if (current.hand == Hand.LEFT) Control.LEFT_GRIP else Control.RIGHT_GRIP
        drawButton(canvas, 180f, 55f, trigger, current, 18f)
        drawButton(canvas, 180f, 204f, grip, current, 18f)

        val faceA = if (current.hand == Hand.LEFT) Control.X else Control.A
        val faceB = if (current.hand == Hand.LEFT) Control.Y else Control.B
        drawButton(canvas, 224f, 111f, faceA, current)
        drawButton(canvas, 254f, 141f, faceB, current)
        val stickClick = if (current.hand == Hand.LEFT) Control.LEFT_STICK_CLICK else Control.RIGHT_STICK_CLICK

        val stickBox = RectF(113f, 85f, 177f, 149f)
        canvas.drawRoundRect(
            stickBox,
            10f,
            10f,
            when {
                stickClick in current.pressed -> activePaint
                stickClick in current.observedButtons -> railPaint
                else -> unknownPaint
            }
        )
        if (stickClick !in current.observedButtons) {
            canvas.drawText("?", 169f, 96f, captionPaint)
        }
        canvas.drawLine(145f, 89f, 145f, 145f, outlinePaint)
        canvas.drawLine(117f, 117f, 173f, 117f, outlinePaint)
        if (current.stickX != null && current.stickY != null) {
            val dotX = (145f + current.stickX.coerceIn(-1f, 1f) * 25f)
            val dotY = (117f + current.stickY.coerceIn(-1f, 1f) * 25f)
            canvas.drawCircle(dotX, dotY, 6f, activePaint)
        } else {
            canvas.drawText(
                if (current.stickAvailable) "WAIT" else "N/A",
                145f, 121f, captionPaint
            )
        }
        canvas.drawText("STICK", 145f, 163f, captionPaint)

        drawMeter(canvas, 43f, 246f, 126f, "TRIGGER", current.trigger, current.triggerAvailable)
        drawMeter(canvas, 191f, 246f, 126f, "GRIP", current.grip, current.gripAvailable)
        canvas.drawText(
            "${current.hand.title.uppercase()} TOUCH",
            180f, 279f, captionPaint
        )
        canvas.restoreToCount(save)
    }

    private fun drawButton(
        canvas: Canvas,
        x: Float,
        y: Float,
        control: Control,
        current: ControllerVisualState,
        radius: Float = 20f
    ) {
        val buttonPaint = when {
            control in current.pressed -> activePaint
            control in current.observedButtons -> inactivePaint
            else -> unknownPaint
        }
        canvas.drawCircle(x, y, radius, buttonPaint)
        canvas.drawCircle(x, y, radius, outlinePaint)
        val label = when (control) {
            Control.LEFT_TRIGGER, Control.RIGHT_TRIGGER -> "TR"
            Control.LEFT_GRIP, Control.RIGHT_GRIP -> "GR"
            Control.LEFT_STICK_CLICK, Control.RIGHT_STICK_CLICK -> "ST"
            else -> control.label
        }
        canvas.drawText(label, x, y + 5f, textPaint)
        if (control !in current.observedButtons) {
            canvas.drawText("?", x + radius - 3f, y - radius + 5f, captionPaint)
        }
    }

    private fun drawMeter(
        canvas: Canvas,
        x: Float,
        y: Float,
        width: Float,
        title: String,
        value: Float?,
        available: Boolean
    ) {
        canvas.drawText(title, x + width / 2f, y - 8f, captionPaint)
        val track = RectF(x, y, x + width, y + 8f)
        canvas.drawRoundRect(track, 4f, 4f, railPaint)
        if (value != null) {
            val end = x + width * value.coerceIn(0f, 1f)
            canvas.drawRoundRect(RectF(x, y, end.coerceAtLeast(x + 1f), y + 8f), 4f, 4f, activePaint)
        }
        canvas.drawText(
            value?.let { "${(it.coerceIn(0f, 1f) * 100f).toInt()}%" }
                ?: if (available) "waiting for event" else "not exposed",
            x + width / 2f, y + 24f, captionPaint
        )
    }
}

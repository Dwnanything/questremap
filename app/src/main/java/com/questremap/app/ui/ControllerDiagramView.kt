package com.questremap.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.questremap.app.engine.RemappingEngine
import com.questremap.app.model.Control
import com.questremap.app.model.ControllerProfile
import com.questremap.app.model.Hand

class ControllerDiagramView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    var hand: Hand = Hand.RIGHT
        set(value) {
            field = value
            invalidate()
        }
    var profile: ControllerProfile? = null
        set(value) {
            field = value
            invalidate()
        }
    var selectedControl: Control? = null
        set(value) {
            field = value
            invalidate()
        }
    var globallyEnabled: Boolean = true
        set(value) {
            field = value
            invalidate()
        }
    var pressedControls: Set<Control> = emptySet()
        set(value) {
            field = value
            invalidate()
        }
    var leftTriggerValue: Float? = null
        set(value) {
            field = value?.coerceIn(0f, 1f)
            invalidate()
        }
    var rightTriggerValue: Float? = null
        set(value) {
            field = value?.coerceIn(0f, 1f)
            invalidate()
        }
    var leftGripValue: Float? = null
        set(value) {
            field = value?.coerceIn(0f, 1f)
            invalidate()
        }
    var rightGripValue: Float? = null
        set(value) {
            field = value?.coerceIn(0f, 1f)
            invalidate()
        }
    var onControlSelected: ((Control) -> Unit)? = null

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff22263d.toInt() }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff596080.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff424a6a.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 15f
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff343b5b.toInt() }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffa879ff.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xfff1efff.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 19f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val smallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xffc2c7e2.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 12f
    }
    private val hitAreas = mutableListOf<Pair<RectF, Control>>()

    init {
        contentDescription = "Interactive ${hand.title.lowercase()} Touch controller diagram"
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width / 360f, height / 250f)
        val save = canvas.save()
        canvas.translate((width - 360f * scale) / 2f, (height - 250f * scale) / 2f)
        canvas.scale(scale, scale)
        hitAreas.clear()

        val mirror = if (hand == Hand.LEFT) -1f else 1f
        canvas.save()
        canvas.scale(mirror, 1f, 180f, 120f)
        val body = Path().apply {
            moveTo(120f, 82f)
            cubicTo(93f, 87f, 78f, 113f, 91f, 143f)
            lineTo(120f, 213f)
            cubicTo(129f, 231f, 150f, 230f, 157f, 210f)
            lineTo(170f, 172f)
            lineTo(190f, 172f)
            lineTo(203f, 210f)
            cubicTo(210f, 230f, 231f, 231f, 240f, 213f)
            lineTo(269f, 143f)
            cubicTo(282f, 113f, 267f, 87f, 240f, 82f)
            cubicTo(207f, 76f, 153f, 76f, 120f, 82f)
            close()
        }
        canvas.drawPath(body, bodyPaint)
        canvas.drawPath(body, outlinePaint)
        canvas.drawArc(RectF(101f, 25f, 259f, 181f), 190f, 160f, false, ringPaint)
        canvas.drawRoundRect(RectF(126f, 55f, 234f, 92f), 14f, 14f, nodePaint)
        canvas.drawText("TRIGGER", 180f, 79f, smallTextPaint)
        canvas.restore()

        val faceOne = if (hand == Hand.RIGHT) Control.A else Control.X
        val faceTwo = if (hand == Hand.RIGHT) Control.B else Control.Y
        drawNode(canvas, 225f, 111f, faceOne)
        drawNode(canvas, 254f, 139f, faceTwo)
        val stick = if (hand == Hand.RIGHT) Control.RIGHT_STICK_CLICK else Control.LEFT_STICK_CLICK
        drawNode(canvas, 147f, 137f, stick)
        val trigger = if (hand == Hand.RIGHT) Control.RIGHT_TRIGGER else Control.LEFT_TRIGGER
        val grip = if (hand == Hand.RIGHT) Control.RIGHT_GRIP else Control.LEFT_GRIP
        drawNode(canvas, 180f, 55f, trigger, small = true)
        drawNode(canvas, 180f, 202f, grip, small = true)
        val triggerValue = if (hand == Hand.RIGHT) rightTriggerValue else leftTriggerValue
        val gripValue = if (hand == Hand.RIGHT) rightGripValue else leftGripValue
        canvas.drawRoundRect(RectF(108f, 224f, 178f, 232f), 4f, 4f, ringPaint)
        triggerValue?.let { value ->
            canvas.drawRoundRect(RectF(108f, 224f, 108f + 70f * value, 232f), 4f, 4f, selectedPaint)
        }
        canvas.drawRoundRect(RectF(182f, 224f, 252f, 232f), 4f, 4f, ringPaint)
        gripValue?.let { value ->
            canvas.drawRoundRect(RectF(182f, 224f, 182f + 70f * value, 232f), 4f, 4f, selectedPaint)
        }
        canvas.drawText("TRIGGER", 143f, 220f, smallTextPaint)
        canvas.drawText("GRIP", 217f, 220f, smallTextPaint)
        canvas.drawText("${hand.title.uppercase()} TOUCH", 180f, 246f, smallTextPaint)
        canvas.restoreToCount(save)
    }

    private fun drawNode(canvas: Canvas, x: Float, y: Float, control: Control, small: Boolean = false) {
        val radius = if (small) 17f else 22f
        val chosen = selectedControl == control
        val pressed = control in pressedControls
        val paint = if (chosen || pressed) selectedPaint else nodePaint
        canvas.drawCircle(x, y, radius, paint)
        if (chosen) canvas.drawCircle(x, y, radius + 3f, outlinePaint)
        val output = profile?.let { RemappingEngine.outputFor(control, it, globallyEnabled) } ?: control
        canvas.drawText(control.label, x, y + 5f, textPaint)
        if (output != control) {
            canvas.drawText("→ ${output.label}", x, y + radius + 14f, smallTextPaint)
        }
        hitAreas += RectF(x - radius - 5f, y - radius - 5f, x + radius + 5f, y + radius + 5f) to control
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val scale = minOf(width / 360f, height / 250f)
        val offsetX = (width - 360f * scale) / 2f
        val offsetY = (height - 250f * scale) / 2f
        val x = (event.x - offsetX) / scale
        val y = (event.y - offsetY) / scale
        hitAreas.firstOrNull { it.first.contains(x, y) }?.second?.let {
            selectedControl = it
            onControlSelected?.invoke(it)
            invalidate()
        }
        return true
    }
}

package com.florapin.app.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.florapin.app.R
import kotlin.math.roundToInt

/** Même emprise de 64 dp sur chaque écran, avec un dessin normalisé sur 192 unités. */
private fun Context.pin(draw: Canvas.() -> Unit): Bitmap {
    val size = (64 * resources.displayMetrics.density).roundToInt()
    return createBitmap(size, size).apply {
        density = resources.displayMetrics.densityDpi
        Canvas(this).apply {
            scale(size / 192f, size / 192f)
            draw()
        }
    }
}

private fun Canvas.drawTip(paint: Paint, color: Int) {
    fun triangle(width: Float, y: Float) = Path().apply {
        moveTo(96f - width, 148f)
        lineTo(96f, y)
        lineTo(96f + width, 148f)
        close()
    }
    paint.color = Color.WHITE
    drawPath(triangle(22f, 192f), paint)
    paint.color = color
    drawPath(triangle(15f, 183f), paint)
}

internal fun clusterBadge(context: Context, count: Int, dark: Boolean): Bitmap = context.pin {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val (petals, heart, scale) = when {
        count >= 50 -> Triple("#E68493", "#652E48", 0.95f)
        count >= 10 -> Triple("#EDB537", "#803E54", 0.82f)
        else -> Triple(if (dark) "#95DCB1" else "#387853", "#195236", 0.70f)
    }
    // La pointe indique la coordonnée sous le cœur, même sur une carte dézoomée.
    if (count < 50) drawTip(paint, heart.toColorInt())
    scale(scale, scale, 96f, 96f)
    val color = petals.toColorInt()
    repeat(8) {
        paint.color = Color.WHITE
        drawOval(67f, 0f, 125f, 84f, paint)
        paint.color = color
        drawOval(72f, 5f, 120f, 79f, paint)
        rotate(45f, 96f, 96f)
    }
    paint.color = Color.WHITE
    drawCircle(96f, 96f, 55f, paint)
    paint.color = heart.toColorInt()
    drawCircle(96f, 96f, 50f, paint)
    paint.color = Color.WHITE
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    val label = if (count > 999) "999+" else count.toString()
    paint.textSize = 44f / scale
    paint.textSize *= minOf(1f, 84f / paint.measureText(label))
    drawText(label, 96f, 96f - (paint.ascent() + paint.descent()) / 2f, paint)
}

/** Icône neutre pour une photo encore en chargement ou indisponible hors ligne. */
internal fun pendingPhotoPin(context: Context): Bitmap = context.pin {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    drawTip(paint, Color.rgb(32, 99, 69))
    paint.color = Color.WHITE
    drawCircle(96f, 87f, 82f, paint)
    ContextCompat.getDrawable(context, R.drawable.ic_photo_botanical)?.apply {
        setBounds(39, 30, 153, 144)
        draw(this@pin)
    }
}

internal suspend fun loadPhotoPin(context: Context, model: Any?, count: Int): Bitmap? {
    if (model == null) return null
    val request = ImageRequest.Builder(context).data(model).size(192).allowHardware(false).build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    val bitmap = result.drawable.toBitmap()
    return context.pin {
        val green = Color.rgb(32, 99, 69)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        drawTip(paint, green)
        paint.color = Color.WHITE
        drawCircle(96f, 87f, 84f, paint)
        paint.color = green
        drawCircle(96f, 87f, 79f, paint)
        val scale = 146f / minOf(bitmap.width, bitmap.height)
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(96f - bitmap.width * scale / 2, 87f - bitmap.height * scale / 2)
            })
        }
        drawCircle(96f, 87f, 73f, paint)
        if (count == 1) return@pin
        paint.shader = null
        paint.color = Color.WHITE
        drawCircle(155f, 35f, 35f, paint)
        paint.color = green
        drawCircle(155f, 35f, 31f, paint)
        paint.color = Color.WHITE
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = if (count < 100) 32f else 24f
        drawText(if (count > 999) "999+" else count.toString(), 155f, 35f - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

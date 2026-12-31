package io.github.xc3qaq.opencodefold.port

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Icon

object NotifyStyle {
    const val ACCENT = 0xff4c6ef5.toInt()

    private var cachedIcon: Icon? = null

    @Synchronized
    fun icon(context: Context): Icon {
        cachedIcon?.let { return it }
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply {
            moveTo(24f, 26f)
            lineTo(48f, 48f)
            lineTo(24f, 70f)
        }
        canvas.drawPath(path, paint)
        canvas.drawLine(56f, 70f, 76f, 70f, paint)
        val created = Icon.createWithBitmap(bmp)
        cachedIcon = created
        return created
    }
}

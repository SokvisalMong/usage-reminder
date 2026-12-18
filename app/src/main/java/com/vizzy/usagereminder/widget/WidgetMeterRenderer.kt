package com.vizzy.usagereminder.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.core.graphics.createBitmap
import com.vizzy.usagereminder.R

/**
 * Draws the horizontal meter bar used by home-screen widgets. RemoteViews cannot draw arbitrary
 * progress fills, so the bar is rasterized into a small bitmap and pushed into an ImageView.
 * Results are cached by (percent, color) since widget updates usually repeat the same look.
 */
object WidgetMeterRenderer {
    private const val BAR_WIDTH_PX = 512
    private const val BAR_HEIGHT_PX = 32
    private const val CACHE_BYTES = 6 * 1024 * 1024

    private data class MeterKey(
        val progressPercent: Int,
        val hasValue: Boolean,
        val color: Int,
    )

    private val cache = object : LruCache<MeterKey, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: MeterKey, value: Bitmap): Int = value.byteCount
    }

    /**
     * @param shownPercent the percent represented by the bar fill (used or free depending on
     *   inverse mode); null draws an empty track only.
     */
    fun render(
        context: Context,
        shownPercent: Int?,
    ): Bitmap {
        val appContext = context.applicationContext
        val key = MeterKey(
            progressPercent = (shownPercent ?: 0).coerceIn(0, 100),
            hasValue = shownPercent != null,
            color = appContext.getColor(R.color.widget_accent),
        )
        synchronized(cache) { cache.get(key) }?.let { return it }

        val bitmap = draw(key)
        synchronized(cache) { cache.put(key, bitmap) }
        return bitmap
    }

    private fun draw(key: MeterKey): Bitmap {
        val width = BAR_WIDTH_PX.toFloat()
        val height = BAR_HEIGHT_PX.toFloat()
        val radius = height / 2f
        val bounds = RectF(0f, 0f, width, height)
        val bitmap = createBitmap(BAR_WIDTH_PX, BAR_HEIGHT_PX)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = TRACK_COLOR
        }

        canvas.drawRoundRect(bounds, radius, radius, paint)

        if (key.hasValue && key.progressPercent > 0) {
            paint.color = key.color
            val fillWidth = width * key.progressPercent / 100f
            canvas.save()
            canvas.clipRect(0f, 0f, fillWidth, height)
            canvas.drawRoundRect(bounds, radius, radius, paint)
            canvas.restore()
        }
        return bitmap
    }

    /** Matches `@color/widget_track`; duplicated here to avoid a Context lookup per draw. */
    private const val TRACK_COLOR = 0xFF2A3038.toInt()
}

package com.vizzy.usagereminder.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.core.graphics.createBitmap
import com.vizzy.usagereminder.R
import kotlin.math.roundToInt

/**
 * Draws the circular ring used by home-screen widgets. RemoteViews cannot draw arbitrary arcs,
 * so the ring is rasterized into a small bitmap and pushed into an ImageView. Results are cached
 * by (size, percent, color) since widget updates usually repeat the same look.
 */
object WidgetRingRenderer {
    private const val STROKE_RATIO = 0.10f
    private const val CACHE_BYTES = 6 * 1024 * 1024

    private data class RingKey(
        val sizePx: Int,
        val strokePx: Int,
        val progressPercent: Int,
        val hasValue: Boolean,
        val color: Int,
    )

    private val cache = object : LruCache<RingKey, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: RingKey, value: Bitmap): Int = value.byteCount
    }

    /**
     * @param ringDp outer diameter of the ring view, in dp (must match the layout).
     * @param shownPercent the percent represented by the ring fill (used or free depending on
     *   inverse mode); null draws an empty track only.
     */
    fun render(
        context: Context,
        ringDp: Int,
        shownPercent: Int?,
    ): Bitmap {
        val appContext = context.applicationContext
        val density = appContext.resources.displayMetrics.density
        val sizePx = (ringDp * density).roundToInt().coerceAtLeast(24)
        val strokePx = (ringDp * density * STROKE_RATIO).roundToInt().coerceAtLeast(4)
        val key = RingKey(
            sizePx = sizePx,
            strokePx = strokePx,
            progressPercent = (shownPercent ?: 0).coerceIn(0, 100),
            hasValue = shownPercent != null,
            color = appContext.getColor(R.color.widget_accent),
        )
        synchronized(cache) { cache.get(key) }?.let { return it }

        val bitmap = draw(key)
        synchronized(cache) { cache.put(key, bitmap) }
        return bitmap
    }

    private fun draw(key: RingKey): Bitmap {
        val size = key.sizePx.toFloat()
        val stroke = key.strokePx.toFloat()
        val bitmap = createBitmap(key.sizePx, key.sizePx)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = stroke
        }
        val inset = stroke / 2f
        val bounds = RectF(inset, inset, size - inset, size - inset)

        paint.color = TRACK_COLOR
        canvas.drawArc(bounds, 0f, 360f, false, paint)

        if (key.hasValue && key.progressPercent > 0) {
            paint.color = key.color
            val sweep = 360f * key.progressPercent / 100f
            canvas.drawArc(bounds, -90f, sweep, false, paint)
        }
        return bitmap
    }

    /** Matches `@color/widget_track`; duplicated here to avoid a Context lookup per draw. */
    private const val TRACK_COLOR = 0xFF2A3038.toInt()
}

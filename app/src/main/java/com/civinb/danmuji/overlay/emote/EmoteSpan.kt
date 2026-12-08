package com.civinb.danmuji.overlay.emote

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan

/**
 * Draws an emote image in place of its placeholder text, as tall as the text and vertically
 * centered on it. ImageSpan.ALIGN_CENTER needs API 29, so this is done by hand for minSdk 26.
 */
class EmoteSpan(private val bitmap: Bitmap) : ReplacementSpan() {

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val m = paint.fontMetricsInt
        if (fm != null) {
            // Keep the line height identical to plain text.
            fm.ascent = m.ascent
            fm.descent = m.descent
            fm.top = m.top
            fm.bottom = m.bottom
            fm.leading = m.leading
        }
        return widthFor(m.descent - m.ascent)
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val m = paint.fontMetricsInt
        val h = m.descent - m.ascent
        val w = widthFor(h)
        val centerY = y + (m.ascent + m.descent) / 2f
        dst.set(x, centerY - h / 2f, x + w, centerY + h / 2f)
        canvas.drawBitmap(bitmap, null, dst, bitmapPaint)
    }

    private fun widthFor(height: Int): Int =
        if (bitmap.height <= 0) height else (height.toLong() * bitmap.width / bitmap.height).toInt()
}

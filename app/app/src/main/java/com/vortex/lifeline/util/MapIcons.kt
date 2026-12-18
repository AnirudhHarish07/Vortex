package com.vortex.lifeline.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.vortex.lifeline.data.PlaceType

/**
 * Map markers drawn in code (no image files): a coloured disc with a white edge and a white symbol,
 * one distinct symbol per kind of place so they can be told apart at a glance.
 *
 *   hospital: bold H        medical (pharmacy, clinic): pill        fire & rescue: flame
 *   NGO: heart              shop: shopping cart              your box: house        you: blue dot
 */
object MapIcons {
    private val cache = HashMap<String, Bitmap>()

    fun bitmap(ctx: Context, type: PlaceType): Bitmap = cache.getOrPut(type.name) {
        val px = dp(ctx, 32f)
        draw(px, type.color) { c, s -> glyph(type, c, s) }
    }

    fun drawable(ctx: Context, type: PlaceType): Drawable = BitmapDrawable(ctx.resources, bitmap(ctx, type))

    fun box(ctx: Context): Drawable = BitmapDrawable(ctx.resources, cache.getOrPut("box") {
        draw(dp(ctx, 46f), 0xFF4527A0.toInt()) { c, s -> house(c, s) }
    })

    /** Your position: blue dot with a soft halo and white ring. */
    fun me(ctx: Context): Drawable = BitmapDrawable(ctx.resources, cache.getOrPut("me") {
        val s = dp(ctx, 44f)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x331976D2; c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(s / 2f, s / 2f, s * 0.26f, p)
        p.color = 0xFF1976D2.toInt(); c.drawCircle(s / 2f, s / 2f, s * 0.20f, p)
        bmp
    })

    private fun dp(ctx: Context, v: Float) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun draw(size: Int, color: Int, glyph: (Canvas, Float) -> Unit): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = size.toFloat()
        p.color = 0x33000000; c.drawCircle(s / 2f, s / 2f + s * 0.03f, s * 0.47f, p) // soft shadow
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(s / 2f, s / 2f, s * 0.46f, p)       // white edge
        p.color = color; c.drawCircle(s / 2f, s / 2f, s * 0.40f, p)
        glyph(c, s)
        return bmp
    }

    private fun white() = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }

    private fun glyph(type: PlaceType, c: Canvas, s: Float) {
        when (type) {
            PlaceType.HOSPITAL -> {
                val p = white().apply { typeface = Typeface.DEFAULT_BOLD; textSize = s * 0.56f; textAlign = Paint.Align.CENTER }
                c.drawText("H", s / 2f, s / 2f - (p.ascent() + p.descent()) / 2f, p)
            }
            PlaceType.MEDICAL -> { // a capsule tilted 45 degrees, left half solid, right half outlined
                c.save(); c.rotate(-45f, s / 2f, s / 2f)
                val w = s * 0.50f; val h = s * 0.24f
                val body = RectF(s / 2f - w / 2, s / 2f - h / 2, s / 2f + w / 2, s / 2f + h / 2)
                val p = white()
                c.drawRoundRect(body, h / 2, h / 2, p)
                val mid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = type.color; strokeWidth = s * 0.035f }
                c.drawLine(s / 2f, body.top, s / 2f, body.bottom, mid)
                val half = RectF(s / 2f + s * 0.02f, body.top + s * 0.035f, body.right - s * 0.035f, body.bottom - s * 0.035f)
                c.drawRoundRect(half, h / 2, h / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = type.color; alpha = 120 })
                c.restore()
            }
            PlaceType.FIRE -> {
                val flame = Path().apply {
                    moveTo(.50f * s, .16f * s)
                    cubicTo(.62f * s, .34f * s, .78f * s, .44f * s, .78f * s, .62f * s)
                    cubicTo(.78f * s, .79f * s, .65f * s, .86f * s, .50f * s, .86f * s)
                    cubicTo(.35f * s, .86f * s, .22f * s, .79f * s, .22f * s, .62f * s)
                    cubicTo(.22f * s, .47f * s, .40f * s, .40f * s, .50f * s, .16f * s)
                    close()
                }
                c.drawPath(flame, white())
                val core = Path().apply {
                    moveTo(.50f * s, .50f * s)
                    cubicTo(.57f * s, .60f * s, .64f * s, .64f * s, .64f * s, .72f * s)
                    cubicTo(.64f * s, .79f * s, .57f * s, .82f * s, .50f * s, .82f * s)
                    cubicTo(.43f * s, .82f * s, .36f * s, .79f * s, .36f * s, .72f * s)
                    cubicTo(.36f * s, .64f * s, .45f * s, .60f * s, .50f * s, .50f * s)
                    close()
                }
                c.drawPath(core, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = type.color })
            }
            PlaceType.NGO -> {
                val heart = Path().apply {
                    moveTo(.50f * s, .79f * s)
                    cubicTo(.16f * s, .58f * s, .13f * s, .31f * s, .32f * s, .28f * s)
                    cubicTo(.42f * s, .27f * s, .48f * s, .33f * s, .50f * s, .39f * s)
                    cubicTo(.52f * s, .33f * s, .58f * s, .27f * s, .68f * s, .28f * s)
                    cubicTo(.87f * s, .31f * s, .84f * s, .58f * s, .50f * s, .79f * s)
                    close()
                }
                c.drawPath(heart, white())
            }
            PlaceType.SHOP -> { // shopping cart
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = s * 0.065f
                    strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                }
                c.drawPath(Path().apply { moveTo(.20f * s, .27f * s); lineTo(.30f * s, .27f * s); lineTo(.39f * s, .62f * s); lineTo(.72f * s, .62f * s) }, line)
                val basket = Path().apply {
                    moveTo(.32f * s, .36f * s); lineTo(.80f * s, .36f * s); lineTo(.73f * s, .57f * s); lineTo(.37f * s, .57f * s); close()
                }
                c.drawPath(basket, white())
                c.drawCircle(.44f * s, .75f * s, s * 0.055f, white())
                c.drawCircle(.68f * s, .75f * s, s * 0.055f, white())
            }
        }
    }

    private fun house(c: Canvas, s: Float) {
        val roof = Path().apply {
            moveTo(.50f * s, .20f * s); lineTo(.80f * s, .48f * s); lineTo(.70f * s, .48f * s)
            lineTo(.70f * s, .76f * s); lineTo(.30f * s, .76f * s); lineTo(.30f * s, .48f * s); lineTo(.20f * s, .48f * s)
            close()
        }
        c.drawPath(roof, white())
        c.drawRect(RectF(.45f * s, .56f * s, .55f * s, .76f * s), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4527A0.toInt() })
    }
}

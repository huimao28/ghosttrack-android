package com.huimao.ghosttrack.data.username

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.huimao.ghosttrack.R
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class PosterArtifact(val bitmap: Bitmap, val file: File, val uri: android.net.Uri)

object UsernamePoster {
    private const val WIDTH = 1080
    private const val HEIGHT = 1440
    private const val MARGIN = 76f
    private val preferredSites = listOf(
        "GitHub", "Instagram", "Twitter", "X", "YouTube", "TikTok",
        "Reddit", "Telegram", "Discord", "LinkedIn", "GitLab", "Twitch",
    )

    fun safeFileName(username: String): String =
        username.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "report" }.take(48)

    fun create(context: Context, username: String, results: List<SiteResult>): PosterArtifact {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.rgb(9, 18, 25))
        paint.color = Color.rgb(18, 49, 69)
        canvas.drawCircle(740f, -40f, 430f, paint)

        card(canvas, paint, 56f, 54f, 1024f, 285f, 48f, Color.rgb(24, 48, 65))
        pill(canvas, paint, 88f, 84f, 350f, 136f, Color.rgb(47, 110, 127))
        text(canvas, paint, context.getString(R.string.poster_brand), 112f, 118f, 22f, Color.WHITE, true)
        text(canvas, paint, context.getString(R.string.poster_title), 88f, 214f, 48f, Color.WHITE, true)
        text(canvas, paint, context.getString(R.string.poster_subtitle), 88f, 263f, 24f, Color.rgb(167, 195, 207))

        card(canvas, paint, 56f, 321f, 1024f, 488f, 38f, Color.rgb(239, 246, 249))
        text(canvas, paint, context.getString(R.string.poster_target), 90f, 383f, 21f, Color.rgb(77, 96, 106))
        val targetDisplay = if (username.length > 24) "${username.take(23)}…" else username
        text(canvas, paint, targetDisplay, 90f, 452f, 52f, Color.rgb(15, 44, 57), true)
        val found = results.filter { it.status == CheckStatus.FOUND }
        pill(canvas, paint, 748f, 365f, 978f, 441f, Color.rgb(213, 238, 229))
        text(canvas, paint, context.getString(R.string.poster_found_count, found.size), 863f, 415f, 25f, Color.rgb(18, 101, 66), true, Paint.Align.CENTER)

        val missing = results.count { it.status == CheckStatus.NOT_FOUND }
        val unknown = results.count { it.status == CheckStatus.UNKNOWN }
        val skipped = results.count { it.status == CheckStatus.SKIPPED }
        stat(canvas, paint, 56f, context.getString(R.string.status_found), found.size, Color.rgb(70, 201, 128), true)
        stat(canvas, paint, 302f, context.getString(R.string.status_not_found), missing, Color.rgb(255, 117, 107), false)
        stat(canvas, paint, 548f, context.getString(R.string.status_unknown), unknown, Color.rgb(255, 202, 89), null)
        stat(canvas, paint, 794f, context.getString(R.string.status_skipped), skipped, Color.rgb(143, 164, 174), null)

        text(canvas, paint, context.getString(R.string.poster_common_hits), 60f, 760f, 32f, Color.WHITE, true)
        text(canvas, paint, context.getString(R.string.poster_priority_note), 1016f, 760f, 20f, Color.rgb(123, 155, 169), align = Paint.Align.RIGHT)
        val ordered = found.sortedBy { result ->
            preferredSites.indexOf(result.site.name).let { if (it < 0) Int.MAX_VALUE else it }
        }.take(8)
        ordered.forEachIndexed { index, result ->
            val column = index % 2
            val row = index / 2
            val left = 56f + column * 492f
            val top = 786f + row * 104f
            resultRow(canvas, paint, left, top, result.site.name, categoryName(context, result.site.category))
        }
        if (ordered.isEmpty()) {
            text(canvas, paint, context.getString(R.string.poster_no_hits), 60f, 840f, 28f, Color.rgb(143, 164, 174))
        }

        card(canvas, paint, 56f, 1240f, 1024f, 1386f, 36f, Color.rgb(29, 60, 76))
        text(canvas, paint, context.getString(R.string.poster_full_report, results.size), 88f, 1305f, 26f, Color.WHITE, true)
        text(canvas, paint, "CSV · JSON · ${context.getString(R.string.username_share)}", 88f, 1352f, 20f, Color.rgb(146, 190, 207))
        text(canvas, paint, "huimaotech.com", 992f, 1305f, 22f, Color.rgb(106, 211, 230), true, Paint.Align.RIGHT)
        val generated = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault()))
        text(canvas, paint, generated, 992f, 1352f, 17f, Color.rgb(117, 150, 163), align = Paint.Align.RIGHT)

        val directory = File(context.cacheDir, "posters").apply { mkdirs() }
        // 清理旧的缓存海报，仅保留最近几个，避免长期累积占用存储
        directory.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { it.delete() }
        val file = File(directory, "ghosttrack_${safeFileName(username)}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return PosterArtifact(bitmap, file, uri)
    }

    private fun resultRow(canvas: Canvas, paint: Paint, left: Float, top: Float, name: String, category: String) {
        card(canvas, paint, left, top, left + 468f, top + 82f, 24f, Color.rgb(18, 35, 46), Color.rgb(39, 65, 78))
        paint.color = Color.rgb(70, 201, 128)
        canvas.drawCircle(left + 40f, top + 41f, 22f, paint)
        paint.color = Color.rgb(7, 44, 29); paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f
        canvas.drawLine(left + 29f, top + 42f, left + 38f, top + 51f, paint)
        canvas.drawLine(left + 38f, top + 51f, left + 53f, top + 31f, paint)
        paint.style = Paint.Style.FILL
        text(canvas, paint, name.take(24), left + 80f, top + 36f, 25f, Color.WHITE, true)
        text(canvas, paint, category, left + 80f, top + 66f, 18f, Color.rgb(128, 157, 170))
    }

    private fun stat(canvas: Canvas, paint: Paint, x: Float, label: String, count: Int, color: Int, check: Boolean?) {
        card(canvas, paint, x, 526f, x + 228f, 676f, 30f, Color.rgb(20, 38, 49), Color.rgb(43, 69, 83))
        paint.color = color; canvas.drawCircle(x + 44f, 574f, 24f, paint)
        paint.color = Color.rgb(24, 39, 42); paint.strokeWidth = 5f; paint.style = Paint.Style.STROKE
        when (check) {
            true -> { canvas.drawLine(x + 32f, 574f, x + 42f, 584f, paint); canvas.drawLine(x + 42f, 584f, x + 58f, 562f, paint) }
            false -> { canvas.drawLine(x + 32f, 562f, x + 56f, 586f, paint); canvas.drawLine(x + 56f, 562f, x + 32f, 586f, paint) }
            null -> { paint.style = Paint.Style.FILL; text(canvas, paint, "?", x + 44f, 583f, 26f, Color.rgb(30, 42, 46), true, Paint.Align.CENTER) }
        }
        paint.style = Paint.Style.FILL
        text(canvas, paint, count.toString(), x + 84f, 585f, 40f, Color.WHITE, true)
        text(canvas, paint, label, x + 84f, 634f, 20f, Color.rgb(153, 180, 192))
    }

    private fun card(c: Canvas, p: Paint, l: Float, t: Float, r: Float, b: Float, radius: Float, fill: Int, stroke: Int? = null) {
        p.style = Paint.Style.FILL; p.color = fill; c.drawRoundRect(l, t, r, b, radius, radius, p)
        stroke?.let { p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = it; c.drawRoundRect(l, t, r, b, radius, radius, p); p.style = Paint.Style.FILL }
    }
    private fun pill(c: Canvas, p: Paint, l: Float, t: Float, r: Float, b: Float, fill: Int) = card(c, p, l, t, r, b, (b - t) / 2, fill)
    private fun text(c: Canvas, p: Paint, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) {
        p.color = color; p.textSize = size; p.textAlign = align; p.typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL); c.drawText(value, x, y, p)
    }
    private fun categoryName(context: Context, category: String): String = when (category) {
        "developer" -> context.getString(R.string.username_category_developer); "social" -> context.getString(R.string.username_category_social)
        "video" -> context.getString(R.string.username_category_video); "messaging" -> context.getString(R.string.username_category_messaging)
        "blogging" -> context.getString(R.string.username_category_blogging); "design" -> context.getString(R.string.username_category_design)
        "audio" -> context.getString(R.string.username_category_audio); "knowledge" -> context.getString(R.string.username_category_knowledge)
        "professional" -> context.getString(R.string.username_category_professional); "gaming" -> context.getString(R.string.username_category_gaming)
        else -> category
    }
}

package eu.dragowing.davyflix.wrapped

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// The ticket at the end of the recap, drawn like `wrappedCard.ts` on the
// website. It holds totals only: no profile name, no titles and no dates.

private const val INK = 0xFFF1F4F8.toInt()
private const val PAPER = 0xFF101820.toInt()
private const val BACKING = 0xFF05070D.toInt()
private const val SECONDARY = 0xFFBFC8D3.toInt()
private const val STOCK = 0xFF7BA4FF.toInt()
private const val BLUE = 0xFF0034FB.toInt()
private const val RED = 0xFFF50B4F.toInt()
private const val ORANGE = 0xFFFA7604.toInt()
private const val RULE = 0xFF394A60.toInt()

/** Portrait (1080 x 1350) for a phone, landscape (2000 x 1125) for a wide screen. */
internal fun renderWrappedCard(context: Context, report: WrappedReport, portrait: Boolean): Bitmap {
    val width = if (portrait) 1080f else 2000f
    val height = if (portrait) 1350f else 1125f
    val bitmap = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.createFromAsset(context.assets, WRAPPED_FONT_BOLD)
        textAlign = Paint.Align.CENTER
    }

    fun block(x: Float, y: Float, w: Float, h: Float, color: Int = INK, shader: Shader? = null) {
        paint.color = color
        paint.shader = shader
        canvas.drawRect(x, y, x + w, y + h, paint)
        paint.shader = null
    }

    fun dot(x: Float, y: Float, radius: Float) {
        paint.color = BACKING
        canvas.drawCircle(x, y, radius, paint)
    }

    /** Text around its middle, made smaller when it is wider than [w]. */
    fun write(value: String, x: Float, y: Float, w: Float, size: Float, color: Int = INK) {
        text.textSize = size
        val measured = text.measureText(value)
        if (measured > w) text.textSize = size * w / measured
        text.color = color
        canvas.drawText(value, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    // The stub runs down the side on a wide card and across the bottom on a tall one.
    val edge = if (portrait) 30f else 48f
    val body = if (portrait) width - 2 * edge else 1440f
    val seam = if (portrait) 1040f else edge + body
    val center = edge + body / 2
    block(0f, 0f, width, height, BACKING)
    canvas.clipPath(Path().apply { addRoundRect(RectF(edge, edge, width - edge, height - edge), 38f, 38f, Path.Direction.CW) })
    block(edge, edge, body, height - 2 * edge, PAPER)

    val mast = if (portrait) 100f else 138f
    val markSize = if (portrait) 88f else 102f
    val titleSize = if (portrait) 70f else 78f
    val mark = context.assets.open(WRAPPED_MARK).use(BitmapFactory::decodeStream)
    val gap = if (mark != null) markSize + 24 else 0f
    text.textSize = titleSize
    val titleWidth = min(body * 0.72f, text.measureText(WRAPPED_NAME))
    if (mark != null) {
        val x = center - (titleWidth + gap) / 2
        canvas.drawBitmap(mark, null, RectF(x, mast - markSize / 2, x + markSize, mast + markSize / 2), paint)
    }
    write(WRAPPED_NAME, center + gap / 2, mast, titleWidth, titleSize)
    block(
        edge, if (portrait) 153f else 198f, body, 4f,
        shader = LinearGradient(
            edge, 0f, edge + body, 0f,
            intArrayOf(PAPER, BLUE, RED, ORANGE, PAPER), floatArrayOf(0f, 0.25f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP,
        ),
    )
    write("Tijd die je hebt gekeken", center, if (portrait) 191f else 241f, body - 110, 42f, SECONDARY)
    write(
        durationText(report.watchSeconds), center,
        (if (portrait) 299f else 369f) + (if (report.estimated) 0 else 18),
        body - 100, (if (portrait) 132f else 184f) * (if (report.estimated) 0.78f else 1f),
    )
    if (report.estimated) write(WRAPPED_ESTIMATED, center, if (portrait) 390f else 489f, body - 132, 32f, SECONDARY)

    val stats = listOfNotNull(
        report.movies.toString() to "Films",
        report.episodes.toString() to "Afleveringen",
        report.activeDays.toString() to "Kijkdagen",
        report.longestStreak.takeIf { it > 0 }?.let { count(it, "dag", "dagen") to "Langste kijkreeks" },
    )
    val columns = if (portrait) 2 else stats.size
    val column = (body - 64) / columns
    stats.forEachIndexed { i, (value, label) ->
        val row = if (!portrait) 559f else if (i < 2) 450f else 580f
        val x = if (portrait && i == 2 && stats.size == 3) center else edge + 32 + column * (i % columns + 0.5f)
        if (i % columns > 0) block(x - column / 2, row - 32, 3f, if (portrait) 96f else 130f, 0xFF2A3745.toInt())
        write(value, x, row, column - 30, if (portrait) 62f else 84f)
        write(label, x, row + (if (portrait) 62 else 86), column - 24, if (portrait) 34f else 38f, SECONDARY)
    }

    // A film strip whose frames are the months.
    val top = if (portrait) 681f else 705f
    val bottom = if (portrait) seam else height - edge
    block(edge, top, body, bottom - top, 0xFF0B0E17.toInt())
    val holes = if (portrait) 24 else 34
    repeat(holes) { i ->
        val x = edge + body / holes * (i + 0.5f) - 10
        block(x, top + 14, 20f, 13f, RULE)
        block(x, bottom - 27, 20f, 13f, RULE)
    }
    val most = report.months.max()
    val style = watchingStyle(report)
    if (style != null) {
        write("Mijn kijkstijl: ${style.label}", center, top + 78, body - 110, 50f, STOCK)
    } else if (most > 0) {
        write(peakMonthText(report.months), center, top + 78, body - 110, 42f)
    }
    val baseline = bottom - 94
    val slot = (body - 104) / 12
    report.months.forEachIndexed { i, seconds ->
        val x = edge + 52 + (i + 0.5f) * slot
        val h = if (most > 0) max(6f, (seconds / most * (if (portrait) 152 else 162)).toFloat()) else 6f
        paint.color = if (seconds == 0.0) RULE else if (seconds == most) ORANGE else STOCK
        canvas.drawRoundRect(RectF(x - slot * 0.36f, baseline - h, x + slot * 0.36f, baseline), 7f, 7f, paint)
        write(shortMonth(i), x, baseline + 35, slot - 5, 32f, SECONDARY)
    }

    val stub = if (portrait) height - edge - seam else width - edge - seam
    val length = if (portrait) body else height - 2 * edge
    val stubX = if (portrait) edge else seam
    val stubY = if (portrait) seam else edge
    block(
        stubX, stubY, if (portrait) body else stub, if (portrait) stub else length,
        shader = LinearGradient(stubX, stubY, width - edge, height - edge, BLUE, 0xFF070B82.toInt(), Shader.TileMode.CLAMP),
    )
    val mid = seam + stub / 2
    paint.color = INK
    if (portrait) {
        canvas.drawPath(filmReel(edge + 161, mid, 106f), paint)
        write(report.year.toString(), center, mid, 421f, 156f)
    } else {
        canvas.drawPath(filmReel(mid, 305f, 168f), paint)
        write(report.year.toString(), mid, 615f, stub - 65, 155f)
    }
    // Decoration only: every ticket has the same stripes.
    for (x in 0 until 320 step 16) {
        val w = if (x % 48 == 0) 12f else 6f
        if (portrait) block(width - edge - 123 - x / 2f, mid - 76, w / 2, 152f) else block(mid - 160 + x, 803f, w, 156f)
    }
    fun punch(offset: Float, radius: Float) = if (portrait) dot(edge + offset, seam, radius) else dot(seam, edge + offset, radius)
    punch(0f, 38f)
    punch(length, 38f)
    for (i in 2 until 30) punch(length * i / 31, 7f)
    return bitmap
}

/** The spool with its six holes, as one even-odd shape. */
internal fun filmReel(cx: Float, cy: Float, radius: Float) = Path().apply {
    fillType = Path.FillType.EVEN_ODD
    addCircle(cx, cy, radius, Path.Direction.CW)
    addCircle(cx, cy, radius * 0.15f, Path.Direction.CW)
    repeat(6) {
        val angle = it / 3.0 * PI
        addCircle(cx + radius * 0.64f * cos(angle).toFloat(), cy + radius * 0.64f * sin(angle).toFloat(), radius * 0.25f, Path.Direction.CW)
    }
}

internal fun peakMonthText(months: List<Double>): String {
    val most = months.max()
    return "De drukste maand was ${monthName(months.indexOf(most))}, met ${durationText(most)} kijktijd."
}

private fun cardName(year: Int) = "davyflix-wrapped-$year.png"

/** Android 10 and newer let an app add its own picture without a permission. */
internal val canSaveWrappedCard: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

@RequiresApi(Build.VERSION_CODES.Q)
@Throws(IOException::class)
internal fun saveWrappedCard(context: Context, card: Bitmap, year: Int) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, cardName(year))
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DavyFlix")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No media store")
    try {
        val stream = resolver.openOutputStream(uri) ?: throw IOException("No output stream")
        if (!stream.use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }) throw IOException("PNG failed")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        // Leave no empty picture behind.
        resolver.delete(uri, null, null)
        throw e as? IOException ?: IOException(e)
    }
}

/** Writes the card for the share sheet and returns the intent that opens it. */
@Throws(IOException::class)
internal fun shareWrappedCard(context: Context, card: Bitmap, year: Int): Intent {
    val folder = File(context.cacheDir, "davyflix-wrapped").apply { mkdirs() }
    val file = File(folder, cardName(year))
    if (!file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }) throw IOException("PNG failed")
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.davyflix.updates", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The clip carries the read grant through the chooser.
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    return Intent.createChooser(send, "Afbeelding delen")
}

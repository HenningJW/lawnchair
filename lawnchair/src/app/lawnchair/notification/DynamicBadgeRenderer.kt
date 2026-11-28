package app.lawnchair.notification

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.util.SparseArray
import androidx.annotation.UiThread
import app.lawnchair.LawnchairApp
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.icons.DotRenderer
import com.android.launcher3.icons.ShadowGenerator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws a circle of notification images where [DotRenderer] draws its dot: one image, two
 * halves, a half and two quarters, or the newest image and the count for more than three.
 */
@UiThread
object DynamicBadgeRenderer {

    private const val DEFAULT_SIZE_PERCENTAGE = 0.5f

    // Fractions of the badge radius.
    private const val DIVIDER_PERCENTAGE = 0.08f
    private const val COUNT_CENTER_PERCENTAGE = 0.45f

    private const val MAX_COUNT = 99
    private const val MAX_IMAGES = 3

    private class Shadow(val bitmap: Bitmap, val radius: Float)

    private val shadows = SparseArray<Shadow>()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        .apply { color = Color.BLACK }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        .apply { textAlign = Paint.Align.LEFT }
    private val shaderMatrix = Matrix()
    private val textBounds = Rect()

    // One cached shader per image position, so redraws don't allocate.
    private val shaderImages = arrayOfNulls<Bitmap>(MAX_IMAGES)
    private val shaders = arrayOfNulls<BitmapShader>(MAX_IMAGES)

    /** [images] are newest first; [totalCount] may exceed [notificationCount]. */
    @JvmStatic
    fun draw(
        canvas: Canvas,
        dotRenderer: DotRenderer,
        params: DotRenderer.DrawParams,
        images: List<Bitmap>,
        notificationCount: Int,
        totalCount: Int,
    ) {
        if (images.isEmpty()) return
        val r = beginBadge(canvas, dotRenderer, params)
        val dotColor = dotRenderer.getDotColor(params)
        dividerPaint.color = dotColor
        dividerPaint.strokeWidth = r * DIVIDER_PERCENTAGE
        val notifications = max(notificationCount, 1)
        val allHaveImages = images.size >= notifications
        when {
            notifications == 1 -> {
                drawImage(canvas, 0, images[0], r, 0f, 360f, -r, -r, 2 * r)
            }

            notifications == 2 && allHaveImages -> {
                drawLeftHalf(canvas, images[0], r)
                drawImage(canvas, 1, images[1], r, 270f, 180f, -r / 2, -r, 2 * r)
                canvas.drawLine(0f, -r, 0f, r, dividerPaint)
            }

            notifications == 3 && allHaveImages -> {
                drawLeftHalf(canvas, images[0], r)
                drawImage(canvas, 1, images[1], r, 270f, 90f, 0f, -r, r)
                drawImage(canvas, 2, images[2], r, 0f, 90f, 0f, 0f, r)
                canvas.drawLine(0f, -r, 0f, r, dividerPaint)
                canvas.drawLine(0f, 0f, r, 0f, dividerPaint)
            }

            else -> {
                drawLeftHalf(canvas, images[0], r)
                drawCount(canvas, dotRenderer, dotColor, r, max(totalCount, notifications))
            }
        }

        canvas.restore()
    }

    /** The plain dot at the badge size, for notifications without an image. */
    @JvmStatic
    fun drawDot(
        canvas: Canvas,
        dotRenderer: DotRenderer,
        params: DotRenderer.DrawParams,
        count: Int,
    ) {
        val r = beginBadge(canvas, dotRenderer, params)
        val dotColor = dotRenderer.getDotColor(params)
        fillPaint.color = dotColor
        canvas.drawCircle(0f, 0f, r, fillPaint)
        if (dotRenderer.isDisplayCount && count > 0) {
            drawText(canvas, dotRenderer, dotColor, min(count, MAX_COUNT).toString(), 0f, r * 1.1f)
        }
        canvas.restore()
    }

    /** Moves the origin to the badge center and draws the shadow; the caller restores. */
    private fun beginBadge(
        canvas: Canvas,
        dotRenderer: DotRenderer,
        params: DotRenderer.DrawParams,
    ): Float {
        val iconBounds = params.iconBounds
        val size = max(1, (iconBounds.width() * sizePercentage()).roundToInt())
        val shadow = shadowFor(size)
        val halfShadow = shadow.bitmap.height * 0.5f

        val position = if (params.leftAlign) dotRenderer.leftDotPosition else dotRenderer.rightDotPosition
        val centerX = iconBounds.left + iconBounds.width() * position[0]
        val centerY = iconBounds.top + iconBounds.height() * position[1]

        // Stay inside the clip bounds, as DotRenderer does.
        val clip = canvas.clipBounds
        val offsetX = if (params.leftAlign) {
            max(0f, clip.left - (centerX - halfShadow))
        } else {
            min(0f, clip.right - (centerX + halfShadow))
        }
        val offsetY = max(0f, clip.top - (centerY - halfShadow))

        canvas.save()
        canvas.translate(centerX + offsetX, centerY + offsetY)
        canvas.scale(params.scale, params.scale)
        canvas.drawBitmap(shadow.bitmap, -halfShadow, -halfShadow, shadowPaint)
        return shadow.radius
    }

    private fun sizePercentage(): Float = runCatching {
        PreferenceManager2.getInstance(LawnchairApp.instance).dynamicNotificationBadgeSize.firstCached()
    }.getOrDefault(DEFAULT_SIZE_PERCENTAGE)

    private fun drawLeftHalf(canvas: Canvas, image: Bitmap, r: Float) {
        drawImage(canvas, 0, image, r, 90f, 180f, -1.5f * r, -r, 2 * r)
    }

    /** Draws [image] center-cropped into the square at ([left], [top]), clipped to a wedge. */
    private fun drawImage(
        canvas: Canvas,
        slot: Int,
        image: Bitmap,
        r: Float,
        startAngle: Float,
        sweep: Float,
        left: Float,
        top: Float,
        squareSize: Float,
    ) {
        val shader = shaderFor(slot, image)
        val scale = squareSize / min(image.width, image.height)
        shaderMatrix.setScale(scale, scale)
        shaderMatrix.postTranslate(
            left - (image.width * scale - squareSize) / 2,
            top - (image.height * scale - squareSize) / 2,
        )
        shader.setLocalMatrix(shaderMatrix)
        imagePaint.shader = shader
        if (sweep >= 360f) {
            canvas.drawCircle(0f, 0f, r, imagePaint)
        } else {
            canvas.drawArc(-r, -r, r, r, startAngle, sweep, true, imagePaint)
        }
    }

    private fun drawCount(
        canvas: Canvas,
        dotRenderer: DotRenderer,
        dotColor: Int,
        r: Float,
        count: Int,
    ) {
        fillPaint.color = dotColor
        canvas.drawArc(-r, -r, r, r, 270f, 180f, true, fillPaint)
        drawText(canvas, dotRenderer, dotColor, min(count, MAX_COUNT).toString(), r * COUNT_CENTER_PERCENTAGE, r * 0.95f)
    }

    private fun drawText(
        canvas: Canvas,
        dotRenderer: DotRenderer,
        dotColor: Int,
        text: String,
        centerX: Float,
        maxTextSize: Float,
    ) {
        textPaint.color = dotRenderer.getCounterColor(dotColor)
        textPaint.typeface = dotRenderer.counterTypeface
        textPaint.textSize = maxTextSize * (if (text.length > 1) 0.8f else 1f)
        textPaint.getTextBounds(text, 0, text.length, textBounds)
        canvas.drawText(
            text,
            centerX - textBounds.width() / 2f - textBounds.left,
            textBounds.height() / 2f - textBounds.bottom,
            textPaint,
        )
    }

    private fun shadowFor(size: Int): Shadow = shadows.get(size) ?: run {
        val builder = ShadowGenerator.Builder(Color.TRANSPARENT)
        builder.ambientShadowAlpha = 88
        val bitmap = builder.setupBlurForSize(size).createPill(size, size)
        Shadow(bitmap, builder.radius).also { shadows.put(size, it) }
    }

    private fun shaderFor(slot: Int, image: Bitmap): BitmapShader {
        val cached = shaders[slot]
        if (cached != null && shaderImages[slot] === image) return cached
        return BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
            shaders[slot] = it
            shaderImages[slot] = image
        }
    }
}

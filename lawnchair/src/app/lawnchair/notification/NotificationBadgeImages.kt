package app.lawnchair.notification

import android.app.Notification
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import android.util.LruCache
import androidx.annotation.WorkerThread
import androidx.core.app.NotificationCompat
import app.lawnchair.LawnchairApp
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Images for dynamic notification badges. [prefetch] loads them on the worker thread; [get]
 * only reads the cache, so it's safe on any thread.
 */
object NotificationBadgeImages {

    private const val TAG = "NotificationBadgeImages"

    private const val IMAGE_SIZE_PX = 144

    private const val MAX_ENTRIES = 64

    private class Entry(val postTime: Long, val bitmap: Bitmap?)

    private val cache = LruCache<String, Entry>(MAX_ENTRIES)

    @JvmStatic
    fun isEnabled(): Boolean = runCatching {
        PreferenceManager2.getInstance(LawnchairApp.instance).dynamicNotificationBadges.firstCached()
    }.getOrDefault(false)

    @JvmStatic
    fun get(sbn: StatusBarNotification): Bitmap? {
        if (!isEnabled()) return null
        val entry = cache.get(sbn.key) ?: return null
        return if (entry.postTime == sbn.postTime) entry.bitmap else null
    }

    @JvmStatic
    @WorkerThread
    fun prefetch(context: Context, sbn: StatusBarNotification) {
        if (!isEnabled()) return
        val entry = cache.get(sbn.key)
        if (entry != null && entry.postTime == sbn.postTime) return
        cache.put(sbn.key, Entry(sbn.postTime, extract(context, sbn)))
    }

    @JvmStatic
    fun remove(key: String) {
        cache.remove(key)
    }

    @JvmStatic
    fun clear() {
        cache.evictAll()
    }

    @WorkerThread
    private fun extract(context: Context, sbn: StatusBarNotification): Bitmap? {
        val notification = sbn.notification
        // Don't show senders of hidden notifications on the home screen.
        if (notification.visibility == Notification.VISIBILITY_SECRET) return null
        val drawable = senderPhoto(context, notification)
            ?: conversationShortcutIcon(context, sbn)
            ?: largeIcon(context, notification)
            ?: return null
        return runCatching { drawable.toSquareBitmap(IMAGE_SIZE_PX) }
            .onFailure { Log.w(TAG, "Couldn't draw badge image for ${sbn.packageName}", it) }
            .getOrNull()
    }

    private fun senderPhoto(context: Context, notification: Notification): Drawable? {
        val style = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull() ?: return null
        // Messages without a person are the user's own replies.
        val icon = style.messages.asReversed()
            .firstNotNullOfOrNull { it.person?.icon }
            ?: return null
        return safeLoad("sender photo") { icon.loadDrawable(context) }
    }

    private fun conversationShortcutIcon(context: Context, sbn: StatusBarNotification): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val shortcutId = sbn.notification.shortcutId ?: return null
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return null
        return safeLoad("conversation shortcut icon") {
            if (!launcherApps.hasShortcutHostPermission()) return@safeLoad null
            val query = LauncherApps.ShortcutQuery()
                .setPackage(sbn.packageName)
                .setShortcutIds(listOf(shortcutId))
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED,
                )
            val shortcut = launcherApps.getShortcuts(query, sbn.user)?.firstOrNull()
                ?: return@safeLoad null
            launcherApps.getShortcutIconDrawable(shortcut, context.resources.displayMetrics.densityDpi)
        }
    }

    /** Skipped for pictures and album art. */
    private fun largeIcon(context: Context, notification: Notification): Drawable? {
        val extras = notification.extras
        if (extras.containsKey(Notification.EXTRA_PICTURE) ||
            extras.containsKey(Notification.EXTRA_PICTURE_ICON) ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        ) {
            return null
        }
        val icon = notification.getLargeIcon() ?: return null
        return safeLoad("large icon") { icon.loadDrawable(context) }
    }

    // Other apps' URIs may not be readable by the launcher.
    private inline fun safeLoad(what: String, load: () -> Drawable?): Drawable? = try {
        load()
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't load $what", e)
        null
    }

    private fun Drawable.toSquareBitmap(size: Int): Bitmap? {
        // A software canvas can't draw hardware bitmaps.
        val source = (this as? BitmapDrawable)?.let { drawable ->
            val bitmap = drawable.bitmap ?: return null
            if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            } else {
                bitmap
            }
        }
        var width = source?.width ?: intrinsicWidth
        var height = source?.height ?: intrinsicHeight
        if (width <= 0 || height <= 0) {
            width = size
            height = size
        }
        val scale = max(size.toFloat() / width, size.toFloat() / height)
        val scaledWidth = (width * scale).roundToInt()
        val scaledHeight = (height * scale).roundToInt()
        val left = (size - scaledWidth) / 2
        val top = (size - scaledHeight) / 2

        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (source != null) {
            val dest = Rect(left, top, left + scaledWidth, top + scaledHeight)
            canvas.drawBitmap(source, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val oldBounds = copyBounds()
            setBounds(left, top, left + scaledWidth, top + scaledHeight)
            draw(canvas)
            bounds = oldBounds
        }
        return result
    }
}

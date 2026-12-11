package app.lawnchair.search.algorithms.engine.provider.actions

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.core.content.ContextCompat
import app.lawnchair.search.algorithms.engine.provider.apps.SearchText
import app.lawnchair.util.isDefaultLauncher
import com.android.launcher3.pm.UserCache
import com.android.launcher3.shortcuts.ShortcutRequest
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** One published app shortcut, with its labels already normalized for matching. */
data class AppActionEntry(
    val shortcut: ShortcutInfo,
    val shortLabel: String,
    val longLabel: String?,
    val shortNorm: String,
    val longNorm: String?,
)

/**
 * Cached list of every app's published shortcuts ("app actions"). [getEntries] never blocks:
 * a stale list is rebuilt in the background and the listeners are notified.
 */
object AppActionIndex {

    private const val TAG = "AppActionIndex"

    private val lock = Any()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val listeners = CopyOnWriteArrayList<WeakReference<() -> Unit>>()

    @Volatile
    private var entries: List<AppActionEntry> = emptyList()

    @Volatile
    private var dirty = true
    private var building = false
    private var registered = false

    /** Safe from any thread; starts a background rebuild if the cache is stale. */
    fun getEntries(context: Context): List<AppActionEntry> {
        ensureRegistered(context.applicationContext)
        if (dirty) rebuildAsync(context.applicationContext)
        return entries
    }

    /** Starts building the index early, e.g. when the drawer search is set up. */
    fun prewarm(context: Context) {
        getEntries(context)
    }

    /** Runs [listener] on a background thread after each rebuild; it is held weakly. */
    fun addOnUpdatedListener(listener: () -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(WeakReference(listener))
    }

    fun removeOnUpdatedListener(listener: () -> Unit) {
        listeners.removeAll { it.get() == null || it.get() === listener }
    }

    fun invalidate() {
        dirty = true
    }

    private fun rebuildAsync(context: Context) {
        synchronized(lock) {
            if (building) return
            building = true
            dirty = false
        }
        scope.launch {
            val result = try {
                load(context)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load app actions", e)
                null
            }
            synchronized(lock) {
                building = false
                // Try again on the next search rather than keeping an empty list for good.
                if (result == null) dirty = true
            }
            if (result != null) {
                entries = result
                listeners.forEach { it.get()?.invoke() }
            }
        }
    }

    /** Returns null when shortcuts can't be read right now (Lawnchair is not the home app). */
    private fun load(context: Context): List<AppActionEntry>? {
        // Only the default launcher may read other apps' shortcuts.
        if (!context.isDefaultLauncher()) return null

        val userManager = context.getSystemService(UserManager::class.java)
        return UserCache.INSTANCE.get(context).userProfiles
            .filter { user -> isProfileUsable(userManager, user) }
            .flatMap { user ->
                // No package set: the system returns the shortcuts of every package.
                ShortcutRequest(context, user).query(ShortcutRequest.PUBLISHED)
            }
            .filter { it.isEnabled }
            .mapNotNull { it.toEntry() }
    }

    private fun isProfileUsable(userManager: UserManager?, user: UserHandle): Boolean {
        if (userManager == null) return true
        return userManager.isUserUnlocked(user) && !userManager.isQuietModeEnabled(user)
    }

    private fun ShortcutInfo.toEntry(): AppActionEntry? {
        val short = shortLabel?.toString()?.takeIf { it.isNotBlank() }
            ?: longLabel?.toString()?.takeIf { it.isNotBlank() }
            ?: return null
        val long = longLabel?.toString()?.takeIf { it.isNotBlank() && it != short }
        return AppActionEntry(
            shortcut = this,
            shortLabel = short,
            longLabel = long,
            shortNorm = SearchText.normalize(short),
            longNorm = long?.let(SearchText::normalize),
        )
    }

    private fun ensureRegistered(context: Context) {
        synchronized(lock) {
            if (registered) return
            registered = true
        }
        val handler = Handler(Looper.getMainLooper())

        context.getSystemService(LauncherApps::class.java)?.registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageRemoved(packageName: String?, user: UserHandle?) = invalidate()
                override fun onPackageAdded(packageName: String?, user: UserHandle?) = invalidate()
                override fun onPackageChanged(packageName: String?, user: UserHandle?) = invalidate()
                override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = invalidate()
                override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = invalidate()
                override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) = invalidate()
            },
            handler,
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_LOCALE_CHANGED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            addAction(Intent.ACTION_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_USER_UNLOCKED)
        }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = invalidate()
            },
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}

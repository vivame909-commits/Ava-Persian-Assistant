package ir.ava

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * گفتگو با برنامهٔ موسیقی از راه MediaBrowser اندروید.
 * هر برنامه‌ای اجازه نمی‌دهد؛ در آن صورت نتیجه null است. فقط از رشتهٔ اصلی صدا زده شود.
 */
class MusicLibrary(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var browser: MediaBrowser? = null
    private var controller: MediaController? = null
    private var pack = ""

    private fun connect(target: String, done: (Boolean) -> Unit) {
        if (target == pack && browser?.isConnected == true) return done(true)
        close()
        val service = context.packageManager.queryIntentServices(
            Intent("android.media.browse.MediaBrowserService").setPackage(target), 0
        ).firstOrNull()?.serviceInfo ?: return done(false)
        var answered = false
        fun answer(ok: Boolean) {
            if (answered) return
            answered = true
            done(ok)
        }
        try {
        browser = MediaBrowser(context, ComponentName(service.packageName, service.name),
            object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    val connected = browser ?: return answer(false)
                    pack = target
                    controller = MediaController(context, connected.sessionToken)
                    answer(true)
                }

                override fun onConnectionFailed() = answer(false)
            }, null).also { it.connect() }
        } catch (e: RuntimeException) {
            answer(false)
        }
        handler.postDelayed({ answer(false) }, 5000)
    }

    private fun children(id: String, done: (List<MediaBrowser.MediaItem>) -> Unit) {
        val current = browser ?: return done(emptyList())
        var answered = false
        fun answer(list: List<MediaBrowser.MediaItem>) {
            if (answered) return
            answered = true
            current.unsubscribe(id)
            done(list)
        }
        current.subscribe(id, object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(
                parentId: String, list: MutableList<MediaBrowser.MediaItem>
            ) = answer(list)

            override fun onError(parentId: String) = answer(emptyList())
        })
        handler.postDelayed({ answer(emptyList()) }, 4000)
    }

    /** پلی‌لیست‌ها به صورت (نام، شناسه). null یعنی برنامه اجازه نداد. */
    fun playlists(target: String, done: (List<Pair<String, String>>?) -> Unit) {
        connect(target) { ok ->
            val root = browser?.takeIf { ok }?.root
            if (root == null) return@connect done(null)
            children(root) { top ->
                fun pairs(list: List<MediaBrowser.MediaItem>) = list.mapNotNull { item ->
                    val id = item.mediaId ?: return@mapNotNull null
                    (item.description.title?.toString() ?: return@mapNotNull null) to id
                }
                val folder = top.firstOrNull { item ->
                    val title = item.description.title?.toString().orEmpty().lowercase()
                    item.isBrowsable && listOf("playlist", "پلی", "فهرست").any { it in title }
                }
                if (folder?.mediaId == null) done(pairs(top))
                else children(folder.mediaId!!) { done(pairs(it)) }
            }
        }
    }

    fun playItem(id: String) {
        controller?.transportControls?.playFromMediaId(id, null)
    }

    fun play(target: String) {
        connect(target) { if (it) controller?.transportControls?.play() }
    }

    /** آهنگ را جلو یا عقب می‌برد. اگر دسترسی نباشد false برمی‌گرداند. */
    fun seek(seconds: Int): Boolean {
        val state = controller?.playbackState ?: return false
        if (state.state != PlaybackState.STATE_PLAYING &&
            state.state != PlaybackState.STATE_PAUSED) return false
        var position = state.position
        if (state.state == PlaybackState.STATE_PLAYING) {
            position += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) *
                state.playbackSpeed).toLong()
        }
        controller?.transportControls?.seekTo(maxOf(0L, position + seconds * 1000L))
        return true
    }

    fun close() {
        browser?.disconnect()
        browser = null
        controller = null
        pack = ""
    }
}

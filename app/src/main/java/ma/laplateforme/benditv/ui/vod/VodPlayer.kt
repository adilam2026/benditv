package ma.laplateforme.benditv.ui.vod

import android.app.Activity
import android.content.Intent
import ma.laplateforme.benditv.ZapApp
import ma.laplateforme.benditv.data.db.ProgressEntity
import ma.laplateforme.benditv.data.db.SourceEntity
import ma.laplateforme.benditv.data.prefs.UserPrefs

/**
 * Demande de lecture d'un film, d'épisodes enchaînés ou d'une chaîne en direct (lecteur VLC).
 * Les références de flux restent chiffrées ou opaques ; l'URL n'est résolue que dans le lecteur.
 */
object VodPlayer {
    data class Item(val key: String, val ref: String, val title: String, val subtitle: String?)

    const val EXTRA_SOURCE = "source_id"
    const val EXTRA_KEYS = "keys"
    const val EXTRA_REFS = "refs"
    const val EXTRA_TITLES = "titles"
    const val EXTRA_SUBTITLES = "subtitles"
    const val EXTRA_INDEX = "index"
    const val EXTRA_POSITION = "position"
    const val EXTRA_POSTER = "poster"
    const val EXTRA_SERIES = "series_key"
    const val EXTRA_LIVE = "live"
    const val EXTRA_UA = "user_agent"
    const val EXTRA_REFERRER = "referrer"

    fun intent(
        activity: Activity, cls: Class<out Activity>, sourceId: Long, items: List<Item>, index: Int,
        positionMs: Long, poster: String?, seriesKey: String?, live: Boolean = false, ua: String? = null, referrer: String? = null,
    ): Intent = Intent(activity, cls)
        .putExtra(EXTRA_SOURCE, sourceId)
        .putStringArrayListExtra(EXTRA_KEYS, ArrayList(items.map { it.key }))
        .putStringArrayListExtra(EXTRA_REFS, ArrayList(items.map { it.ref }))
        .putStringArrayListExtra(EXTRA_TITLES, ArrayList(items.map { it.title }))
        .putStringArrayListExtra(EXTRA_SUBTITLES, ArrayList(items.map { it.subtitle ?: "" }))
        .putExtra(EXTRA_INDEX, index)
        .putExtra(EXTRA_POSITION, positionMs)
        .putExtra(EXTRA_POSTER, poster)
        .putExtra(EXTRA_SERIES, seriesKey)
        .putExtra(EXTRA_LIVE, live)
        .putExtra(EXTRA_UA, ua)
        .putExtra(EXTRA_REFERRER, referrer)

    /** Ouvre le lecteur choisi dans les réglages (ExoPlayer par défaut, VLC en secours ou forcé). */
    fun start(
        activity: Activity, sourceId: Long, items: List<Item>, index: Int, positionMs: Long,
        poster: String?, seriesKey: String?,
    ) {
        val vlc = ZapApp.get(activity).user.engine == UserPrefs.Engine.VLC
        val cls = if (vlc) VlcPlayerActivity::class.java else VodPlayerActivity::class.java
        activity.startActivity(intent(activity, cls, sourceId, items, index, positionMs, poster, seriesKey))
    }

    fun resume(activity: Activity, src: SourceEntity, p: ProgressEntity) =
        start(activity, src.id, listOf(Item(p.itemKey, p.streamEnc, p.title, p.subtitle)), 0, p.positionMs, p.poster, p.seriesKey)

    /** Lecture d'une chaîne en direct avec VLC (bouton du lecteur principal en cas d'échec). */
    fun liveWithVlc(activity: Activity, sourceId: Long, key: String, ref: String, name: String, ua: String?, referrer: String?) {
        activity.startActivity(
            intent(activity, VlcPlayerActivity::class.java, sourceId, listOf(Item(key, ref, name, "Direct")), 0, 0, null, null, true, ua, referrer)
        )
    }

    fun format(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}

/** Lecture commune aux deux lecteurs : file d'éléments et sauvegarde de la reprise. */
class PlayQueue(intent: Intent) {
    val sourceId = intent.getLongExtra(VodPlayer.EXTRA_SOURCE, 0)
    private val keys = intent.getStringArrayListExtra(VodPlayer.EXTRA_KEYS) ?: arrayListOf()
    private val refs = intent.getStringArrayListExtra(VodPlayer.EXTRA_REFS) ?: arrayListOf()
    private val titles = intent.getStringArrayListExtra(VodPlayer.EXTRA_TITLES) ?: arrayListOf()
    private val subtitles = intent.getStringArrayListExtra(VodPlayer.EXTRA_SUBTITLES) ?: arrayListOf()
    var index = intent.getIntExtra(VodPlayer.EXTRA_INDEX, 0)
    var startPosition = intent.getLongExtra(VodPlayer.EXTRA_POSITION, 0)
    val poster: String? = intent.getStringExtra(VodPlayer.EXTRA_POSTER)
    val seriesKey: String? = intent.getStringExtra(VodPlayer.EXTRA_SERIES)
    val live = intent.getBooleanExtra(VodPlayer.EXTRA_LIVE, false)
    val userAgent: String? = intent.getStringExtra(VodPlayer.EXTRA_UA)
    val referrer: String? = intent.getStringExtra(VodPlayer.EXTRA_REFERRER)

    val size get() = refs.size
    val current: VodPlayer.Item?
        get() = refs.getOrNull(index)?.let {
            VodPlayer.Item(keys.getOrElse(index) { "" }, it, titles.getOrElse(index) { "" }, subtitles.getOrNull(index)?.ifEmpty { null })
        }
    val hasNext get() = index + 1 < refs.size

    fun items(): List<VodPlayer.Item> = refs.indices.map {
        VodPlayer.Item(keys.getOrElse(it) { "" }, refs[it], titles.getOrElse(it) { "" }, subtitles.getOrNull(it)?.ifEmpty { null })
    }
}

package ma.laplateforme.benditv

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
import ma.laplateforme.benditv.security.PlaylistLock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Test de mise à jour, lancé en deux temps sur émulateur :
 * seed() sur la version N, puis verify() après « adb install -r » de la version N+1.
 * Données fictives uniquement (playlist locale, aucun identifiant réel).
 */
@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun seed() = runBlocking {
        delay(1500) // création du profil principal au démarrage
        val f = File(app.filesDir, "playlist-test.m3u")
        f.writeText(
            "#EXTM3U\n" +
                "#EXTINF:-1 group-title=\"Maroc\",Chaine Test 1\nhttp://127.0.0.1/1.ts\n" +
                "#EXTINF:-1 group-title=\"Sport\",Chaine Test 2\nhttp://127.0.0.1/2.ts\n" +
                "#EXTINF:-1 group-title=\"Films\",Film Test (2024)\nhttp://127.0.0.1/movie/film.mp4\n"
        )
        val id = app.catalog.addSource(SourceForm(NAME, SourceType.M3U_FILE, Uri.fromFile(f).toString()))
        val r = app.catalog.refresh(id)
        assertTrue(r.message, r.ok)
        app.prefs.setActiveSource(id)
        val src = app.catalog.source(id)!!
        val ch = app.catalog.rows(src, ChannelFilter.ALL).first { it.name == "Chaine Test 2" }
        assertTrue(app.catalog.toggleFavorite(id, ch.channelKey))
        app.vod.saveProgress(src, KEY, "Film Test", null, null, null, "http://127.0.0.1/movie/film.mp4", POS, 5_400_000)
        println("BENDITV seed ok: source=$id favori=${ch.name} reprise=$POS")
    }

    @Test
    fun verify() = runBlocking {
        delay(1500)
        val src = app.catalog.allSources().single { it.name == NAME }
        assertEquals(src.id, app.prefs.current().activeSourceId)
        assertTrue(src.channelCount >= 2)
        assertEquals(listOf("Chaine Test 2"), app.catalog.rows(src, ChannelFilter.FAVORITES).map { it.name })
        val p = app.vod.progressOf(src, KEY)
        assertNotNull(p)
        assertEquals(POS, p!!.positionMs)
        // L'adresse chiffrée par le Keystore Android reste lisible après la mise à jour.
        assertTrue(app.catalog.formOf(src.id)!!.url.endsWith("playlist-test.m3u"))
        println("BENDITV verify ok: playlist, favori et reprise conservés")
    }

    /**
     * Version privée après reprise des données de la version Google Play : même playlist, favori, reprise et
     * adresse chiffrée lisible ; la playlist active est celle qui l'était dans la version Google Play.
     */
    @Test
    fun verifyTransferred() = runBlocking {
        delay(1500)
        val sources = app.catalog.allSources()
        val src = sources.single { it.name == NAME }
        assertTrue("playlist active reprise", sources.any { it.id == app.prefs.current().activeSourceId })
        assertTrue(src.channelCount >= 2)
        assertEquals(listOf("Chaine Test 2"), app.catalog.rows(src, ChannelFilter.FAVORITES).map { it.name })
        assertEquals(POS, app.vod.progressOf(src, KEY)!!.positionMs)
        assertTrue(app.catalog.formOf(src.id)!!.url.endsWith("playlist-test.m3u"))
        println("BENDITV transfert ok: ${sources.size} playlists, favori, reprise et adresse chiffrée repris")
    }

    /** 2.1.1 : on protège la playlist conservée par un PIN, puis 5 PIN faux déclenchent l'attente de 30 s. */
    @Test
    fun privateAfterUpdate() = runBlocking {
        delay(1500)
        val src = app.catalog.allSources().single { it.name == NAME }
        assertFalse(src.privateAccess)
        val secret = PlaylistLock.newSecret(PIN)
        app.catalog.setPrivate(src.id, true, secret.hash, secret.salt)
        val locked = app.catalog.source(src.id)!!
        assertTrue(locked.privateAccess)
        repeat(4) { assertTrue(PlaylistLock.check(app, locked, "1111") is PlaylistLock.Result.Wrong) }
        val fifth = PlaylistLock.check(app, locked, "1111")
        assertTrue(fifth is PlaylistLock.Result.Wrong && fifth.waitMs == 30_000L)
        assertTrue(PlaylistLock.check(app, locked, PIN) is PlaylistLock.Result.Locked)
        println("BENDITV prive ok: PIN enregistre, attente de 30 s apres 5 PIN faux")
    }

    /** Après redémarrage : toujours privée, attente conservée, lecture sans PIN, bon PIN accepté après l'attente. */
    @Test
    fun privateAfterRestart() = runBlocking {
        delay(1500)
        val src = app.catalog.allSources().single { it.name == NAME }
        assertTrue(src.privateAccess)
        val left = PlaylistLock.remainingMs(app, src)
        assertTrue("attente conservee ($left ms)", left in 1..30_000)
        assertTrue(PlaylistLock.check(app, src, PIN) is PlaylistLock.Result.Locked)
        // Regarder ne demande pas de PIN : favoris et reprise restent accessibles.
        assertEquals(listOf("Chaine Test 2"), app.catalog.rows(src, ChannelFilter.FAVORITES).map { it.name })
        assertEquals(POS, app.vod.progressOf(src, KEY)!!.positionMs)
        val later = System.currentTimeMillis() + 31_000
        assertTrue(PlaylistLock.check(app, src, "9999", later) is PlaylistLock.Result.Wrong)
        val evenLater = later + 61_000
        assertTrue(PlaylistLock.check(app, src, PIN, evenLater) is PlaylistLock.Result.Ok)
        assertEquals(0, PlaylistLock.failures(app, src))
        println("BENDITV redemarrage ok: playlist privee, attente conservee, lecture sans PIN, PIN correct accepte apres l'attente")
    }

    companion object {
        const val PIN = "2580"

        const val NAME = "Playlist test"
        const val KEY = "test:film-1"
        const val POS = 754_000L
    }
}

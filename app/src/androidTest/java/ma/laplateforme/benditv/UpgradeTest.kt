package ma.laplateforme.benditv

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.source.ChannelFilter
import ma.laplateforme.benditv.data.source.SourceForm
import ma.laplateforme.benditv.data.source.SourceType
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

    companion object {
        const val NAME = "Playlist test"
        const val KEY = "test:film-1"
        const val POS = 754_000L
    }
}

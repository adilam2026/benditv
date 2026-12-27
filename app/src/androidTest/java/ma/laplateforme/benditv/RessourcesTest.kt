package ma.laplateforme.benditv

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.ContextThemeWrapper
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Charge chaque image (drawable, mipmap), chaque couleur et chaque mise en page de l'appli sur la
 * version d'Android de l'émulateur. Sur Android 9 (Mi Box), un dégradé dont l'angle n'est pas un
 * multiple de 45° fait planter l'appli : ce test le détecte avant la livraison.
 */
@RunWith(AndroidJUnit4::class)
class RessourcesTest {
    private val app: ZapApp get() = ApplicationProvider.getApplicationContext()

    /** Fichiers de res/ propres à BendiTV (les ressources des bibliothèques ne sont pas jugées ici). */
    private val own = setOf(
        "activity_diagnostic", "activity_main_phone", "activity_main_tv", "activity_player", "activity_settings", "activity_simple_tv",
        "activity_source_edit", "activity_sources", "banner", "benditv_logotype", "benditv_splash", "benditv_symbole", "bg_badge",
        "bg_badge_new", "bg_button", "bg_button_primary", "bg_button_white", "bg_card", "bg_card_badge",
        "bg_card_focus", "bg_channel", "bg_chip", "bg_dialog", "bg_field", "bg_header_chip",
        "bg_icon_btn", "bg_item", "bg_logo_card", "bg_overlay", "bg_panel", "bg_poster",
        "bg_poster_focus", "bg_poster_placeholder", "bg_progress", "bg_row", "bg_tab", "bg_thumb_shade",
        "bg_tile", "ic_add", "ic_aspect", "ic_back", "ic_benditv", "ic_benditv_background", "ic_benditv_foreground", "ic_benditv_monochrome", "ic_benditv_round", "ic_channel_placeholder",
        "ic_check", "ic_chevron_down", "ic_chevron_right", "ic_close", "ic_filter", "ic_guide",
        "ic_list", "ic_live", "ic_lock", "ic_more", "ic_nav_home", "ic_nav_live",
        "ic_nav_movies", "ic_nav_search", "ic_nav_series", "ic_pause", "ic_phone", "ic_pin",
        "ic_play", "ic_restart", "ic_settings", "ic_sort", "ic_star", "ic_star_outline",
        "ic_tv", "ic_view_grid", "ic_view_list", "icon_on_dark", "item_card", "item_category",
        "item_channel", "item_source", "view_empty",
        "bg_mode_card", "bg_rail_item", "ic_mode_simple", "ic_mode_advanced", "ic_heart", "ic_crown", "rail_content"
    )

    private fun ids(type: String, known: String): List<Int> {
        val res = app.resources
        val base = res.getIdentifier(known, type, app.packageName)
        assertTrue("ressource $type/$known trouvée", base != 0)
        val prefix = base and 0xFFFF0000.toInt()
        val out = ArrayList<Int>()
        var misses = 0
        var i = 0
        while (misses < 64 && i < 0xFFFF) {
            val id = prefix or i
            val ok = runCatching { res.getResourceTypeName(id) == type }.getOrDefault(false)
            if (ok) { out += id; misses = 0 } else misses++
            i++
        }
        return out
    }

    @Test
    fun toutesLesRessourcesSeChargent() {
        val ctx = ContextThemeWrapper(app, R.style.Theme_BendiTV)
        val failures = ArrayList<String>()
        fun name(id: Int) = runCatching { app.resources.getResourceEntryName(id) }.getOrDefault(Integer.toHexString(id))
        var n = 0
        for (type in listOf("drawable" to "bg_poster_placeholder", "mipmap" to "ic_benditv")) {
            for (id in ids(type.first, type.second)) {
                n++
                try { ctx.getDrawable(id) } catch (e: Throwable) {
                    if (name(id) in own) failures += "${type.first}/${name(id)} : ${generateSequence(e) { it.cause }.last().let { it.javaClass.simpleName + " " + it.message }}"
                }
            }
        }
        for (id in ids("color", "icon_on_dark")) {
            n++
            try { ctx.getColorStateList(id) } catch (e: Throwable) { if (name(id) in own) failures += "color/${name(id)} : ${e.javaClass.simpleName}" }
        }
        val parent = arrayOfNulls<FrameLayout>(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { parent[0] = FrameLayout(ctx) }
        for (id in ids("layout", "item_card")) {
            n++
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                try { LayoutInflater.from(ctx).inflate(id, parent[0], false) } catch (e: Throwable) {
                    val n2 = name(id)
                    if (n2 in own)
                        failures += "layout/$n2 : ${generateSequence(e) { it.cause }.last().let { it.javaClass.simpleName + " " + it.message }}"
                }
            }
        }
        println("BENDITV-RESSOURCES Android ${android.os.Build.VERSION.RELEASE} : $n ressources chargées, ${failures.size} en échec")
        failures.forEach { println("BENDITV-RESSOURCES ÉCHEC $it") }
        assertTrue("ressources qui ne se chargent pas sur Android ${android.os.Build.VERSION.RELEASE} : $failures", failures.isEmpty())
    }
}

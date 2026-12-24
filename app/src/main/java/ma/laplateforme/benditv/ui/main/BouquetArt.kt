package ma.laplateforme.benditv.ui.main

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import ma.laplateforme.benditv.data.source.Bouquets
import ma.laplateforme.benditv.ui.common.Ui

/**
 * Visuels des bouquets, générés dans l'appli (aucune image téléchargée, aucun logo tiers) :
 * un dégradé sombre aux couleurs du pays ou du thème, un halo discret et un grand motif en filigrane.
 * Un bouquet non reconnu reçoit le visuel générique anthracite.
 */
object BouquetArt {
    class Art(val from: Int, val to: Int, val glow: Int, val motif: String)

    private fun c(s: String) = Color.parseColor(s)

    private val COUNTRY = mapOf(
        "Maroc" to Art(c("#8A1520"), c("#0D2A1E"), c("#C1272D"), "MA"),
        "France" to Art(c("#1B2F6E"), c("#3A0F18"), c("#3C5BD6"), "FR"),
        "Algérie" to Art(c("#0E5434"), c("#2A0B10"), c("#14A35E"), "DZ"),
        "Tunisie" to Art(c("#8E1220"), c("#22080C"), c("#E70013"), "TN"),
        "Égypte" to Art(c("#7A1620"), c("#14141A"), c("#C09B3A"), "EG"),
        "Belgique" to Art(c("#2A2410"), c("#3A0F12"), c("#E8C430"), "BE"),
        "Suisse" to Art(c("#7E1018"), c("#1C0A0C"), c("#E2333B"), "CH"),
        "Canada" to Art(c("#7C1018"), c("#1A0B0E"), c("#E03C3C"), "CA"),
        "Turquie" to Art(c("#861220"), c("#1A0A0C"), c("#E30A17"), "TR"),
        "Espagne" to Art(c("#7E1418"), c("#3A2A08"), c("#F1BF00"), "ES"),
        "Italie" to Art(c("#0F4A2C"), c("#3E1016"), c("#2BA35A"), "IT"),
        "Royaume-Uni" to Art(c("#14275E"), c("#3A0E16"), c("#4363C8"), "UK"),
        "États-Unis" to Art(c("#172A5C"), c("#3A0E16"), c("#4A68C8"), "US"),
        "Arabie saoudite" to Art(c("#0D4A2C"), c("#081A12"), c("#1FA060"), "SA"),
        "Qatar" to Art(c("#5A1430"), c("#1A0A12"), c("#A6305E"), "QA"),
        "Liban" to Art(c("#0E4A2C"), c("#3A0E12"), c("#2AAE62"), "LB"),
    )
    private val THEME = mapOf(
        "Sport" to Art(c("#0E5530"), c("#06180F"), c("#20C46A"), "⚽"),
        "Cinéma" to Art(c("#5C1030"), c("#14070D"), c("#D6335E"), "▶"),
        "Séries" to Art(c("#2A1A5E"), c("#0C0818"), c("#6A4FD8"), "▣"),
        "Enfants" to Art(c("#8A4A0E"), c("#221205"), c("#F2A23A"), "★"),
        "Documentaires" to Art(c("#0E4A50"), c("#061A1C"), c("#22A8B0"), "◐"),
        "Information" to Art(c("#163A6A"), c("#08142A"), c("#3A7AD6"), "≡"),
        "Musique" to Art(c("#4A1670"), c("#130820"), c("#A24FE0"), "♪"),
        "Religion" to Art(c("#5A4612"), c("#181206"), c("#D2A93A"), "☾"),
    )
    private val GENERIC = Art(c("#28282C"), c("#111113"), c("#5C5C64"), "")
    val FAVORITES = Art(c("#7A0E16"), c("#1A0709"), c("#E3131E"), "★")
    val ALL = Art(c("#252528"), c("#0F0F11"), c("#6C6C74"), "∞")

    /** Visuel d'un bouquet : thème d'abord (plus parlant), sinon pays, sinon générique. */
    fun of(title: String): Art {
        val t = Bouquets.tags(title)
        val theme = t.theme?.let { THEME[it] }
        val country = t.country?.let { COUNTRY[it] }
        return when {
            theme != null && country != null -> Art(country.from, theme.to, theme.glow, theme.motif)
            theme != null -> theme
            country != null -> country
            else -> Art(GENERIC.from, GENERIC.to, GENERIC.glow, t.tile)
        }
    }

    /** Fond de carte : dégradé diagonal + halo de couleur en haut à droite, coins de [radiusDp]. */
    fun background(ctx: Context, art: Art, radiusDp: Float = 14f): LayerDrawable {
        val r = Ui.dpf(ctx, radiusDp)
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(art.from, art.to)).apply { cornerRadius = r }
        val glow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = Ui.dpf(ctx, 150f)
            setGradientCenter(0.92f, 0.1f)
            colors = intArrayOf(Color.argb(110, Color.red(art.glow), Color.green(art.glow), Color.blue(art.glow)), Color.TRANSPARENT)
            cornerRadius = r
        }
        val shade = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.argb(120, 0, 0, 0), Color.TRANSPARENT)).apply { cornerRadius = r }
        return LayerDrawable(arrayOf(base, glow, shade))
    }

    /** Petite vignette (mode liste) aux mêmes couleurs. */
    fun tile(ctx: Context, art: Art): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(art.from, art.to)).apply {
            cornerRadius = Ui.dpf(ctx, 10f)
            setStroke(1, 0x26FFFFFF)
        }
}

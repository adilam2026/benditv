package ma.laplateforme.benditv

import ma.laplateforme.benditv.data.source.M3uParser
import ma.laplateforme.benditv.data.source.ParsedChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class M3uParserTest {

    private fun parse(text: String, base: String? = "http://exemple.test/listes/tv.m3u"): Pair<List<ParsedChannel>, ma.laplateforme.benditv.data.source.ParseStats> {
        val out = ArrayList<ParsedChannel>()
        val stats = M3uParser.parse(BufferedReader(StringReader(text)), base) { out += it }
        return out to stats
    }

    @Test
    fun attributsGroupesLogosEtAccents() {
        val (ch, st) = parse(
            """
            ﻿#EXTM3U url-tvg="http://exemple.test/guide.xml.gz"
            #EXTINF:-1 tvg-id="tf1.fr" tvg-name="TF1" tvg-logo="http://exemple.test/tf1.png" group-title="Généralistes",TF1 HD
            http://exemple.test/live/1.ts
            #EXTINF:-1 tvg-id="" group-title="Infos, monde",France Ô, «spécial»
            http://exemple.test/live/2.ts
            """.trimIndent()
        )
        assertEquals(2, ch.size)
        assertEquals(0, st.errors)
        assertEquals("http://exemple.test/guide.xml.gz", st.headerEpgUrl)
        assertEquals("TF1 HD", ch[0].name)
        assertEquals("Généralistes", ch[0].group)
        assertEquals("tf1.fr", ch[0].tvgId)
        assertEquals("http://exemple.test/tf1.png", ch[0].logo)
        // Virgule dans un attribut entre guillemets et dans le titre.
        assertEquals("Infos, monde", ch[1].group)
        assertEquals("France Ô, «spécial»", ch[1].name)
        assertNull(ch[1].tvgId)
    }

    @Test
    fun liensRelatifsResolusAvecBase() {
        val (ch, st) = parse("#EXTM3U\n#EXTINF:-1,Relative\nflux/canal.m3u8\n#EXTINF:-1,Racine\n/abs/x.ts\n")
        assertEquals(0, st.errors)
        assertEquals("http://exemple.test/listes/flux/canal.m3u8", ch[0].url)
        assertEquals("http://exemple.test/abs/x.ts", ch[1].url)
    }

    @Test
    fun lienRelatifSansBaseEstUneErreurNonBloquante() {
        val (ch, st) = parse("#EXTM3U\n#EXTINF:-1,A\nrelatif.ts\n#EXTINF:-1,B\nhttp://ok.test/b.ts\n", base = null)
        assertEquals(1, ch.size)
        assertEquals("B", ch[0].name)
        assertEquals(1, st.errors)
    }

    @Test
    fun lignesInvalidesIgnorees() {
        val (ch, st) = parse(
            """
            #EXTM3U
            #EXTINF:-1,Sans lien
            #EXTINF:-1,Bonne
            http://ok.test/1.ts
            #EXTINF:-1,RTMP
            rtmp://ok.test/live
            #EXTINF:-1 group-title="Sport,Bonne 2
            http://ok.test/2.ts
            """.trimIndent()
        )
        // Guillemet non fermé : la ligne reste importée avec un nom par défaut.
        assertEquals(2, ch.size)
        assertEquals("Bonne", ch[0].name)
        assertEquals("Sport,Bonne 2", ch[1].group)
        assertEquals(2, st.errors) // EXTINF sans lien + protocole rtmp
    }

    @Test
    fun extgrpEtOptionsVlc() {
        val (ch, _) = parse(
            "#EXTM3U\n#EXTINF:-1,Chaîne\n#EXTGRP:Cinéma\n#EXTVLCOPT:http-user-agent=Mozilla/5.0\n#EXTVLCOPT:http-referrer=http://ref.test/\nhttp://ok.test/c.ts\n"
        )
        assertEquals("Cinéma", ch[0].group)
        assertEquals("Mozilla/5.0", ch[0].userAgent)
        assertEquals("http://ref.test/", ch[0].referrer)
    }

    @Test
    fun manifesteHlsDistingueDuneListeDeChaines() {
        val (ch, st) = parse("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:1\n#EXTINF:6.0,\nseg1.ts\n")
        assertTrue(st.isHlsManifest)
        assertTrue(ch.isEmpty())
        val (_, master) = parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow.m3u8\n")
        assertTrue(master.isHlsManifest)
        val (_, playlist) = parse("#EXTM3U\n#EXTINF:-1,A\nhttp://ok.test/a.m3u8\n")
        assertFalse(playlist.isHlsManifest)
    }

    @Test
    fun cleStableIndependanteDuJetonDansLUrl() {
        val (a, _) = parse("#EXTM3U\n#EXTINF:-1 group-title=\"Sport\",Bein Sport 1\nhttp://s.test/live/u/p/1.ts?token=AAA\n")
        val (b, _) = parse("#EXTM3U\n#EXTINF:-1 group-title=\"SPORT\",BeIN Sport 1\nhttp://s.test/live/u/p/1.ts?token=BBB\n")
        assertEquals(a[0].key, b[0].key)
    }

    @Test
    fun dixMilleChainesImporteesEnFlux() {
        val sb = StringBuilder("#EXTM3U\n")
        for (i in 1..10_000) {
            sb.append("#EXTINF:-1 tvg-id=\"c$i\" tvg-logo=\"http://logo.test/$i.png\" group-title=\"Groupe ${i % 40}\",Chaîne fictive n°$i\n")
            sb.append("http://flux.test/live/u/p/$i.ts\n")
        }
        val t0 = System.nanoTime()
        val (ch, st) = parse(sb.toString())
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(10_000, ch.size)
        assertEquals(0, st.errors)
        assertEquals(40, ch.map { it.group }.toSet().size)
        assertTrue("Analyse trop lente : $ms ms", ms < 5_000)
    }
}

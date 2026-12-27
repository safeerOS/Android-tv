// Media3: Format.bitrate (kakovost sledi, naloga 104) je oznacen kot @UnstableApi.
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package si.safeer.tv.os

import android.app.Activity
import android.app.AlertDialog
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import si.safeer.tv.R

/** Izbira zvocne sledi (vec jezikov ali komentar): gumb na telefonu, z daljincem »Vec moznosti« ali tipka za zvok. Kot Podnapisi. */
object ZvocneSledi {

    fun posnetki(p: Player): List<Pair<Tracks.Group, Int>> =
        try {
            p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }
        } catch (_: Throwable) { emptyList() }

    /**
     * Izbira ima smisel le pri vec kot eni sledi. Naloga 104: in le, ce se ne locijo samo po kakovosti
     * ([ZvokPravila.imaIzbiroSledi]) - takrat predvajalnik izbere najboljso sam.
     */
    fun imaIzbiro(p: Player?): Boolean = p != null && posnetki(p).let { s ->
        ZvokPravila.imaIzbiroSledi(s.map { (g, i) -> g.getTrackFormat(i).let { f -> ZvokPravila.kljucSledi(f.label ?: f.language, f.channelCount, f.sampleMimeType) } })
    }

    fun ime(a: Activity, g: Tracks.Group, i: Int, k: Int): String {
        val f = g.getTrackFormat(i)
        if (YoutubeZvokPravila.jeImeSledi(f.label) && !f.language.isNullOrBlank()) {
            val jezikNaprave = a.resources.configuration.locales[0]
            val jezik = java.util.Locale.forLanguageTag(f.language!!).getDisplayName(jezikNaprave).replaceFirstChar { it.titlecase(jezikNaprave) }
            return if (YoutubeZvokPravila.jeIzvirnik(f.label)) a.getString(R.string.os_mediji_zvocna_sled_izvirnik, jezik) else jezik
        }
        // Jezik ali ime sledi, kanali in zapis (»Angleščina · 5.1 · Dolby Atmos«): uporabnik ve, katero sled izbira.
        // Naloga 104: s kakovostjo (»AAC 128 kb/s«), da se sledi istega jezika in zapisa razlocijo.
        return ZvokPravila.opisSledi(f.label?.ifBlank { null } ?: Podnapisi.imeJezika(a, f.language.orEmpty()),
            f.channelCount, f.sampleMimeType, f.label, f.bitrate).ifBlank { a.getString(R.string.os_mediji_zvocna_sled_st, k + 1) }
    }

    /** Ime sledi, ki igra (stanje v seznamu dejanj). */
    fun trenutna(a: Activity, p: Player?): String =
        p?.let(::posnetki).orEmpty().withIndex().firstOrNull { (_, s) -> s.first.isTrackSelected(s.second) }
            ?.let { (k, s) -> ime(a, s.first, s.second, k) }.orEmpty()

    /** Pozabi rocno izbrano sled posnetka YouTube; izbira pri filmu ostane. */
    fun brezIzbireYoutube(p: TrackSelectionParameters): TrackSelectionParameters = p.buildUpon().apply {
        p.overrides.keys.filter { YoutubeZvokPravila.jeImeSledi(it.getFormat(0).label) }.forEach { clearOverride(it) }
    }.build()

    /** Rocna izbira sledi; izbira pri posnetku YouTube ne izbrise tiste pri filmu (setOverrideForType zamenja vse zvocne). */
    fun zIzbiro(p: TrackSelectionParameters, izbrana: TrackSelectionOverride): TrackSelectionParameters =
        if (YoutubeZvokPravila.jeImeSledi(izbrana.mediaTrackGroup.getFormat(0).label)) brezIzbireYoutube(p).buildUpon().addOverride(izbrana).build()
        else p.buildUpon().setOverrideForType(izbrana).build()

    /** Jezik posnetka YouTube za pretvorbo na drugi napravi ([YoutubeZvokPravila.jezikZaPomocnika]). */
    fun jezikZaPomocnika(p: Player?): List<String> = YoutubeZvokPravila.jezikZaPomocnika(
        p?.currentTracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { g -> (0 until g.length).map { i -> g.getTrackFormat(i).let { Triple(it.label, it.language, g.isTrackSelected(i)) } } })

    /** Jezik zvocne sledi, ki igra. */
    fun jezikKiIgra(p: Player?): String? = p?.currentTracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_AUDIO }
        .flatMap { g -> (0 until g.length).filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it).language } }.firstOrNull()

    fun izberi(a: Activity, p: Player, poIzbiri: () -> Unit = {}) {
        val posnetki = posnetki(p)
        if (posnetki.size < 2 || !imaIzbiro(p)) return
        val skupine = posnetki.map { it.first }.distinct()
        val vrstice = ZvokPravila.vrsticeSledi(posnetki.mapIndexed { k, (g, i) ->
            val f = g.getTrackFormat(i)
            // Zvok HLS nima bitne hitrosti: kakovost stopnjuje stevilka skupine v oznaki (»234:English - original«).
            val kakovost = f.bitrate.takeIf { it > 0 } ?: f.id?.substringBefore(':')?.toIntOrNull() ?: -1
            ZvokPravila.Vrstica(k, skupine.indexOf(g), ime(a, g, i, k), kakovost, YoutubeZvokPravila.jeIzvirnik(f.label))
        }, a.resources.configuration.locales[0])
        val igra = posnetki.indexOfFirst { (g, i) -> g.isTrackSelected(i) }
        // Igra lahko druga kakovost iste sledi, kot je v vrstici.
        val trenutni = vrstice.indexOfFirst { it.indeks == igra }.takeIf { it >= 0 }
            ?: vrstice.indexOfFirst { igra >= 0 && it.skupina == skupine.indexOf(posnetki[igra].first) }
        AlertDialog.Builder(a).setTitle(R.string.os_mediji_zvocna_sled)
            .setSingleChoiceItems(vrstice.map { it.ime }.toTypedArray(), trenutni) { d, k ->
                val (g, i) = posnetki[vrstice[k].indeks]
                p.trackSelectionParameters = zIzbiro(p.trackSelectionParameters, TrackSelectionOverride(g.mediaTrackGroup, i))
                d.dismiss(); poIzbiri()
            }.show()
    }
}

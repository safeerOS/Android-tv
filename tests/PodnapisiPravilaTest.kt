package si.safeer.tv.os

fun main() {
    val p = PodnapisiPravila
    // 2.3: slikovni podnapisi (PGS, DVB, VobSub) niso besedilne sledi; besedilni in neznani so.
    check(!p.besedilnaSled("application/pgs")) { "PGS je slika" }
    check(!p.besedilnaSled("application/dvbsubs")) { "DVB je slika" }
    check(!p.besedilnaSled("application/vobsub")) { "VobSub je slika" }
    check(!p.besedilnaSled("APPLICATION/PGS")) { "velike crke" }
    check(p.besedilnaSled("application/x-subrip") && p.besedilnaSled("text/vtt") && p.besedilnaSled("text/x-ssa"))
    check(p.besedilnaSled("application/x-media3-cues") && p.besedilnaSled("application/cea-608"))
    // Razclenjevanje med branjem: vgrajena sled je x-media3-cues, izvirni mime je v codecs.
    check(!p.besedilnaSled("application/x-media3-cues", "application/pgs")) { "PGS za cues (codecs)" }
    check(!p.besedilnaSled("application/x-media3-cues", "application/dvbsubs")) { "DVB za cues (codecs)" }
    check(p.besedilnaSled("application/x-media3-cues", "application/x-subrip")) { "SRT za cues" }
    check(p.besedilnaSled("application/x-media3-cues", null) && p.besedilnaSled("application/x-media3-cues", ""))
    check(p.besedilnaSled(null) && p.besedilnaSled("")) { "neznan mime: ostane (kot doslej)" }
    // Datoteka z vdelano samo PGS sledjo v jeziku uporabnika: zunanjega iskanja ne smemo preskociti.
    val sledi = listOf(("application/x-media3-cues" to "application/pgs") to "slv", ("application/x-media3-cues" to "application/x-subrip") to "eng")
    val vdelani = sledi.filter { (m, _) -> p.besedilnaSled(m.first, m.second) }.map { (_, j) -> j }
    check(!OsPravila.vdelanVJeziku(vdelani, "sl")) { "PGS sl ne blokira zunanjih podnapisov" }
    check(OsPravila.vdelanVJeziku(vdelani, "en")) { "besedilna en jih blokira kot doslej" }
    // 2.1: gumb je viden pri vsakem videu, tudi brez besedilne sledi in brez dodatka; pri glasbi ne.
    check(p.gumbViden(jeVideo = true, imaSledi = false, imaDodatek = false)) { "video brez sledi: gumb viden" }
    check(p.gumbViden(jeVideo = true, imaSledi = true, imaDodatek = false))
    check(!p.gumbViden(jeVideo = false, imaSledi = true, imaDodatek = true)) { "glasba: brez gumba" }
    // 2.2: caka najden podnapis; uporabnikov izklop ga pocisti, ne doda.

    check(p.cakajoci("a", "a", premor = true, izklopljeno = false) == PodnapisiPravila.ObPremoru.DODAJ)
    check(p.cakajoci("a", "a", premor = false, izklopljeno = false) == PodnapisiPravila.ObPremoru.CAKAJ)
    check(p.cakajoci("a", "b", premor = true, izklopljeno = false) == PodnapisiPravila.ObPremoru.POCISTI) { "drug posnetek" }
    check(p.cakajoci("a", "a", premor = true, izklopljeno = true) == PodnapisiPravila.ObPremoru.POCISTI) { "izklop ob premoru ne sme vklopiti" }
    check(p.cakajoci("a", "a", premor = false, izklopljeno = true) == PodnapisiPravila.ObPremoru.POCISTI) { "izklop med igranjem pocisti cakajoci" }
    check(!p.samodejniDovoljen(izklopljeno = true) && p.samodejniDovoljen(izklopljeno = false))
    println("PodnapisiPravilaTest OK")
}

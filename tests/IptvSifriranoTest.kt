package si.safeer.tv.os

import java.io.File
import java.io.IOException

private fun zapisi(f: File, kljuc: ByteArray?, vrstice: List<String>) = IptvSifrirano.pisalec(f, kljuc).use { w -> vrstice.forEach { w.write(it); w.write("\n") } }
private fun preberi(f: File, kljuc: ByteArray?): List<String> = IptvSifrirano.bralnik(f, kljuc).use { it.readLines() }

/** Pregled D1, najdba 9: seznam z racunom ni v navadnem besedilu; migracija ne izgubi seznama. */
fun main() {
    val mapa = java.nio.file.Files.createTempDirectory("iptv").toFile()
    val kljuc = ByteArray(32) { it.toByte() }
    // Vec kosov (> 64 KB), znaki UTF-8.
    val vrstice = (0 until 5000).map { "Kanal $it\thttp://uporabnik:geslo-$it@192.0.2.1:8080/live/$it.ts\tčšž" }
    val f = File(mapa, "a.tsv")
    zapisi(f, kljuc, vrstice)
    check(IptvSifrirano.jeSifrirana(f))
    check(!String(f.readBytes(), Charsets.ISO_8859_1).contains("geslo-")) { "geslo ne sme biti v datoteki" }
    check(preberi(f, kljuc) == vrstice) { "kroznica" }
    // Napacen kljuc in pokvarjen kos.
    check(try { preberi(f, ByteArray(32) { 7 }); false } catch (_: IOException) { true }) { "napacen kljuc" }
    val b = f.readBytes(); b[b.size / 2] = (b[b.size / 2].toInt() xor 1).toByte(); val g = File(mapa, "b.tsv"); g.writeBytes(b)
    check(try { preberi(g, kljuc); false } catch (_: IOException) { true }) { "spremenjen kos" }
    check(try { preberi(f, null); false } catch (_: IOException) { true }) { "brez kljuca ne gre" }
    // Prazna datoteka.
    val p = File(mapa, "p.tsv"); zapisi(p, kljuc, emptyList()); check(preberi(p, kljuc).isEmpty())
    // Stara navadna datoteka se bere, migracija jo prepise in vsebina je ista.
    val s = File(mapa, "s.tsv"); zapisi(s, null, vrstice)
    check(!IptvSifrirano.jeSifrirana(s) && preberi(s, null) == vrstice)
    check(!IptvSifrirano.migriraj(s, null) && preberi(s, null) == vrstice) { "brez kljuca ostane stara datoteka, seznam ne izgine" }
    check(IptvSifrirano.migriraj(s, kljuc) && IptvSifrirano.jeSifrirana(s) && preberi(s, kljuc) == vrstice) { "migracija" }
    check(!String(s.readBytes(), Charsets.ISO_8859_1).contains("geslo-")) { "po migraciji ni gesla v besedilu" }
    check(IptvSifrirano.migriraj(s, kljuc) && preberi(s, kljuc) == vrstice) { "druga migracija je prazna" }
    check(File(mapa, "s.tsv.sifr").exists().not())
    // Pregled 13. 12. 2026 (najdba 4): zamenjava brez vmesnega brisanja; ob odpovedi ostane stara datoteka.
    val cilj = File(mapa, "cilj.tsv"); cilj.writeText("stara"); val nov = File(mapa, "nov.tsv.sifr"); nov.writeText("nova")
    check(IptvSifrirano.zamenjaj(nov, cilj) && cilj.readText() == "nova" && !nov.exists()) { "zamenjava" }
    check(!IptvSifrirano.zamenjaj(File(mapa, "ni.tmp"), cilj) && cilj.readText() == "nova") { "tmp manjka: cilj ostane" }
    // Neodvisni pregled 13. 12. 2026: samo DOKAZANO neveljavna datoteka je NeveljavnaDatoteka; manjkajoca datoteka (I/O) ni.
    check(try { preberi(f, ByteArray(32) { 7 }); false } catch (e: IOException) { e is IptvSifrirano.NeveljavnaDatoteka }) { "napacen kljuc = neveljavna" }
    check(try { preberi(g, kljuc); false } catch (e: IOException) { e is IptvSifrirano.NeveljavnaDatoteka }) { "spremenjen kos = neveljavna" }
    val okrnjena = File(mapa, "o.tsv"); okrnjena.writeBytes(f.readBytes().copyOf(40))
    check(try { preberi(okrnjena, kljuc); false } catch (e: IOException) { e is IptvSifrirano.NeveljavnaDatoteka }) { "okrnjena = neveljavna" }
    check(try { preberi(File(mapa, "ni-je.tsv"), kljuc); false } catch (e: IOException) { e !is IptvSifrirano.NeveljavnaDatoteka }) { "manjkajoca datoteka ni neveljavna" }
    mapa.deleteRecursively()
    println("IptvSifriranoTest: OK")
}

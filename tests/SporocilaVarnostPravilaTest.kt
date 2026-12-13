package si.safeer.tv.os

import java.io.File

private var stevilo = 0
private fun preveri(pogoj: Boolean, sporocilo: String) { check(pogoj) { sporocilo }; stevilo++ }

/** Pregled TV 242 (D3), najdbi 6 in 10: nezaupano telo pisma in naslov streznika Matrix. */
fun main(args: Array<String>) {
    val P = SporocilaVarnostPravila
    // #6: skripta in slog se odstranita, besedilo ostane
    preveri(P.brezSkript("a<script>x()</script>b<STYLE>p{}</style>c") == "a b c", "6: skripta in slog gresta")
    preveri(P.brezSkript("<script>ena</script> <script>dve</script>besedilo") == "   besedilo", "6: vec skript")
    preveri(P.brezSkript("pred <script>brez konca") == "pred <script>brez konca", "6: skripta brez zakljucka ostane (kot prej)")
    // zlonamerno pismo: 20000 odprtih oznak brez zakljucka ne sme zahtevati kvadratnega casa
    val t0 = System.nanoTime()
    val izid = P.brezSkript("<script ".repeat(20_000) + "<style>x</style>konec")
    val ms = (System.nanoTime() - t0) / 1_000_000
    preveri(ms < 2_000, "6: zlonamerno pismo obdelano v < 2 s (izmerjeno $ms ms)")
    preveri(izid.endsWith("  konec") || izid.endsWith(" konec"), "6: slog na koncu odstranjen")
    // #10: 127.evil.example ni lokalen
    preveri(P.jeLokalniHttp("localhost") && P.jeLokalniHttp("127.0.0.1") && P.jeLokalniHttp("127.1.2.3"), "10: lokalni")
    preveri(!P.jeLokalniHttp("127.evil.example") && !P.jeLokalniHttp("127.0.0.1.evil.example") && !P.jeLokalniHttp("127.0.0.256"), "10: tuj gostitelj ni lokalen")
    preveri(!P.jeLokalniHttp("example.com") && !P.jeLokalniHttp("127.0.0"), "10: ostali")
    // Vir: Sporocila res uporabljajo pravila
    val os = File(args.firstOrNull() ?: ".", "si/safeer/tv/os")
    preveri("SporocilaVarnostPravila.brezSkript(" in File(os, "SporocilaKanali.kt").readText(), "6: brezHtml uporablja pravilo")
    preveri("SporocilaVarnostPravila.jeLokalniHttp(" in File(os, "SporocilaLastniApi.kt").readText(), "10: http() uporablja pravilo")
    println("SporocilaVarnostPravilaTest: OK ($stevilo preverb)")
}

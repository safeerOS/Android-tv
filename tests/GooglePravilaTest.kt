package si.safeer.tv

import si.safeer.tv.GooglePravila as G

/**
 * Zunanji pregled 2. 11. 2026: Google in YouTube samo po gostitelju. Prej je zadoscal niz kjerkoli v naslovu, zato je
 * tuja stran z »signin/v2« v poti ali gostiteljem google.zlo.example dobila izjeme za Google (brez filtra oglasov,
 * piskotki tretjih strani, samodejna okna), notyoutube.com pa preusmeritev na youtube.com/tv.
 */
fun main() {
    // Google nacin (brez zascite) samo za iskanje in prijavo - cetrti slepi pregled 5. 11. 2026 (N-A).
    for (u in listOf("https://www.google.com/search?q=x", "https://google.com/", "https://www.google.si/", "https://google.de/",
            "https://www.google.co.uk/search?q=a", "https://www.google.com.br/", "https://accounts.google.com/v3/signin/identifier",
            "https://ACCOUNTS.Google.COM./x", "https://accounts.google.si/", "https://myaccount.google.com/",
            "https://accounts.youtube.com/accounts/SetSID", "https://www.google.com/recaptcha/api2/anchor", "https://user@www.google.com:443/x")) {
        check(G.jeGoogle(u)) { "Google: $u" }
        check(G.jeGoogleVir(u) && G.googleIdentiteta(u)) { "Google vir in identiteta: $u" }
    }
    // N-A: Googlovi gostitelji z uporabnisko vsebino (kdorkoli objavi HTML z JS ali obrazec) in Googlove storitve zunaj
    // prijave NISO Google nacin - tam velja zascita (filter oglasov, nasa navigacija, brez piskotkov tretjih strani).
    val uporabniska = listOf("https://storage.googleapis.com/vedro/napad.html", "https://firebasestorage.googleapis.com/v0/b/x/o/a.html",
        "https://STORAGE.googleapis.com./x.html", "https://lh3.googleusercontent.com/x", "https://x-dot-y.appspot.com/",
        "https://sites.google.com/view/napad", "https://docs.google.com/forms/d/e/x/viewform", "https://script.google.com/macros/s/x/exec",
        "https://accounts.sites.google.com/", "https://accounts.storage.googleapis.com/", "https://www.storage.googleapis.com/")
    for (u in uporabniska + listOf("https://mail.google.com/mail/u/0/", "https://drive.google.com/", "https://www.gstatic.com/recaptcha/x.js",
            "https://fonts.googleapis.com/css", "https://www.recaptcha.net/recaptcha/api.js", "https://workspace.google.com/")) {
        check(!G.jeGoogle(u)) { "ni Google nacin: $u" }
    }
    for (u in uporabniska) check(!G.jeGoogleVir(u)) { "uporabniska vsebina gre skozi filter oglasov: $u" }
    // Viri prijave in reCAPTCHA brez uporabniske vsebine: filter oglasov jih spusti (kot prej).
    for (u in listOf("https://www.gstatic.com/recaptcha/x.js", "https://ssl.gstatic.com/x.png", "https://fonts.googleapis.com/css",
            "https://apis.google.com/js/api.js", "https://www.recaptcha.net/recaptcha/api.js")) {
        check(G.jeGoogleVir(u) && !G.jeGoogle(u)) { "Googlov vir (ne nacin): $u" }
    }
    // Peti slepi pregled 5. 11. 2026 (N2): Google Cloud Storage prek www.googleapis.com (vsebina kogarkoli) gre skozi filter.
    for (u in listOf("https://www.googleapis.com/download/storage/v1/b/vedro/o/napad.js?alt=media",
            "https://www.googleapis.com/storage/v1/b/vedro/o/x", "https://www.googleapis.com/upload/storage/v1/b/v/o",
            "https://WWW.googleapis.com./download/x")) {
        check(!G.jeGoogleVir(u) && !G.jeGoogle(u)) { "GCS prek www.googleapis.com ni Googlov vir: $u" }
    }
    // N3: samo Googlove domene s supported_domains (prej vsaka dvocrkovna pripona ter co.xx in com.xx).
    for (u in listOf("https://www.google.zz/", "https://accounts.google.zz/", "https://google.co.xx/", "https://www.google.com.xx/",
            "https://accounts.google.co.qq/", "https://www.google.xy/search?q=a")) {
        check(!G.jeGoogle(u) && !G.jeGoogleVir(u) && !G.googleIdentiteta(u) && !G.jePrijava(u)) { "ni Googlova domena: $u" }
    }
    for (u in listOf("https://www.google.cat/", "https://www.google.co.za/", "https://www.google.com.tw/", "https://google.rs/",
            "https://accounts.google.co.jp/")) {
        check(G.jeGoogle(u)) { "Googlova domena s seznama: $u" }
    }
    // Identiteta (samo User-Agent) ostane siroka: menjava med navigacijo sesuje WebView 153 (TV 1. 11. 2026).
    for (u in listOf("https://mail.google.com/mail/u/0/", "https://workspace.google.com/", "https://storage.googleapis.com/x",
            "https://www.gstatic.com/x")) {
        check(G.googleIdentiteta(u)) { "Googlova identiteta: $u" }
    }
    // Tuji gostitelji z Googlovimi nizi v poti, poizvedbi ali gostitelju niso Google (nobeno od treh pravil).
    for (u in listOf("https://zlo.example/signin/v2", "https://zlo.example/v3/signin/identifier", "https://google.zlo.example/",
            "https://www.google.zlo.example/", "https://zlo.example/?u=accounts.google.com", "https://zlo.example/google.com/search?q=x",
            "https://recaptcha.zlo.example/", "https://zlo.example/recaptcha/api.js", "https://gstatic.com.zlo.example/",
            "https://notgstatic.com/", "https://googleapis.com.zlo.example/", "https://zlo.example/x?gstatic.com",
            "https://accounts.google.zlo.example/", "https://www.google.com@zlo.example/", "https://zlo.example\\@www.google.com/",
            "https://notgoogle.com/", "https://www.youtube.com/watch?v=abcdefgh", "https://rr1.googlevideo.com/videoplayback",
            "https://i.ytimg.com/vi/x.jpg", "", "about:blank", "file:///android_asset/brave_home.html")) {
        check(!G.jeGoogle(u) && !G.jeGoogleVir(u) && !G.googleIdentiteta(u)) { "ni Google: $u" }
    }
    // Prijava: Googlov prijavni gostitelj ali Googlov gostitelj s prijavno potjo; nikoli samo pot.
    for (u in listOf("https://accounts.google.com/ServiceLogin", "https://accounts.google.si/", "https://myaccount.google.com/",
            "https://accounts.youtube.com/accounts/SetSID", "https://www.google.com/accounts/x", "https://www.google.com/signin/v2/identifier")) {
        check(G.jePrijava(u)) { "prijava: $u" }
    }
    for (u in listOf("https://zlo.example/signin/v2", "https://zlo.example/signin/challenge", "https://zlo.example/v3/signin",
            "https://zlo.example/?next=accounts.google.com", "https://accounts.zlo.example/", "https://www.google.com/search?q=signin/v2",
            "https://mail.google.com/mail/", "https://accounts.google.zlo.example/")) {
        check(!G.jePrijava(u)) { "ni prijava: $u" }
    }
    // YouTube po gostitelju (kot UserScriptManager.isYouTubeUrl).
    for (u in listOf("https://www.youtube.com/", "https://m.youtube.com/watch?v=abcdefgh", "https://youtube.com/", "https://youtu.be/abcdefgh")) {
        check(G.jeYoutube(u)) { "YouTube: $u" }
    }
    for (u in listOf("https://notyoutube.com/watch?v=abcdefgh", "https://youtube.com.zlo.test/", "https://myyoutu.beach.com/abcdefgh",
            "https://zlo.example/youtube.com/tv", "https://zlo.example/?u=youtu.be/abcdefgh", "https://youtu.be.zlo.test/abcdefgh")) {
        check(!G.jeYoutube(u)) { "ni YouTube: $u" }
        check(G.youtubeNaTv(u) == u) { "tuja stran ostane: $u -> ${G.youtubeNaTv(u)}" }
        check(!G.youtubeZaTv(u)) { "brez TV identitete: $u" }
    }
    // Preusmeritev YouTuba na youtube.com/tv ostane, kot je bila.
    check(G.youtubeNaTv("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5") == "https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ")
    check(G.youtubeNaTv("https://youtu.be/dQw4w9WgXcQ?t=1") == "https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ")
    // 28. 12. 2026: vse oblike povezave na posnetek ohranijo ID (prej so padle na zacetni zaslon), seznam ostane.
    val tv = "https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ"
    for (u in listOf("https://www.youtube.com/shorts/dQw4w9WgXcQ", "https://m.youtube.com/shorts/dQw4w9WgXcQ?feature=share",
            "https://www.youtube.com/live/dQw4w9WgXcQ?si=x", "https://www.youtube.com/embed/dQw4w9WgXcQ",
            "https://www.youtube.com/v/dQw4w9WgXcQ", "https://www.youtube.com/watch/?v=dQw4w9WgXcQ")) {
        check(G.youtubeNaTv(u) == tv) { "$u -> ${G.youtubeNaTv(u)}" }
    }
    for (u in listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLabcdefgh123&t=5", "https://youtu.be/dQw4w9WgXcQ?list=PLabcdefgh123")) {
        check(G.youtubeNaTv(u) == "$tv&list=PLabcdefgh123") { "$u -> ${G.youtubeNaTv(u)}" }
    }
    for (u in listOf("https://www.youtube.com/embed/videoseries?list=PLabcdefgh123", "https://www.youtube.com/embed/live_stream?channel=x",
            "https://www.youtube.com/shorts/", "https://www.youtube.com/live/kratko", "https://www.youtube.com/@kanal/live")) {
        check(G.youtubeNaTv(u) == "https://www.youtube.com/tv") { "brez ID: $u -> ${G.youtubeNaTv(u)}" }
    }
    check(G.youtubeNaTv("https://youtu.be//dQw4w9WgXcQ") == tv) { "dvojna posevnica: ${G.youtubeNaTv("https://youtu.be//dQw4w9WgXcQ")}" }
    check(G.youtubeNaTv("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=%3Cx%3E") == tv) { "neveljaven seznam odpade" }
    check(G.youtubeNaTv("https://www.youtube.com/results?search_query=safeer+tv") == "https://www.youtube.com/tv#/search?q=safeer+tv")
    check(G.youtubeNaTv("https://www.youtube.com/") == "https://www.youtube.com/tv")
    check(G.youtubeNaTv("https://www.youtube.com/tv#/browse") == "https://www.youtube.com/tv#/browse")
    check(G.youtubeNaTv("https://music.youtube.com/watch?v=dQw4w9WgXcQ") == "https://music.youtube.com/watch?v=dQw4w9WgXcQ")
    check(G.youtubeNaTv("https://studio.youtube.com/") == "https://studio.youtube.com/")
    check(G.youtubeNaTv("https://www.youtube.com/signin?next=https%3A%2F%2Faccounts.google.com%2F") ==
        "https://www.youtube.com/signin?next=https%3A%2F%2Faccounts.google.com%2F") { "prehod prijave ostane" }
    check(G.youtubeZaTv("https://www.youtube.com/tv") && !G.youtubeZaTv("https://music.youtube.com/") &&
        !G.youtubeZaTv("https://accounts.youtube.com/")) { "TV identiteta samo za YouTube" }
    // Gostitelj: brez uporabnika, vrat, koncne pike; »\« konca oblast kot v Chromiumu.
    check(G.gostitelj("https://u:p@WWW.Google.com.:8443/x") == "www.google.com")
    check(G.gostitelj("https://zlo.example\\@www.google.com/") == "zlo.example")
    check(G.gostitelj("javascript:alert(1)") == "" && G.gostitelj(null) == "")
    // Lastnik 2. 11. 2026 (moznost b): prijava kot Chrome na Androidu z resnicno razlicico, brez oznak WebViewa.
    val wv = "Mozilla/5.0 (Linux; Android 11; 2021/22 Philips UHD Android TV Build/RTT2.211108.001; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/142.0.7444.102 Mobile Safari/537.36"
    val ua = G.uaBrezWebView(wv)
    check(!ua.contains("; wv") && !ua.contains("Version/")) { "brez oznak WebViewa: " + ua }
    check(ua.contains("Chrome/142.0.7444.102 Mobile Safari/537.36") && ua.startsWith("Mozilla/5.0 (Linux; Android 11;")) { "resnicna razlicica: " + ua }
    // Lastnik 3. 11. 2026: claude.ai (in Cloudflare preverjanje) kot Chrome na Androidu, enako kot Googlova prijava.
    for (u in listOf("https://claude.ai/login", "https://www.claude.ai/x", "https://console.anthropic.com/", "https://anthropic.com",
            "https://challenges.cloudflare.com/cdn-cgi/challenge-platform/h/g/turnstile/if/ov2/av0/rcv/x")) check(G.chromeAndroidStran(u)) { u }
    for (u in listOf("https://claude.ai.evil.com/", "https://notclaude.ai/", "https://evil.com/?u=https://claude.ai", "https://cloudflare.com/",
            "https://evil.com\\@claude.ai/", "javascript:claude.ai", null, "")) check(!G.chromeAndroidStran(u)) { "ne: $u" }
    println("GooglePravilaTest: OK")
}

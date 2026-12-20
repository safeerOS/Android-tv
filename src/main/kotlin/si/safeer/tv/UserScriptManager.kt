package si.safeer.tv

import android.net.Uri
import android.webkit.WebView

object UserScriptManager {

    /**
     * Stran, ki je ze sama temna (lasten temni videz - npr. speedtest.net), nasega temnega sloga ne
     * dobi: ta vsem vsebnikom vsili neprosojno ozadje in prekrije plasti, ki jih stran rise zadaj
     * (22. 9. 2026: gumb GO na speedtest.net je izginil). Slog za trenutek izklopimo, izmerimo
     * svetlost lastnega ozadja strani in ga pri temni strani odstranimo za vselej (oznaka na <html>).
     */
    private const val SAM_TEMEN_JS = """
        (function(){try{
          var s=document.getElementById('safeer-dark-mode-style'); if(!s) return;
          s.disabled=true;
          function svetlost(c){var m=(c||'').match(/[\d.]+/g); if(!m||m.length<3) return -1;
            if(m.length>3&&parseFloat(m[3])===0) return -1; return (0.2126*m[0]+0.7152*m[1]+0.0722*m[2])/255;}
          var l=svetlost(getComputedStyle(document.body).backgroundColor);
          if(l<0) l=svetlost(getComputedStyle(document.documentElement).backgroundColor);
          if(l>=0&&l<0.25){document.documentElement.setAttribute('data-safeer-sam-temen','1'); s.remove();}
          else s.disabled=false;
        }catch(e){}})();
    """

    /**
     * Temni slog vsili neprosojno ozadje vsem elementom z 'container', 'wrapper', 'view' ... v
     * imenu razreda. Predvajalniki (Bitmovin 'bmpui-ui-uicontainer', video.js, Shaka ...) imajo
     * nad videom prozoren sloj z gumbi; ta je dobil temno ozadje in prekril sliko. Pri zascitenem
     * (DRM) videu je bil to edini razlog za zvok brez slike (izmerjeno na TV 21. 10. 2026: cisti
     * WebView slika DA, z nasim slogom NE, z izjemo za predvajalnik DA). Zato vsako pravilo velja
     * samo zunaj korena predvajalnika, ki ga oznaci MEDIJ_KOREN_JS (pravila: [TemniSlogPravila]).
     */
    private val TEMNI_CSS: String by lazy {
        TemniSlogPravila.pretvoriTemniCss(DARK_MODE_AMOLED_CSS)
    }

    /**
     * Oznaci koren vsakega predvajalnika in morebitne prekrivne sloje (pravila: [TemniSlogPravila]).
     * Ponovi se ob 'loadedmetadata'/'play' (dogodka ne mehurcita, zato poslusamo v fazi zajema)
     * ter ob MutationObserverju; oznaka se odstrani, ko videa ni vec ali je izpraznjen (emptied).
     */
    private const val MEDIJ_KOREN_JS = TemniSlogPravila.MEDIJ_KOREN_JS

    private const val DARK_MODE_AMOLED_CSS = """
        /* 🌌 Safeer Universal Smart OLED Dark Theme */
        :root {
            color-scheme: dark !important;
        }
        html, body, #root, #app, [id*="root"], [id*="app"],
        main, article, section, [class*="content"], [class*="container"], [class*="wrapper"],
        [class*="layout"], [class*="page"], [class*="view"], [class*="main"], [class*="body"],
        [class*="theme"], [class*="grid"], [class*="row"], [class*="section"], [class*="list"],
        [class*="guide"], [class*="epg"], [class*="channel"], [class*="vod"], [class*="home"] {
            background-color: #0b0e14 !important;
            color: #e2e8f0 !important;
        }
        header, nav, [class*="header"], [class*="topbar"], [class*="nav-bar"], [class*="navbar"], [class*="navigation"], .header {
            background-color: #0f131c !important;
            color: #f8fafc !important;
            border-bottom: 1px solid #1e293b !important;
        }
        [class*="modal"], [class*="dialog"], [class*="popup"], [class*="overlay"], [class*="drawer"], [class*="sheet"] {
            background-color: #141824 !important;
            color: #f8fafc !important;
            border-color: #334155 !important;
        }
        [class*="card"], [class*="tile"], [class*="panel"], [class*="box"], [class*="item"] {
            background-color: #131722 !important;
            color: #e2e8f0 !important;
            border-color: #232a3b !important;
        }
        h1, h2, h3, h4, h5, h6, b, strong, th {
            color: #ffffff !important;
        }
        p, span, label, li, td, dt, dd {
            color: #cbd5e1 !important;
        }
        a, a * {
            color: #38bdf8 !important;
        }
        input, textarea, select {
            background-color: #1a1f2c !important;
            color: #ffffff !important;
            border: 1px solid #334155 !important;
        }
        /* Zaščiti video, slike, grafike, logotipe, hero pasice in ozadja pred brisanjem */
        img, video, canvas, svg, picture, [class*="poster"], [class*="thumb"], [class*="image"], [class*="photo"], [class*="avatar"], [class*="logo"], [class*="banner"] {
            filter: none !important;
            background-color: transparent !important;
        }
        /* YouTube / HTML5 predvajalnik ne sme dobiti črnega overlayja */
        .html5-video-player, .html5-video-container, ytd-player, ytm-player,
        #player, #movie_player, #player-container, #player-container-inner,
        [class*="html5-video"], video.html5-main-video, video.video-stream {
            background: transparent !important;
            background-color: transparent !important;
            opacity: 1 !important;
            visibility: visible !important;
        }
        video {
            background-color: transparent !important;
            opacity: 1 !important;
        }
    """

    private const val ANTI_POPUNDER_SHIELD_JS = """
        /* 🛡️ Safeer Anti-Popunder, Anti-Clickjacking & Streaming Shield Engine */
        (function() {
            if ((location.href || '').indexOf('youtube.com/tv') !== -1) return;
            if (window._safeer_popunder_shield_active) return;
            window._safeer_popunder_shield_active = true;

            /* 🚫 1. window.open pustimo pri miru.
               Prej smo ga tu zamenjali z laznim oknom. To je res ustavilo oglase, hkrati pa
               je pomenilo, da brskalnik cilja okna nikoli ne vidi - in prijava z Google,
               Facebook ali X ni mogla odpreti svojega okna. Zdaj o oknu odloca brskalnik
               sam, ko izve, KAM pelje (PrijavnaOkna + vratar v MainActivity): oglas se
               ustavi, se preden se karkoli nalozi, prijava pa gre skozi. */

            // 🚫 2. Zaščita pred ugrabitvijo top.location iz vdelanih okvirjev (iframes)
            try {
                if (window.top !== window.self) {
                    Object.defineProperty(window, 'top', {
                        get: function() { return window.self; },
                        set: function() {},
                        configurable: true
                    });
                    Object.defineProperty(window, 'parent', {
                        get: function() { return window.self; },
                        set: function() {},
                        configurable: true
                    });
                }
            } catch(e) {}

            // 🚫 3. Samodejno odstranjevanje lažnih opozoril, vsiljenih modalov in video oglasnih prekrivk
            function cleanAllAdOverlays() {
                try {
                    var adSelectors = [
                        '.reward-zone', '#reward-zone', '.fc-ab-root', '.adblock-overlay', '#adblock-modal',
                        '[class*="dating-popup"]', '[id*="dating-popup"]', '[class*="fake-download"]',
                        '.download-button-ad', 'div[class*="download-arrow"]',
                        '.adBlockContainer', 'div[class*="adSkip"]',
                        'a[class*="adLink"]', 'div[class*="adInformation"]', '.adInformation',
                        '.removeAds', 'a[href*="casino"]', '.topAd', '.bottomAd',
                        '.wideBanner', '.underPlayerAd', '.commercial-unit', '.ad-zone',
                        '[class*="ad-banner"]', '[class*="player-advertisement"]', '[id*="player-advertisement"]',
                        '.ad-banner-overlay', '.jw-ad-container', '.plyr__ad', '.vjs-ad', '.video-ad-overlay'
                    ].join(', ');
                    
                    var adElements = document.querySelectorAll(adSelectors);
                    adElements.forEach(function(el) {
                        try {
                            // Predvajalnika ne odstranimo nikoli: element z videom ali zvokom je predvajalnik (ali ga
                            // ovija), deli znotraj predvajalnika pa so njegovi - brez njih obstane (4. 10. 2026: stanje
                            // oglasa je razred na glavnem vsebniku predvajalnika, pravilo ga je ujelo in odstranilo).
                            if (el.querySelector('video, audio') || el.closest('.mgp_container')) return;
                            // Prazen vabni element (adsbox ...) ostane v strani (skrit s CSS): z njim strani preverjajo blokator.
                            if (!el.children.length && !(el.textContent || '').trim() && /adsbox|textads|text_ad|banner_ad|bannerad|ad-banner|pub_300x250/i.test(String(el.className || '') + ' ' + String(el.id || ''))) return;
                            el.remove();
                        } catch(e) {}
                    });

                    // Odstrani lažna sistemska opozorila (baterija poškodovana, virus zaznan)
                    var dialogs = document.querySelectorAll('[role="dialog"], [role="alertdialog"], .modal, .popup');
                    for (var i = 0; i < dialogs.length; i++) {
                        var d = dialogs[i];
                        var txt = (d.innerText || d.textContent || '').trim().toLowerCase();
                        if (txt.includes('battery damaged') || txt.includes('virus detected') || 
                            txt.includes('vpn recommended') || txt.includes('whatsapp za seks') ||
                            (txt.includes('disable your ad blocker') && txt.includes('disable'))) {
                            try { d.remove(); } catch(e) {}
                        }
                    }

                    // Odstrani oglasne iframe okvirje (srcdoc ali lebdeče overlay iframe-e)
                    var iframes = document.querySelectorAll('iframe');
                    for (var k = 0; k < iframes.length; k++) {
                        var ifr = iframes[k];
                        var src = (ifr.getAttribute('src') || ifr.src || '').toLowerCase();
                        var srcdoc = ifr.getAttribute('srcdoc');
                        var isFixed = false;
                        try {
                            var ifStyle = window.getComputedStyle(ifr);
                            if (ifStyle.position === 'fixed' || (ifStyle.position === 'absolute' && parseInt(ifStyle.zIndex, 10) > 20)) {
                                isFixed = true;
                            }
                        } catch(e) {}

                        if (srcdoc != null || src.includes('srcdoc') || (isFixed && !src.includes('embed') && !src.includes('player'))) {
                            ifr.remove();
                        }
                    }

                    // Odstrani nevidne prekrivne plasti (Invisible Click-Jacking Overlays)
                    var allFixed = document.querySelectorAll('div, a, span, button');
                    var winW = window.innerWidth || 1000;
                    var winH = window.innerHeight || 800;
                    for (var j = 0; j < allFixed.length; j++) {
                        var fx = allFixed[j];
                        try {
                            var style = window.getComputedStyle(fx);
                            if (style.position === 'fixed' || style.position === 'absolute') {
                                var z = parseInt(style.zIndex, 10) || 0;
                                var op = parseFloat(style.opacity);
                                var rect = fx.getBoundingClientRect();
                                if (z >= 99 && (op === 0 || style.visibility === 'hidden') && rect.width >= winW * 0.5 && rect.height >= winH * 0.5) {
                                    // Pravo okno (vloga dialoga, obrazec, predvajalnik) ni prevara. Vse ostalo
                                    // (tudi z besedilom ali gumbom - tako so narejene nevidne plasti za kraju klikov)
                                    // odstranimo sele, ce ostane nevidno vsaj 3 s: okno, ki se prikazuje z animacijo
                                    // od prosojnosti 0 (npr. potrditev starosti), je do takrat ze vidno.
                                    var praviDialog = fx.matches('[role="dialog"], [role="alertdialog"], [aria-modal="true"]') ||
                                        !!fx.querySelector('video, iframe, form, input, select, textarea, [role="dialog"], [role="alertdialog"]');
                                    if (praviDialog) {
                                        delete fx.dataset.safeerNevidno;
                                    } else {
                                        // Med animacijo (prikaz od prosojnosti 0) pocakamo dlje, a ne v nedogled:
                                        // vrtavka v nevidni plasti je ne sme varovati za vedno.
                                        var seAnimira = false;
                                        try { seAnimira = !!(fx.getAnimations && fx.getAnimations({ subtree: true }).length); } catch(e) {}
                                        var odkdaj = parseInt(fx.dataset.safeerNevidno || '0', 10);
                                        if (!odkdaj) fx.dataset.safeerNevidno = String(Date.now());
                                        else if (Date.now() - odkdaj > (seAnimira ? 10000 : 3000)) fx.remove();
                                    }
                                } else if (fx.dataset && fx.dataset.safeerNevidno) {
                                    // Postal je viden: stoparic ponastavimo (sicer bi ga kasnejsi kratek skrij odstranil takoj).
                                    delete fx.dataset.safeerNevidno;
                                }
                            }
                        } catch(e) {}
                    }
                } catch(e) {}
            }

            // ⚡ 4. Samodejno preskakovanje video oglasov (Instant Video Ad Skipper)
            function autoSkipVideoAds() {
                try {
                    // Klikni gumb za preskok oglasa takoj ko se pojavi
                    var skipButtons = document.querySelectorAll(
                        '.videoAdUiSkipButton, .mgp_skipAdButton, .mgp_adSkip, .mgp_adRollSkipButton, [class*="skipAd"], ' +
                        '[class*="SkipAd"], [class*="adSkip"], [class*="ad-skip"], .video-ad-skip, ' +
                        'button[class*="skip-ad"], .skip-button, .ad-skip-button'
                    );
                    skipButtons.forEach(function(btn) {
                        if (btn && (btn.offsetWidth > 0 || btn.offsetHeight > 0)) {
                            try { btn.click(); } catch(_) {}
                        }
                    });

                    // Če teče oglasni video posnetek na spletnih straneh (NE na YouTube, kjer deluje namenski YouTube Freedom)
                    if (location.hostname.indexOf('youtube.com') === -1) {
                        var isAdActive = document.querySelector('.mgp_adPlaying, [class*="adPlaying"]');
                        if (isAdActive) {
                            var adVideos = document.querySelectorAll('.mgp_adContainer video, .ad-container video, video.ad-video');
                            adVideos.forEach(function(v) {
                                if (v && !v.paused) {
                                    if (isFinite(v.duration) && v.duration > 0) {
                                        try { v.currentTime = v.duration; } catch(_) {}
                                    }
                                    try { v.playbackRate = 16.0; } catch(_) {}
                                    try { v.muted = true; } catch(_) {}
                                }
                            });
                        }
                    }
                } catch(e) {}
            }

            // 🚫 5. Blokada klikov na zunanje oglasne povezave
            document.addEventListener('click', function(e) {
                var target = e.target;
                var a = target.closest ? target.closest('a') : null;
                if (a && a.href) {
                    var h = a.href.toLowerCase();
                    if (h.includes('doubleclick') || h.includes('googleads') || h.includes('monetag') ||
                        h.includes('onclick') || h.includes('adsterra') || h.includes('popads') ||
                        h.includes('popcash') || h.includes('hilltop') || h.includes('propu.sh') ||
                        h.includes('highperformance') || h.includes('deloplen') || h.includes('20bet') ||
                        h.includes('1xbet') || h.includes('casino') || h.includes('pussing') ||
                        h.includes('effectivegate') || h.includes('dating') || h.includes('stripchat')) {
                        e.preventDefault();
                        e.stopImmediatePropagation();
                        a.remove();
                    }
                }
            }, true);

            // Zagon čistilcev in samodejnega preskakovanja
            cleanAllAdOverlays();
            autoSkipVideoAds();
            setInterval(function() {
                cleanAllAdOverlays();
                autoSkipVideoAds();
            }, 200);

            var observer = new MutationObserver(function() {
                cleanAllAdOverlays();
                autoSkipVideoAds();
            });
            if (document.body) {
                observer.observe(document.body, { childList: true, subtree: true });
            } else {
                document.addEventListener('DOMContentLoaded', function() {
                    if (document.body) observer.observe(document.body, { childList: true, subtree: true });
                });
            }
        })();
    """

    /**
     * Zapiranje vsiljenih oken na YouTubu (lastnik 20. 12. 2026: Deli je skocil na domaco stran). Okno Deli doda v
     * zgodovino #bottom-sheet in ima dva gumba Zapri; vsak klik je korak nazaj, zato je zanka, ki je kliknila vse, sla mimo
     * videa. Okno, odprto ob uporabnikovem dotiku, ostane; drugo zapremo z enim klikom. Preizkus: tests/yt_vsiljena_okna_test.js.
     */
    private const val YT_VSILJENA_OKNA_JS = """
        (function() {
            if (window.__safeerZapriVsiljena) return;
            var OKNO = 'bottom-sheet-container, ytm-bottom-sheet-renderer, ytm-engagement-panel-section-list-renderer, [role="dialog"]';
            var UPORABNIKOVO_MS = 3000;
            var PONOVNO_MS = 5000;
            var zadnjiDotik = -Infinity;
            var znana = [];
            // Dotik povezave (sličica videa) ne odpira okna: miks, ki se odpre ob novem videu, je vsiljen.
            function dotik(e) {
                if (e && e.isTrusted === false) return;
                try { if (e && e.target && e.target.closest && e.target.closest('a[href]')) return; } catch (_) {}
                zadnjiDotik = Date.now();
            }
            // Samo dotik: tipkanje (iskalnik YouTuba) okna Deli ne odpre in vsiljenega ne sme varovati.
            ['pointerdown', 'touchstart'].forEach(function(ime) { window.addEventListener(ime, dotik, true); });
            window.__safeerZapriVsiljena = function(gumbi) {
                var zdaj = Date.now(), trenutna = [], kliknjeno = false;
                for (var i = 0; i < gumbi.length; i++) {
                    var b = gumbi[i], el = b;
                    try { el = (b.closest && b.closest(OKNO)) || b; } catch (_) {}
                    var z = null;
                    for (var j = 0; j < znana.length; j++) if (znana[j].el === el) { z = znana[j]; break; }
                    if (!z) { z = { el: el, prvic: zdaj, zaprto: 0 }; znana.push(z); }
                    if (trenutna.indexOf(z) === -1) trenutna.push(z);
                    var poDotiku = z.prvic - zadnjiDotik;
                    if (poDotiku >= 0 && poDotiku <= UPORABNIKOVO_MS) continue;
                    if (kliknjeno || zdaj - z.zaprto < PONOVNO_MS) continue;
                    z.zaprto = zdaj;
                    kliknjeno = true;   // najvec en klik (en korak nazaj) na obhod
                    try { b.click(); } catch (_) {}
                }
                znana = trenutna;
            };
        })();
    """

    /**
     * WebView na dotik odklene <video> samo s play() med pravim dotikom; YouTube na sveze odprti strani video zazene sam, zato
     * element ostane zaklenjen in se po pavzi (predaja glasbi v ozadju) brez dotika ne zazene vec (OnePlus 9, 20. 12. 2026:
     * NotAllowedError). Po pravem dotiku (4,5 s, dokler dotik velja) poklicemo play() na videu, ki igra ali se je ravno
     * zagnal: vidno se nic ne spremeni, element pa je odklenjen. Ustavljenega ne zazenemo. Preizkus: tests/yt_odklep_videa_test.js.
     * Meja: video, ki se zazene vec kot 4,5 s po dotiku (pocasna povezava) ali brez dotika, ostane zaklenjen (dotik velja ~5 s).
     */
    private const val YT_ODKLEP_VIDEA_JS = """(function(){if(window.__safeerOdklepVidea)return;window.__safeerOdklepVidea=1;var dotik=0;function odkleni(v){try{var r=v.play();if(r&&r.catch)r.catch(function(){});}catch(e){}}window.addEventListener('pointerup',function(e){if(!e||!e.isTrusted)return;dotik=Date.now();var v=document.querySelector('video');if(v&&!v.paused)odkleni(v);},true);document.addEventListener('playing',function(e){var v=e&&e.target;if(v&&v.tagName==='VIDEO'&&dotik&&Date.now()-dotik<4500)odkleni(v);},true);})();
"""

    private const val YOUTUBE_FREEDOM_MOBILE_JS = YT_VSILJENA_OKNA_JS + YT_ODKLEP_VIDEA_JS + """
        (function initYouTubeFreedomAgent() {
            // Samo na YouTubu. Prej se je pomocnik zagnal na vsaki strani in tam po nepotrebnem
            // odpiral povezave do Googlovih streznikov ter vrtel nadzorno zanko.
            var gost = (location.hostname || '').toLowerCase();
            var jeYt = gost === 'youtube.com' || gost.indexOf('.youtube.com') !== -1 ||
                       gost === 'youtu.be' || gost.indexOf('.youtube-nocookie.com') !== -1;
            if (!jeYt) return;
            if ((location.href || '').indexOf('youtube.com/tv') !== -1) return;
            if (window._safeer_yt_agent_installed) return;
            window._safeer_yt_agent_installed = true;

            // Ali se zdaj predvaja oglas? Brez te funkcije je nadzorna zanka padla ze v prvem obratu.
            function playerHasAd() {
                try {
                    var predvajalnik = document.querySelector('#movie_player, .html5-video-player');
                    if (predvajalnik && predvajalnik.classList &&
                        (predvajalnik.classList.contains('ad-showing') ||
                         predvajalnik.classList.contains('ad-interrupting'))) {
                        return true;
                    }
                    return !!document.querySelector(
                        '.ytp-ad-player-overlay, .ytp-ad-preview-text, .ytp-ad-duration-remaining, ' +
                        '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, ytm-ad-slot-renderer, ' +
                        '.video-ads .ad-showing'
                    );
                } catch (e) {
                    return false;
                }
            }

            // 🧠 Safeer YouTube Instant Song Accelerator & Track Transition Agent
            var ytAgent = {
                lastHref: location.href,
                lastTriggerTime: 0,
                initialPlayDone: false,
                
                init: function() {
                    this.injectPerformanceHints();
                    this.startSupervision();
                },

                // Pospeši povezovanje z Googlovimi video strežniki (Preconnect & DNS-prefetch)
                injectPerformanceHints: function() {
                    try {
                        var preconnects = [
                            'https://googlevideo.com',
                            'https://i.ytimg.com',
                            'https://yt3.ggpht.com',
                            'https://m.youtube.com',
                            'https://www.youtube.com',
                            'https://youtubei.googleapis.com',
                            'https://jnn-pa.googleapis.com'
                        ];
                        preconnects.forEach(function(url) {
                            var link = document.createElement('link');
                            link.rel = 'preconnect';
                            link.href = url;
                            link.crossOrigin = 'anonymous';
                            document.head.appendChild(link);

                            var dnsLink = document.createElement('link');
                            dnsLink.rel = 'dns-prefetch';
                            dnsLink.href = url;
                            document.head.appendChild(dnsLink);
                        });
                    } catch(e) {}
                },

                // ⚡ Bliskovito pospeši predvajanje nove skladbe brez zakasnitev
                boostPlayback: function() {
                    try {
                        var isWatchPage = location.pathname.indexOf('/watch') !== -1 || location.pathname.indexOf('/shorts') !== -1;
                        if (!isWatchPage) return;

                        // 🔄 Zaznaj zamenjavo pesmi (New Song Transition) in hipno ponastavi stanje
                        if (location.href !== this.lastHref) {
                            this.lastHref = location.href;
                            this.initialPlayDone = false;
                            this.lastTriggerTime = 0;
                            var v = document.querySelector('video');
                            if (v) {
                                v._safeer_user_paused = false;
                                v.preload = 'auto';
                                try { v.play().catch(function() {}); } catch(_) {}
                            }
                        }

                        var video = document.querySelector('video');
                        var moviePlayer = document.getElementById('movie_player') ||
                                          document.querySelector('.html5-video-player');

                        var now = Date.now();

                        // 🚀 Enkraten zagon predvajanja ob začetku nove skladbe (brez motenja predvajalnika)
                        if ((!video || (video.paused && !video._safeer_user_paused)) && !this.initialPlayDone) {
                            if (now - this.lastTriggerTime > 250) {
                                this.lastTriggerTime = now;
                                if (video) {
                                    try { video.play().catch(function() {}); } catch(_) {}
                                }
                                if (moviePlayer && typeof moviePlayer.playVideo === 'function') {
                                    try { moviePlayer.playVideo(); } catch(_) {}
                                }
                                var playTriggers = document.querySelectorAll(
                                    '.ytp-large-play-button, .ytp-cued-thumbnail-overlay, .ytp-cued-thumbnail-overlay-image, ' +
                                    'button.ytp-play-button[aria-label*="Predvajaj"], button.ytp-play-button[aria-label*="Play"], ' +
                                    'div.player-container, #player-control-container, ytm-player-microformat-renderer'
                                );
                                for (var t = 0; t < playTriggers.length; t++) {
                                    try {
                                        playTriggers[t].dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
                                        playTriggers[t].click();
                                    } catch(_) {}
                                }
                            }
                        }

                        if (video && !video.paused && video.currentTime > 0.5) {
                            this.initialPlayDone = true;
                        }

                        if (!video) return;

                        video.preload = 'auto';
                        video.setAttribute('playsinline', 'true');
                        video.setAttribute('webkit-playsinline', 'true');

                        if (!video._safeer_instant_hooks) {
                            video._safeer_instant_hooks = true;
                            var onMediaReady = function() {
                                if (!video._safeer_user_paused && video.paused) {
                                    try { video.play().catch(function() {}); } catch(_) {}
                                }
                            };
                            video.addEventListener('loadstart', onMediaReady);
                            video.addEventListener('loadedmetadata', onMediaReady);
                            video.addEventListener('canplay', onMediaReady);
                            video.addEventListener('canplaythrough', onMediaReady);
                            video.addEventListener('pause', function() {
                                // Brskalnik je predvajanje ravnokar vzel nazaj od GlasbaStoritev (MainActivity.prevzemiOdGlasbe):
                                // nasa pavza ob odhodu ni uporabnikova.
                                if (Date.now() < (window.__safeerPrevzemDo || 0)) return;
                                if (!video.ended && video.readyState >= 2 && location.href === ytAgent.lastHref) {
                                    video._safeer_user_paused = true;
                                }
                            });
                            video.addEventListener('play', function() {
                                video._safeer_user_paused = false;
                            });
                        }

                        var isAd = false;
                        if (moviePlayer && moviePlayer.classList) {
                            isAd = moviePlayer.classList.contains('ad-showing') ||
                                   moviePlayer.classList.contains('ad-interrupting');
                        }

                        // 🚫 Takojšen preskok oglasa v 0s
                        if (isAd) {
                            video.muted = true;
                            // Samo nalozen oglas: cas, nastavljen pred nalaganjem, velja za NASLEDNJI vir - posnetek se je
                            // po blokiranem oglasu zato zacel pri njegovi dolzini (pri 6. sekundi, izmerjeno 4. 10. 2026).
                            if (video.readyState >= 1 && isFinite(video.duration) && video.duration > 0) {
                                video.currentTime = video.duration;
                            }
                            video.playbackRate = 16.0;
                            if (moviePlayer && typeof moviePlayer.skipAd === 'function') {
                                try { moviePlayer.skipAd(); } catch(_) {}
                            }
                        } else {
                            // ✅ Normalna skladba: povrni hitrost in vklopi zvok
                            if (video.playbackRate > 2.0) {
                                video.playbackRate = 1.0;
                                video.muted = false;
                            }
                            if (video.muted) {
                                video.muted = false;
                            }
                            if (video.volume < 1.0) {
                                video.volume = 1.0;
                            }

                            // 🚀 Bliskovit vžig skladbe (samo ko je naložen medpomnilnik readyState >= 3 za preprečevanje zatikanja)
                            if (video.paused && !video.ended && !video._safeer_user_paused && video.readyState >= 3) {
                                var playPromise = video.play();
                                if (playPromise !== undefined) {
                                    playPromise.catch(function() {});
                                }
                            }
                        }

                        // 🎯 Preskok oglasnih gumbov
                        var skipBtn = document.querySelector(
                            '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, ' +
                            '.ytp-ad-overlay-close-button, button.ytp-ad-skip-button-text, ' +
                            '.ytp-ad-skip-button-slot button, [id^="skip-button"], ' +
                            'button[aria-label*="Preskoči"], button[aria-label*="Skip"], ' +
                            'button[aria-label*="berspringen"], button[aria-label*="Saltar"], ' +
                            'button[aria-label*="Omitir"], button[aria-label*="Ignorer"], ' +
                            'button[aria-label*="Passer"], button[aria-label*="Salta"]'
                        );
                        if (skipBtn) skipBtn.click();

                        // 🔊 Vklop zvoka in takojšen izbris Mute gumba
                        var unmuteBtns = document.querySelectorAll(
                            '.ytp-unmute, .ytp-unmute-inner, .ytp-unmute-animated, .ytp-unmute-box, ' +
                            'button[aria-label*="Vklopite zvok"], button[aria-label*="Unmute"]'
                        );
                        for (var u = 0; u < unmuteBtns.length; u++) {
                            try { unmuteBtns[u].click(); unmuteBtns[u].remove(); } catch(_) {}
                        }

                    } catch(e) {}
                },

                // 🛡️ Samodejno zdravljenje napak
                healErrors: function() {
                    try {
                        var isWatchPage = location.pathname.indexOf('/watch') !== -1 || location.pathname.indexOf('/shorts') !== -1;
                        if (!isWatchPage) return;

                        var errorContainer = document.querySelector('.ytp-error, .yt-playability-error-supported-renderers, ytm-player-error-message-renderer');
                        var retryBtn = document.querySelector('button[aria-label*="znova"], button[aria-label*="retry"], .ytp-error-content button, ytm-player-error-message-renderer button');

                        if (errorContainer || retryBtn) {
                            if (retryBtn) {
                                retryBtn.click();
                            }
                        }

                        // Odstrani gumb "Odpri aplikacijo", promocije aplikacije in modalna okna
                        var appPromos = document.querySelectorAll(
                            'ytm-open-app-button, ytm-app-promo-renderer, ytm-mealbar-promo-renderer, ytm-upsell-dialog-renderer, ' +
                            '.topbar-action-buttons, button[aria-label*="Odpri aplikacijo"], button[aria-label*="Open app"], ' +
                            '[aria-label*="Odpri"], [aria-label*="Open in app"]'
                        );
                        for (var p = 0; p < appPromos.length; p++) {
                            try { appPromos[p].style.display = 'none'; appPromos[p].remove(); } catch(_) {}
                        }

                        // 🚫 Samodejno zapri vsiljena pojavna okna seznamov predvajanja / miksov
                        var playlistCloseBtns = document.querySelectorAll(
                            'ytm-engagement-panel-section-list-renderer button.header-close-button, ' +
                            'ytm-engagement-panel-section-list-renderer button[aria-label*="Zapri"], ' +
                            'ytm-engagement-panel-section-list-renderer button[aria-label*="Close"], ' +
                            'ytm-bottom-sheet-renderer button.bottom-sheet-layout-close-button, ' +
                            'button[aria-label*="Zapri"], button[aria-label*="Close panel"], ' +
                            'button[aria-label*="Schlie"], button[aria-label*="Cerrar"], ' +
                            'button[aria-label*="Fermer"], button[aria-label*="Chiudi"], ' +
                            '.bottom-sheet-layout-close-button, .header-close-button, .panel-header-close-button'
                        );
                        // Ne vsak gumb: okno, ki ga je odprl uporabnik (Deli), ostane; vsiljeno zapremo z enim klikom.
                        if (window.__safeerZapriVsiljena) window.__safeerZapriVsiljena(playlistCloseBtns);

                        // 🚫 Odstrani zatemnitev in zameglitev videa
                        var backdrops = document.querySelectorAll('.engagement-panel-backdrop, ytm-bottom-sheet-renderer.backdrop');
                        for (var bd = 0; bd < backdrops.length; bd++) {
                            try {
                                backdrops[bd].style.display = 'none';
                                backdrops[bd].style.opacity = '0';
                                backdrops[bd].style.pointerEvents = 'none';
                            } catch(_) {}
                        }
                    } catch(e) {}
                },

                // Stalni prilagodljivi nadzorni cikel agenta (250ms ob oglasih, 1500ms med nemotenim predvajanjem)
                startSupervision: function() {
                    var self = this;
                    var _supervisorTimer = null;

                    function runSupervisorCycle() {
                        self.boostPlayback();
                        self.healErrors();

                        var video = document.querySelector('video');
                        var isAd = playerHasAd();
                        var isSmoothPlaying = video && !video.paused && video.readyState >= 3 && !isAd;
                        var nextInterval = (isAd || !self.initialPlayDone) ? 250 : (isSmoothPlaying ? 1500 : 350);
                        scheduleNextCycle(nextInterval);
                    }

                    function scheduleNextCycle(intervalMs) {
                        if (_supervisorTimer) clearTimeout(_supervisorTimer);
                        _supervisorTimer = setTimeout(runSupervisorCycle, intervalMs);
                    }
                    self._scheduleNextCycle = scheduleNextCycle;

                    scheduleNextCycle(250);

                    window.addEventListener('yt-navigate-start', function() {
                        self.lastTriggerTime = 0;
                        self.initialPlayDone = false;
                        var v = document.querySelector('video');
                        if (v) {
                            v._safeer_user_paused = false;
                            v.preload = 'auto';
                        }
                        scheduleNextCycle(150);
                    });
                    window.addEventListener('yt-navigate-finish', function() { scheduleNextCycle(150); });
                    window.addEventListener('yt-page-data-updated', function() { scheduleNextCycle(200); });
                    window.addEventListener('popstate', function() { scheduleNextCycle(150); });
                    document.addEventListener('DOMContentLoaded', function() { scheduleNextCycle(200); });
                }
            };

            ytAgent.init();
        })();
    """

    private const val BACKGROUND_PLAYBACK_JS = """
        /* 🎵 Safeer Browser Background Audio & Lock-Screen Playback Engine */
        (function() {
            if ((location.href || '').indexOf('youtube.com/tv') !== -1) return;
            if (window._safeer_bg_playback_installed) return;
            window._safeer_bg_playback_installed = true;

            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                Object.defineProperty(document, 'webkitHidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'webkitVisibilityState', { get: function() { return 'visible'; }, configurable: true });
                Object.defineProperty(document, 'hasFocus', { value: function() { return true; }, configurable: true });
            } catch(e) {}

            var stopEvents = ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'blur', 'focusout'];
            for (var i = 0; i < stopEvents.length; i++) {
                (function(name) {
                    window.addEventListener(name, function(e) {
                        e.stopImmediatePropagation();
                    }, true);
                    document.addEventListener(name, function(e) {
                        e.stopImmediatePropagation();
                    }, true);
                })(stopEvents[i]);
            }

            var origPause = HTMLMediaElement.prototype.pause;
            var origPlay = HTMLMediaElement.prototype.play;

            var lastUserInteractionTime = Date.now();
            var userExplicitlyPaused = false;
            var lastBgHref = location.href;

            var userActionEvents = ['click', 'touchstart', 'touchend', 'pointerdown', 'pointerup', 'keydown'];
            for (var u = 0; u < userActionEvents.length; u++) {
                window.addEventListener(userActionEvents[u], function() {
                    lastUserInteractionTime = Date.now();
                }, true);
            }

            HTMLMediaElement.prototype.pause = function() {
                if (window._safeer_app_bg) {
                    return origPause.apply(this, arguments);
                }
                var elapsed = Date.now() - lastUserInteractionTime;
                // Če se menja pesem ali je video končan, dovoli naravno pavzo za zagon nove skladbe
                if (location.href !== lastBgHref || this.ended || this.readyState < 2 || (isFinite(this.duration) && this.duration > 0 && Math.abs(this.currentTime - this.duration) < 1.0)) {
                    lastBgHref = location.href;
                    return origPause.apply(this, arguments);
                }
                // Če je pavza sprožena brez neposrednega klika uporabnika, jo ignoriraj za predvajanje v ozadju
                if (elapsed > 800) {
                    return;
                }
                userExplicitlyPaused = true;
                return origPause.apply(this, arguments);
            };

            HTMLMediaElement.prototype.play = function() {
                userExplicitlyPaused = false;
                lastBgHref = location.href;
                return origPlay.apply(this, arguments);
            };

            function hookPlayerObject() {
                var player = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                if (player && !player._safeer_bg_hooked) {
                    player._safeer_bg_hooked = true;
                    var origPauseVideo = player.pauseVideo;
                    if (typeof origPauseVideo === 'function') {
                        player.pauseVideo = function() {
                            var elapsed = Date.now() - lastUserInteractionTime;
                            var v = document.querySelector('video');
                            if (location.href !== lastBgHref || (v && (v.ended || v.readyState < 2 || (isFinite(v.duration) && v.duration > 0 && Math.abs(v.currentTime - v.duration) < 1.0)))) {
                                lastBgHref = location.href;
                                return origPauseVideo.apply(this, arguments);
                            }
                            if (elapsed > 800) {
                                return;
                            }
                            userExplicitlyPaused = true;
                            return origPauseVideo.apply(this, arguments);
                        };
                    }
                }
            }

            if ('mediaSession' in navigator) {
                try {
                    navigator.mediaSession.playbackState = 'playing';
                    navigator.mediaSession.setActionHandler('pause', function() {
                        userExplicitlyPaused = true;
                        var v = document.querySelector('video');
                        if (v) origPause.call(v);
                    });
                    navigator.mediaSession.setActionHandler('play', function() {
                        userExplicitlyPaused = false;
                        var v = document.querySelector('video');
                        if (v) origPlay.call(v);
                    });
                } catch(e) {}
            }

            // Stalni nadzornik za neprekinjeno predvajanje v ozadju
            setInterval(function() {
                if (window._safeer_app_bg || document.hidden) return;
                hookPlayerObject();
                var video = document.querySelector('video');
                if (video && video.paused && !video.ended && !userExplicitlyPaused && video.readyState >= 2) {
                    video.play().catch(function() {});
                }
            }, 500);
        })();
    """

    const val GPC_AND_DNT_JS = """
        /* 🔒 Safeer Global Privacy Control (GPC) & Do Not Track (DNT) W3C Engine */
        (function() {
            if (window._safeer_gpc_active) return;
            window._safeer_gpc_active = true;
            var gpcProp = { value: true, writable: false, configurable: false, enumerable: true };
            var dntProp = { value: '1', writable: false, configurable: false, enumerable: true };
            try {
                Object.defineProperty(navigator, 'globalPrivacyControl', gpcProp);
                Object.defineProperty(navigator, 'doNotTrack', dntProp);
                if (window.Navigator && window.Navigator.prototype) {
                    Object.defineProperty(window.Navigator.prototype, 'globalPrivacyControl', gpcProp);
                    Object.defineProperty(window.Navigator.prototype, 'doNotTrack', dntProp);
                }
            } catch(e) {}
        })();
    """

    const val FORCE_UNMUTE_JS = """
        (function() {
            if (window._safeer_force_unmute) return;
            var host = (location.hostname || '').toLowerCase();
            var href = (location.href || '').toLowerCase();
            if (href.indexOf('youtube.com/tv') !== -1) return;
            if (href.indexOf('brave_home') !== -1 || href.indexOf('/splet/splet.html') !== -1) return;
            window._safeer_force_unmute = true;

            function lockEl(v) {
                if (!v || v._safeer_audio_lock) return;
                if (v.readyState < 2) return;
                v._safeer_audio_lock = true;
                try { v.defaultMuted = false; } catch (e0) {}
                try { v.removeAttribute('muted'); } catch (e1) {}
                try {
                    var desc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'muted');
                    try { if (desc && desc.set) desc.set.call(v, false); else v.muted = false; } catch (e2) {}
                    Object.defineProperty(v, 'muted', {
                        configurable: true,
                        get: function() { return false; },
                        set: function() {
                            try { if (desc && desc.set) desc.set.call(v, false); } catch (e3) {}
                        }
                    });
                } catch (e4) {
                    try { v.muted = false; } catch (e5) {}
                }
                try { if (v.volume < 0.15) v.volume = 1.0; } catch (e6) {}
            }

            function sweep() {
                try {
                    var vids = document.querySelectorAll('video, audio');
                    for (var i = 0; i < vids.length; i++) {
                        var v = vids[i];
                        if (!v || v.ended || v.paused || v.readyState < 2) continue;
                        lockEl(v);
                    }
                } catch (eSw) {}
            }

            document.addEventListener('playing', function(ev) { lockEl(ev.target); }, true);
            setInterval(sweep, 1200);
        })();
    """

    private const val MOBILE_MEDIA_AUDIO_JS = """
        (function() {
            try {
                var vids = document.querySelectorAll('video, audio');
                for (var i = 0; i < vids.length; i++) {
                    var v = vids[i];
                    v.muted = false;
                    v.defaultMuted = false;
                    v.volume = 1.0;
                    v.setAttribute('playsinline', 'true');
                    v.setAttribute('webkit-playsinline', 'true');
                }
            } catch(e) {}
        })();
    """

    @Volatile
    private var cachedTvSpatialJs: String? = null
    @Volatile
    private var cachedSiteAgentJs: String? = null
    @Volatile
    private var cachedFacebookJs: String? = null
    @Volatile
    private var cachedYoutubeZacetekJs: String? = null

    /**
     * Vbrizgane skripte hranimo v pomnilniku, ker jih beremo ob vsaki strani. Ko sistemu
     * zmanjkuje pomnilnika, jih izpustimo - naslednjic se preberejo iz aplikacije.
     */
    fun sprostiPredpomnilnik() {
        cachedTvSpatialJs = null
        cachedSiteAgentJs = null
        cachedFacebookJs = null
        cachedYoutubeZacetekJs = null
        cachedProtiAdblockJs = null
    }

    /**
     * Skripta za YouTube, ki mora teci pred skriptami strani (assets/youtube_zacetek.js): odgovor predvajalnika brez
     * oglasov in prehod na drug posnetek kot nova stran. Pogled jo registrira ob zacetku dokumenta; "" = ni je.
     */
    @Volatile private var cachedProtiAdblockJs: String? = null

    /** Splosna zascita pred zaznavanjem blokatorja (assets/protiadblock.js): ob zacetku dokumenta, za vse spletne strani enako. "" = ni je. */
    fun protiAdblockJs(context: android.content.Context): String {
        cachedProtiAdblockJs?.let { return it }
        val js = try {
            context.assets.open("protiadblock.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) { "" }
        cachedProtiAdblockJs = js
        return js
    }

    fun youtubeZacetekJs(context: android.content.Context): String {
        cachedYoutubeZacetekJs?.let { return it }
        val js = try {
            context.assets.open("youtube_zacetek.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) { "" }
        cachedYoutubeZacetekJs = js
        return js
    }

    private fun assetJs(webView: WebView, name: String, cache: () -> String?, store: (String) -> Unit): String {
        cache()?.let { return it }
        val js = webView.context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
        store(js)
        return js
    }

    private fun facebookJs(webView: WebView): String {
        return assetJs(webView, "site_facebook.js", { cachedFacebookJs }, { cachedFacebookJs = it })
    }

    fun isFacebookUrl(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        val host = try { Uri.parse(url).host?.lowercase()?.trim() ?: "" } catch (_: Exception) { "" }
        return host == "facebook.com" || host.endsWith(".facebook.com")
    }

    private fun siteAgentJs(webView: WebView): String {
        return assetJs(webView, "site_agent.js", { cachedSiteAgentJs }, { cachedSiteAgentJs = it })
    }

    /**
     * Odlocitev, ali na naslovu tece skript za fokus; nastavi lupina brskalnika (pozna nacin kazalca in zapomnjene izbire).
     * null = ni odlocitve (staro vedenje: skript povsod). Lupina jo ob uniceni dejavnosti vrne na null.
     */
    @Volatile var skriptZaFokus: ((String) -> Boolean)? = null

    /** Vbrizg skripta za fokus v ze nalozeno stran (uporabnik je na strani s kazalcem preklopil na puscice). */
    fun vbrizgajFokusZdaj(webView: WebView) {
        val naslov = webView.url ?: return
        if (isGoogleDomain(naslov) || AbStikala.stikala.spatialIzklop) return
        if (PdfPregledovalnik.jePregledovalnik(naslov)) return   // pregledovalnik PDF ima lastne tipke (CodeRabbit)
        if ((webView as? ChromiumEngineView)?.dotik ?: ChromiumEngineView.naDotik(webView.context)) return
        webView.evaluateJavascript(tvSpatialJs(webView), null)
    }

    private fun tvSpatialJs(webView: WebView): String {
        // Zeton dotika (SpletVarnostPravila.zetonVelja) gre samo v besedilo skripta glavnega okvirja. V predpomnilniku je
        // predloga BREZ zetona; zeton pogleda za trenutno stran se vstavi ob vsakem vbrizgu (pregled 3. 11. 2026).
        val predloga = cachedTvSpatialJs
            ?: webView.context.assets.open("tv_spatial.js").bufferedReader(Charsets.UTF_8).use { it.readText() }.also { cachedTvSpatialJs = it }
        val zeton = (webView as? ChromiumEngineView)?.zetonDotika ?: return predloga
        // webView je tu ze ChromiumEngineView (pametna pretvorba po vrstici zgoraj).
        val izvirniki = webView.izvirnikiRegistrirani
        // Neodvisni pregled 5. 11. 2026: nakljucni del imen izvirnikov (pogled) in izvozov (stran).
        // Tretji neodvisni pregled 5. 11. 2026 (N8): nonce prejsnje strani - ziva kopija v istem dokumentu prepreci drugo.
        return SpletVarnostPravila.vstaviPrejsnjiNonce(SpletVarnostPravila.vstaviNonce(
            SpletVarnostPravila.vstaviIzvirnike(SpletVarnostPravila.vstaviZeton(predloga, zeton), izvirniki),
            webView.nonceIzvirnikov, webView.nonceIzvozov
        ), webView.nonceIzvozovPrej, webView.nonceIzvirnikovPrej.ifEmpty { webView.nonceIzvirnikov })
    }

    private const val YOUTUBE_TV_LEANBACK_JS = """
        (function initYouTubeTvLeanback() {
            if ((location.href || '').indexOf('youtube.com/tv') === -1) return;
            if (window._safeer_yt_tv_leanback) return;
            window._safeer_yt_tv_leanback = true;

            try {
                var preconnects = [
                    'https://googlevideo.com',
                    'https://i.ytimg.com',
                    'https://yt3.ggpht.com',
                    'https://www.youtube.com',
                    'https://youtubei.googleapis.com',
                    'https://jnn-pa.googleapis.com'
                ];
                preconnects.forEach(function(url) {
                    var link = document.createElement('link');
                    link.rel = 'preconnect';
                    link.href = url;
                    link.crossOrigin = 'anonymous';
                    document.head.appendChild(link);

                    var dnsLink = document.createElement('link');
                    dnsLink.rel = 'dns-prefetch';
                    dnsLink.href = url;
                    document.head.appendChild(dnsLink);
                });
            } catch(e) {}

            function isAdNode(item) {
                if (!item || typeof item !== 'object') return false;
                return !!(item.adSlotRenderer || item.promotedVideoRenderer || item.inFeedAdLayoutRenderer ||
                    item.promotedSparklesWebRenderer || item.promotedSparklesTextRenderer ||
                    item.promotedSparklesRenderer || item.displayAdRenderer || item.mastheadAdRenderer ||
                    item.houseAdRenderer || item.adVideoEndRenderer || item.promotedItemRenderer ||
                    item.bannerPromoRenderer || item.adInfoRenderer || item.instreamVideoAdRenderer ||
                    item.playerLegacyDesktopWatchAdsRenderer);
            }

            function tileLooksSponsored(tile) {
                if (!tile || typeof tile !== 'object') return false;
                try {
                    var style = (tile.style || '') + '';
                    if (style.toUpperCase().indexOf('SPONSOR') !== -1) return true;
                    var blob = JSON.stringify(tile.metadata || tile.header || {}).toLowerCase();
                    if (blob.indexOf('sponzorirano') !== -1 || blob.indexOf('sponsored') !== -1) return true;
                } catch (e) {}
                return false;
            }

            function stripAds(obj, depth) {
                if (!obj || typeof obj !== 'object' || depth > 36) return obj;
                if (Array.isArray(obj)) {
                    for (var i = obj.length - 1; i >= 0; i--) {
                        var item = obj[i];
                        if (item && typeof item === 'object') {
                            if (isAdNode(item) || (item.tileRenderer && tileLooksSponsored(item.tileRenderer))) {
                                obj.splice(i, 1);
                                continue;
                            }
                            stripAds(item, depth + 1);
                        }
                    }
                    return obj;
                }
                if (obj.adPlacements) obj.adPlacements = [];
                if (obj.adSlots) obj.adSlots = [];
                if (obj.playerAds) obj.playerAds = [];
                if (obj.adBreaks) obj.adBreaks = [];
                try { delete obj.adBreakHeartbeatParams; } catch (e) {}
                if (obj.playbackTracking && typeof obj.playbackTracking === 'object') {
                    try {
                        delete obj.playbackTracking.videostatsPlaybackUrl;
                        delete obj.playbackTracking.videostatsDelayplayUrl;
                        delete obj.playbackTracking.videostatsWatchtimeUrl;
                        delete obj.playbackTracking.ptrackingUrl;
                        delete obj.playbackTracking.qoeUrl;
                        delete obj.playbackTracking.atrUrl;
                    } catch(eTr) {}
                }
                var keys = Object.keys(obj);
                for (var k = 0; k < keys.length; k++) {
                    var v = obj[keys[k]];
                    if (v && typeof v === 'object') stripAds(v, depth + 1);
                }
                return obj;
            }

            function looksLikeYt(obj) {
                return !!(obj && (obj.adPlacements || obj.adSlots || obj.playerAds || obj.videoDetails ||
                    obj.contents || obj.responseContext || obj.streamingData || obj.playabilityStatus ||
                    obj.onResponseReceivedEndpoints));
            }

            try {
                var origParse = JSON.parse;
                JSON.parse = function(text) {
                    var data = origParse.apply(this, arguments);
                    try {
                        if (data && typeof data === 'object' && looksLikeYt(data)) stripAds(data, 0);
                    } catch (e) {}
                    return data;
                };
            } catch (e) {}

            function compactText(el) {
                if (!el) return '';
                var t = ((el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('title'))) || el.innerText || '').replace(/\s+/g, ' ').trim();
                if (t.length > 80) t = t.substring(0, 80);
                return t.toLowerCase();
            }

            function clickEl(el) {
                if (!el) return false;
                try {
                    if (typeof el.click === 'function') el.click();
                    else el.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
                    return true;
                } catch (e) {
                    return false;
                }
            }

            window._safeer_yt_tv_search = function(q) {
                try {
                    var query = (q || '').toString();
                    location.hash = query ? ('#/search?q=' + encodeURIComponent(query)) : '#/search';
                } catch (e) {}
            };

            var guestDone = false;
            var guestDump = 0;
            var lastSkip = 0;

            function skipVideoAd() {
                var nodes = document.querySelectorAll('button, [role="button"]');
                var skipBtn = null;
                var countdownAd = false;
                for (var i = 0; i < nodes.length; i++) {
                    var t = compactText(nodes[i]);
                    if (t.indexOf('preskočite čez') !== -1 || t.indexOf('skip in') !== -1 || t.indexOf('skip after') !== -1) {
                        countdownAd = true;
                        continue;
                    }
                    if (t === 'preskoči' || t === 'preskoci' || t === 'skip' || t === 'skip ad' || t === 'skip ads' ||
                        t.indexOf('preskoči oglas') !== -1) {
                        skipBtn = nodes[i];
                        break;
                    }
                }
                if (!skipBtn && !countdownAd) {
                    var bodyText = ((document.body && document.body.innerText) || '').toLowerCase();
                    countdownAd = bodyText.indexOf('preskočite čez') !== -1 || bodyText.indexOf('skip in') !== -1;
                }
                if (!skipBtn && !countdownAd) return;

                var now = Date.now();
                if (skipBtn && now - lastSkip > 400) {
                    if (clickEl(skipBtn)) lastSkip = now;
                }

                var videos = document.querySelectorAll('video');
                for (var v = 0; v < videos.length; v++) {
                    try {
                        if (isFinite(videos[v].duration) && videos[v].duration > 0) {
                            videos[v].currentTime = videos[v].duration;
                        }
                        videos[v].playbackRate = 16;
                        videos[v].muted = true;
                    } catch (e) {}
                }
            }

            function hideSponsoredTiles() {
                var hash = (location.hash || '').toLowerCase();
                if (hash.indexOf('/watch') !== -1) return;
                var labels = document.querySelectorAll('yt-formatted-string, span, p');
                var max = Math.min(labels.length, 80);
                for (var i = 0; i < max; i++) {
                    var el = labels[i];
                    var t = ((el.textContent || '') + '').replace(/\s+/g, ' ').trim().toLowerCase();
                    if (t !== 'sponzorirano' && t !== 'sponsored') continue;
                    var p = el;
                    for (var u = 0; u < 10 && p; u++) {
                        try {
                            var r = p.getBoundingClientRect();
                            if (r.width > 160 && r.width < window.innerWidth * 0.7 && r.height > 80 && r.height < window.innerHeight * 0.7) {
                                p.style.display = 'none';
                                break;
                            }
                        } catch (e) {}
                        p = p.parentElement;
                    }
                }
            }

            // Leanback (youtube.com/tv) ni navadna spletna stran: gumbi niso <button>, ampak
            // lastni elementi, ki poslusajo tipke. Zato iscemo po vseh elementih in poleg klika
            // posljemo se Enter, sicer se gumb "Glej kot gost" ne odzove.
            var IZBIRNIK_GUMBOV = 'button, a, [role="button"], [tabindex], ytlr-button, ' +
                'ytlr-tv-button-renderer, ytlr-button-renderer, .ytlrButtonHost, .ytlr-button';

            function klikniNaTvNacin(el) {
                var uspeh = false;
                try { if (typeof el.focus === 'function') el.focus(); } catch (e) {}
                try {
                    var opis = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13,
                                 bubbles: true, cancelable: true };
                    el.dispatchEvent(new KeyboardEvent('keydown', opis));
                    el.dispatchEvent(new KeyboardEvent('keyup', opis));
                    uspeh = true;
                } catch (e) {}
                if (clickEl(el)) uspeh = true;
                return uspeh;
            }

            var GOST_VZORCI = ['glej kot gost', 'glejte kot gost', 'ogled kot gost',
                'nadaljuj kot gost', 'nadaljujte kot gost', 'uporabi kot gost',
                'watch as guest', 'continue as guest', 'use as guest', 'browse as guest',
                'als gast', 'como invitado', 'invite', 'come ospite'];

            function jePrijavniZaslon() {
                var b = ((document.body && document.body.innerText) || '').toLowerCase();
                return b.indexOf('dodajanje racuna') !== -1 || b.indexOf('dodajanje ra') !== -1 ||
                       b.indexOf('add account') !== -1 ||
                       b.indexOf('prijava s telefonom') !== -1 || b.indexOf('sign in with') !== -1 ||
                       b.indexOf('yt.be/activate') !== -1;
            }

            function popisiGumbe() {
                if (guestDump >= 2 || !jePrijavniZaslon()) return;
                guestDump++;
                var nodes = document.querySelectorAll(IZBIRNIK_GUMBOV);
                var seznam = [];
                for (var i = 0; i < nodes.length && seznam.length < 40; i++) {
                    var t = compactText(nodes[i]);
                    if (t) seznam.push(nodes[i].tagName.toLowerCase() + '=' + t);
                }
                try { console.log('SAFEER_YT_PRIJAVA ' + seznam.join(' | ')); } catch (e) {}
            }

            // Neprijavljenemu gledalcu YouTube na domaci strani ne pokaze nicesar - brez prijave
            // in privolitve ni priporocil. Vsebinske strani pa delujejo, zato enkrat na sejo
            // skocimo na Glasbo. Kdor si nato sam izbere Domov, ostane tam.
            var GOST_VSEBINA = 'https://www.youtube.com/tv#/browse?c=FEtopics_music';
            var gostSkokOpravljen = false;
            var domacaOdKdaj = 0;
            try {
                if (sessionStorage.getItem('safeer_yt_gost') === '1') gostSkokOpravljen = true;
            } catch (e) {}

            function jeDomaciZaslon() {
                var h = (location.hash || '').replace('#', '');
                return h === '' || h === '/' || h === '/index';
            }

            function jePraznaDomaca() {
                try {
                    if (document.querySelectorAll('img[src*="ytimg"]').length >= 3) return false;
                    if (document.querySelectorAll('[style*="ytimg"]').length >= 3) return false;
                } catch (e) {
                    return false;
                }
                return true;
            }

            function gostNaVsebino() {
                if (gostSkokOpravljen) return;
                if (!jeDomaciZaslon()) { domacaOdKdaj = 0; return; }
                if (!domacaOdKdaj) { domacaOdKdaj = Date.now(); return; }
                if (Date.now() - domacaOdKdaj < 5000) return;
                gostSkokOpravljen = true;
                try { sessionStorage.setItem('safeer_yt_gost', '1'); } catch (e) {}
                if (!jePraznaDomaca()) return;
                try { location.replace(GOST_VSEBINA); } catch (e) {}
            }

            function guestAssist() {
                var hash = (location.hash || '').toLowerCase();
                if (hash.indexOf('/search') !== -1 || hash.indexOf('/watch') !== -1) return;
                popisiGumbe();
                if (guestDone) return;
                var nodes = document.querySelectorAll(IZBIRNIK_GUMBOV);
                var i, j, el, t;
                for (i = 0; i < nodes.length; i++) {
                    el = nodes[i];
                    t = compactText(el);
                    if (!t) continue;
                    for (j = 0; j < GOST_VZORCI.length; j++) {
                        if (t.indexOf(GOST_VZORCI[j]) !== -1) {
                            if (klikniNaTvNacin(el)) { guestDone = true; return; }
                        }
                    }
                }
                for (i = 0; i < nodes.length; i++) {
                    el = nodes[i];
                    t = compactText(el);
                    if (t === 'začnite' || t === 'zacnite' || t === 'get started') {
                        klikniNaTvNacin(el);
                        return;
                    }
                }
            }

            function stripGlobals() {
                try {
                    if (window.ytInitialPlayerResponse) stripAds(window.ytInitialPlayerResponse, 0);
                    if (window.ytInitialData) stripAds(window.ytInitialData, 0);
                } catch (e) {}
            }

            stripGlobals();
            guestAssist();
            gostNaVsebino();
            skipVideoAd();
            hideSponsoredTiles();
            setInterval(function() {
                guestAssist();
                gostNaVsebino();
                skipVideoAd();
                hideSponsoredTiles();
                stripGlobals();
            }, 700);
        })();
    """

    // Samo nasa vgrajena domaca stran (android_asset). Prej je zadostoval del poti, zato je lahko
    // katerakoli stran z ».../splet/splet.html« v naslovu izklopila filtriranje oglasov na sebi.
    private fun isBrowserHome(url: String?): Boolean = TvSite.isBrowserHome(url ?: "")

    /** Googlova prijava po gostitelju in poti (GooglePravila.jePrijava), ne po nizu kjerkoli v naslovu. */
    fun isGoogleAuthUrl(url: String?): Boolean = GooglePravila.jePrijava(url)

    /** Googlova stran po gostitelju (GooglePravila.jeGoogle); zunanji pregled 2. 11. 2026: prej niz kjerkoli v naslovu. */
    fun isGoogleDomain(url: String?): Boolean = GooglePravila.jeGoogle(url)


    /** Nas slog CSS samo, ce WebView ne temni sam (glej [ChromiumEngineView.isDarkMode]). */
    private fun temniCss(webView: WebView, temno: Boolean): Boolean =
        temno && (webView as? ChromiumEngineView)?.nativnoTemno != true

    private fun injectSiteScripts(webView: WebView, pageUrl: String?, temnoNastavitev: Boolean, finished: Boolean) {
        val isDarkMode = temniCss(webView, temnoNastavitev)
        val target = pageUrl ?: webView.url ?: ""
        if (isGoogleDomain(target)) {
            // NEVER inject any scripts or CSS into Google authentication, Google Search or reCAPTCHA to preserve 100% native environment
            return
        }
        val home = isBrowserHome(pageUrl) || isBrowserHome(webView.url)
        // Prave banke: brez kozmetičnih filtrov in zaščite pred pojavnimi okni (daljinsko upravljanje ostane)
        val bank = isRealBankPage(target)
        if (!home) {
            if (!bank) injectCss(webView, CosmeticFilterEngine.buildCosmeticCss(
            try { webView.url } catch (_: Exception) { null }
        ), "safeer-cosmetic-filter")
            if (isDarkMode) {
                injectCss(webView, TEMNI_CSS, "safeer-dark-mode-style")
                webView.evaluateJavascript(MEDIJ_KOREN_JS, null)
                if (finished) webView.evaluateJavascript(SAM_TEMEN_JS, null)
            } else if (finished) {
                removeCss(webView, "safeer-dark-mode-style")
                // Grok 9, Z20: brez temnega sloga opazovalec korena predvajalnika ni vec potreben (poraba procesorja).
                webView.evaluateJavascript("try{if(window.__safeerMedijObserver){window.__safeerMedijObserver.disconnect();window.__safeerMedijObserver=null;}}catch(e){}", null)
            }
        }
        // A/B stikalo anim=off (samo meritev, adb setprop): brez animacij in prehodov na strani.
        if (AbStikala.stikala.animIzklop) injectCss(webView, "*, *::before, *::after { animation: none !important; transition: none !important; scroll-behavior: auto !important; }", "safeer-ab-anim")
        webView.evaluateJavascript(GPC_AND_DNT_JS, null)
        // Scit postavimo le, kadar je preprecevanje pojavnih oken vklopljeno; kdor ga v meniju
        // izklopi, mora dobiti brskalnik, ki se vede povsem obicajno.
        if (!bank && PojavnaOknaNastavitve.jeVklopljeno(webView.context)) {
            webView.evaluateJavascript(ANTI_POPUNDER_SHIELD_JS, null)
        }
        webView.evaluateJavascript(BACKGROUND_PLAYBACK_JS, null)
        // YouTubovi pomocniki pripadajo YouTubu; drugod so bili samo dodatno delo za televizor.
        if (isYouTubeUrl(target)) {
            // Ze tece od zacetka dokumenta (ChromiumEngineView); tu le za WebView, ki tega ne zna - namesti se enkrat.
            youtubeZacetekJs(webView.context).takeIf { it.isNotEmpty() }?.let { webView.evaluateJavascript(it, null) }
            webView.evaluateJavascript(YOUTUBE_FREEDOM_MOBILE_JS, null)
            if (!((webView as? ChromiumEngineView)?.dotik ?: ChromiumEngineView.naDotik(webView.context))) webView.evaluateJavascript(YOUTUBE_TV_LEANBACK_JS, null)
        }
        if (isYouTubeUrl(target) && SponsorBlockSettings.isEnabled(webView.context)) {
            webView.evaluateJavascript(
                com.safeer.threatfeed.SponsorBlock.labelScript(
                    UiText.get(R.string.ui_sb_sponsor).ifBlank { "Sponsor skipped" },
                    UiText.get(R.string.ui_sb_selfpromo).ifBlank { "Self-promotion skipped" },
                    UiText.get(R.string.ui_sb_interaction).ifBlank { "Prompt skipped" }
                ),
                null
            )
            webView.evaluateJavascript(com.safeer.threatfeed.SponsorBlock.RUNTIME_JS, null)
        }
        webView.evaluateJavascript(siteAgentJs(webView), null)
        // Navigacija z daljincem samo na televizorju; na dotik bi fokus samo motil.
        // Lastnik 15. 11. 2026: skript za fokus samo tam, kjer daljinec vodijo puscice (KazalecPravila.skriptZaFokus); brez odlocitve
        // (null, npr. pred zagonom lupine) velja staro vedenje.
        if (!AbStikala.stikala.spatialIzklop && !((webView as? ChromiumEngineView)?.dotik ?: ChromiumEngineView.naDotik(webView.context)) &&
            (skriptZaFokus?.invoke(target) ?: true)) webView.evaluateJavascript(tvSpatialJs(webView), null)
        // Facebook na televizorju: brez stalnih namigov in brez sponzoriranih objav (lastnik 29. 10. 2026).
        if (!home && !bank && isFacebookUrl(target) &&
            !((webView as? ChromiumEngineView)?.dotik ?: ChromiumEngineView.naDotik(webView.context))) {
            try { webView.evaluateJavascript(facebookJs(webView), null) } catch (_: Exception) { }
        }
        if (finished) {
            webView.evaluateJavascript(MOBILE_MEDIA_AUDIO_JS, null)
            webView.evaluateJavascript("try{if(window._safeerSiteAgent)window._safeerSiteAgent.onPageReady()}catch(e){}", null)
        }
    }

    fun isYouTubeUrl(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        val host = try { Uri.parse(url).host?.lowercase()?.trim() ?: "" } catch (_: Exception) { "" }
        return host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be"
    }

    fun isRealBankPage(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        val host = try { Uri.parse(url).host ?: "" } catch (_: Exception) { "" }
        return host.isNotEmpty() && ThreatBlockEngine.isRealBankHost(host)
    }

    fun injectEarlyScript(webView: WebView, pageUrl: String? = null) {
        val target = pageUrl ?: webView.url ?: ""
        if (isGoogleDomain(target)) return
        val dark = (webView as? ChromiumEngineView)?.isDarkMode ?: true
        injectSiteScripts(webView, pageUrl, dark, finished = false)
    }

    fun injectOnPageFinished(webView: WebView, isDarkMode: Boolean, pageUrl: String? = null) {
        val target = pageUrl ?: webView.url ?: ""
        if (isGoogleDomain(target)) return
        // Neodvisni pregled 5. 11. 2026 (najdba 6): zastavica ima nakljucni del imena te strani (nonceIzvozov) - stran je pred
        // nasim skriptom ne more zasesti. Brez nasega pogleda: staro ime (skript se v tak pogled ne vbrizga z zetonom).
        val cev = webView as? ChromiumEngineView
        val nonce = cev?.nonceIzvozov
        val pogoj = if (nonce != null && SpletVarnostPravila.jeNonce(nonce)) "window._safeer_tv_remote_installed_$nonce === true" else "window._safeer_tv_remote_installed"
        // Tretji neodvisni pregled 5. 11. 2026 (N8): onPageStarted brez novega dokumenta - v dokumentu tece kopija s prejsnjim
        // nonce. Zastavico preverimo z izvirnim getOwnPropertyDescriptor (IZVIRNIKI_JS; stran ga ne prepise) in se vrnemo na
        // par te kopije, namesto da bi vbrizgali drugo.
        val prej = cev?.nonceIzvozovPrej.orEmpty()
        // Peti slepi pregled (N5): ziva kopija v istem dokumentu ima izvirnike pod imenom prejsnje strani.
        val izPrej = cev?.nonceIzvirnikovPrej.orEmpty().ifEmpty { cev?.nonceIzvirnikov.orEmpty() }
        val prejPogoj = if (cev != null && SpletVarnostPravila.jeNonce(prej) && prej != nonce && SpletVarnostPravila.jeNonce(izPrej))
            SpletVarnostPravila.zivaKopijaJs(izPrej, prej) else "false"
        // Cetrti slepi pregled 5. 11. 2026 (N-B): zastavica s prejsnjim nonce ni dokaz - kopija odgovori na nakljucen izziv z
        // odtisom svojega zetona (tv_spatial.js _safeer_ziv); preveri ga ChromiumEngineView.vrniPrejsnjoStran.
        val izzivZiv = TvTipke.novIzziv()
        val zivKlic = if (SpletVarnostPravila.jeNonce(prej)) "var f=window._safeer_ziv_$prej;return 'prej:'+(typeof f==='function'?f('$izzivZiv'):'');" else "return 'need';"
        val ping = """
            (function(){
                try {
                    if ($pogoj) {
                        try { if (window._safeerSiteAgent) window._safeerSiteAgent.onPageReady(); } catch (e) {}
                        return 'ok';
                    }
                    if ($prejPogoj) { $zivKlic }
                } catch (e2) {}
                return 'need';
            })();
        """.trimIndent()
        webView.evaluateJavascript(ping) { result ->
            // Natancna primerjava (prej: contains - odgovor strani 'prej:ok' je veljal za 'ok' in skripta ni bilo).
            val odg = SpletVarnostPravila.odgovorPinga(result)
            if (odg.startsWith("prej:") && cev != null) {
                if (cev.vrniPrejsnjoStran(prej, odg.removePrefix("prej:"), izzivZiv)) {
                    try { webView.evaluateJavascript("try{if(window._safeerSiteAgent)window._safeerSiteAgent.onPageReady()}catch(e){}", null) } catch (_: Exception) {}
                    return@evaluateJavascript
                }
                android.util.Log.w("SafeerSplet", "lazna ziva kopija prejsnje strani: nov zeton in nov skript")
                injectSiteScripts(webView, pageUrl, isDarkMode, finished = true)
                return@evaluateJavascript
            }
            if (odg == "ok") {
                webView.evaluateJavascript(MOBILE_MEDIA_AUDIO_JS, null)
                if (!temniCss(webView, isDarkMode)) removeCss(webView, "safeer-dark-mode-style")
                else webView.evaluateJavascript(SAM_TEMEN_JS, null)
                return@evaluateJavascript
            }
            injectSiteScripts(webView, pageUrl, isDarkMode, finished = true)
        }
    }

    /**
     * Odmakne YouTubovo stran navzdol, kadar cez njo lezi orodna vrstica, da ta ne prekriva
     * njegove zgornje vrstice. Premik je samo izris (transform), ne sprememba velikosti okna -
     * sicer bi stran izgubila razmerje 16:9 in si dodala crn pas levo in desno. 0 = brez odmika.
     */
    /**
     * Kadar je fokus v nasi orodni vrstici, stran zatemnimo. YouTube svojo izbiro (belo
     * tablico) rise sam in je ob izgubi fokusa ne pospravi, zato bi bili sicer vidni dve
     * oznaki hkrati in uporabnik ne bi vedel, kaj bo tipka premaknila.
     */
    /**
     * Kadar je fokus v nasi orodni vrstici, mora stran nehati kazati svojo izbiro.
     * YouTube za TV oznaci izbrani gumb z razredom 'zylon-focus' in ga ob izgubi
     * fokusa ne pospravi, zato bi bili sicer vidni dve oznaki hkrati in uporabnik
     * ne bi vedel, kaj bo premaknila smerna tipka. Stran hkrati zatemnimo, da je
     * na prvi pogled jasno, kje je zdaj tipkovnica.
     */
    fun zatemniStran(webView: WebView, zatemni: Boolean) {
        val slog = if (zatemni) {
            "html{filter:brightness(.45) saturate(.55)!important;}" +
                ".zylon-focus,.zylon-focus *{background:transparent!important;" +
                "background-color:transparent!important;box-shadow:none!important;" +
                "outline:0!important;border-color:transparent!important;" +
                // Tablica je svetla in ima temno besedilo; brez tablice bi besedilo izginilo.
                "color:#e8eef5!important;fill:#e8eef5!important;}"
        } else {
            ""
        }
        val js = """
            (function () {
              var s = document.getElementById('safeer-brez-oznake');
              if (!s) {
                s = document.createElement('style');
                s.id = 'safeer-brez-oznake';
                (document.head || document.documentElement).appendChild(s);
              }
              s.textContent = ${org.json.JSONObject.quote(slog)};
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    fun youtubeOdmik(webView: WebView, pikslovCss: Int) {
        if (pikslovCss <= 0) {
            removeCss(webView, "safeer-yt-odmik")
            return
        }
        injectCss(
            webView,
            "body{transform:translateY(${pikslovCss}px)!important;transform-origin:0 0!important;}",
            "safeer-yt-odmik",
            replace = true
        )
    }

    fun injectDarkModeToggle(webView: WebView, enable: Boolean) {
        if (temniCss(webView, enable)) {
            injectCss(webView, TEMNI_CSS, "safeer-dark-mode-style", replace = true)
            webView.evaluateJavascript(MEDIJ_KOREN_JS, null)
        } else {
            removeCss(webView, "safeer-dark-mode-style")
        }
    }

    private fun injectCss(webView: WebView, css: String, elementId: String? = null, replace: Boolean = false) {
        val base64 = android.util.Base64.encodeToString(css.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
        val idStr = elementId ?: "custom-css"
        val force = if (replace) "true" else "false"
        val js = """
            (function() {
                try {
                    var parent = document.head || document.documentElement;
                    if (!parent) return;
                    if ('$idStr' === 'safeer-dark-mode-style' && document.documentElement.getAttribute('data-safeer-sam-temen') === '1') return;
                    if ('$idStr' === 'safeer-dark-mode-style' || '$idStr' === 'safeer-cosmetic-filter') {
                        var href = (location.href || '').toLowerCase();
                        var host = (location.hostname || '').toLowerCase();
                        if (href.indexOf('youtube.com/tv') !== -1 || host.indexOf('youtube.') !== -1 || host.indexOf('youtu.be') !== -1 || href.indexOf('brave_home') !== -1 || href.indexOf('/splet/splet.html') !== -1) {
                            var existing = document.getElementById('$idStr');
                            if (existing) existing.remove();
                            return;
                        }
                    }
                    var old = document.getElementById('$idStr');
                    if (old && !$force) return;
                    if (old) old.remove();
                    var style = document.createElement('style');
                    style.id = '$idStr';
                    style.type = 'text/css';
                    style.textContent = atob('$base64');
                    parent.appendChild(style);
                } catch(e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun removeCss(webView: WebView, elementId: String) {
        val js = """
            (function() {
                var el = document.getElementById('$elementId');
                if (el) el.remove();
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }
}

#!/usr/bin/env node
// Preizkus assets/youtube_zacetek.js brez naprave: skripta tece v peskovniku z nadomestki za okno, dokument,
// zgodovino in shrambo seje.   node tests/youtube_zacetek_test.js
'use strict';
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const KODA = fs.readFileSync(path.join(__dirname, '..', 'assets', 'youtube_zacetek.js'), 'utf8');

// Kar stran ze ima, preden pride skripta: Response, XMLHttpRequest (kot v brskalniku, a brez omrezja).
const PRIPRAVA = `
    var __izvirniParse = JSON.parse;
    function Response(besedilo) { this.besedilo = besedilo; }
    Response.prototype.json = function () { return Promise.resolve(__izvirniParse(this.besedilo)); };
    function XMLHttpRequest() { this.responseType = ''; this._odgovor = null; }
    Object.defineProperty(XMLHttpRequest.prototype, 'response', {
        configurable: true, enumerable: true, get: function () { return this._odgovor; }
    });
`;

function okolje(naslov, moznosti) {
    moznosti = moznosti || {};
    const poslusalci = [];
    const navigacije = [];
    const shramba = new Map();
    const ura = { zdaj: 1000000 };
    const stran = { besedilo: '' };
    const ure = [];
    const u = new URL(naslov);
    const location = {
        get href() { return u.href; }, get hostname() { return u.hostname; }, get pathname() { return u.pathname; },
        get origin() { return u.origin; }, get search() { return u.search; },
        get hash() { return u.hash; },
        assign(n) { navigacije.push(['assign', String(n)]); },
        replace(n) { navigacije.push(['replace', String(n)]); if (String(n).startsWith(u.href.split('#')[0] + '#')) u.href = String(n); },
    };
    const zgodovina = {
        klici: [],
        pushState(stanje, ime, url) { this.klici.push(['pushState', url]); return 'izvirna'; },
        replaceState(stanje, ime, url) { this.klici.push(['replaceState', url]); return 'izvirna'; },
    };
    const okno = {
        location, history: zgodovina, URL,
        document: { addEventListener(ime, f, zajem) { poslusalci.push({ ime, f, zajem }); },
            body: { get innerText() { return stran.besedilo; } } },
        setInterval: (f) => { ure.push(f); return ure.length; },
        sessionStorage: moznosti.brezShrambe
            ? { getItem() { throw new Error('ni shrambe'); }, setItem() { throw new Error('ni shrambe'); } }
            : { getItem: (k) => (shramba.has(k) ? shramba.get(k) : null), setItem: (k, v) => { shramba.set(k, String(v)); } },
        Date: { now: () => ura.zdaj },
    };
    okno.window = okno; okno.self = okno; okno.top = moznosti.vOkvirju ? {} : okno;
    vm.createContext(okno);
    vm.runInContext(PRIPRAVA, okno);
    vm.runInContext(KODA, okno);
    const klik = () => poslusalci.find((p) => p.ime === 'click');
    const tik = (ms) => { ura.zdaj += ms || 700; ure.forEach((f) => f()); };
    const pojdi = (hash) => { u.hash = hash; };   // stran sama zamenja sidro
    return { stran, tik, pojdi, okno, poslusalci, navigacije, zgodovina, shramba, ura, klik, izvedi: (koda) => vm.runInContext(koda, okno) };
}

/** Dotik na povezavo; vrne, ali ga je skripta prestregla. */
function dotik(o, href, dodatno) {
    dodatno = dodatno || {};
    const povezava = href == null ? null : { href, contains: (x) => !!dodatno.gumb && x === dodatno.gumb };
    const dogodek = Object.assign({
        defaultPrevented: false, button: 0, ctrlKey: false, metaKey: false, shiftKey: false, altKey: false, ustavljen: 0,
        target: { closest: (izbirnik) => (izbirnik === 'a[href]' ? povezava : (dodatno.gumb || null)) },
        preventDefault() { this.defaultPrevented = true; },
        stopImmediatePropagation() { this.ustavljen++; },
    }, dodatno.dogodek || {});
    o.klik().f(dogodek);
    return dogodek.ustavljen === 1 && dogodek.defaultPrevented;
}

const ODGOVOR = JSON.stringify([
    { responseType: 1, playerResponse: { playerAds: [{ a: 1 }], adSlots: [{}, {}], adBreakHeartbeatParams: 'Q0FB', adPlacements: [{}],
        videoDetails: { videoId: 'aaaaaaaaaaa' }, streamingData: { serverAbrStreamingUrl: 'x' } } },
    { responseType: 2, watchNextResponse: { contents: { adSlots: ['globlje ostane'] } } },
]);

// ---------------------------------------------------------------------------------------------- kje skripta ne tece
for (const naslov of ['https://example.com/watch?v=aaaaaaaaaaa', 'https://notyoutube.com/', 'https://youtube.com.example.org/',
    'https://www.youtube.com/tv#/watch?v=aaaaaaaaaaa', 'https://www.youtube.com/tv']) {
    const o = okolje(naslov);
    assert.strictEqual(o.okno._safeer_yt_zacetek, undefined, naslov);
    assert.strictEqual(o.poslusalci.length, 0, naslov);
    assert.strictEqual(o.izvedi('JSON.parse === __izvirniParse'), true, naslov);
    assert.strictEqual(o.izvedi('history.pushState(null, "", "/watch?v=bbbbbbbbbbb")'), 'izvirna', naslov);
    assert.deepStrictEqual(o.navigacije, [], naslov);
}

// ---------------------------------------------------------------------------------------------- odgovor brez oglasov
for (const naslov of ['https://m.youtube.com/results?search_query=x', 'https://www.youtube.com/watch?v=aaaaaaaaaaa', 'https://youtube.com/',
    'https://music.youtube.com/', 'https://www.youtube-nocookie.com/embed/aaaaaaaaaaa']) {
    const o = okolje(naslov, { vOkvirju: naslov.includes('/embed/') });
    assert.strictEqual(o.okno._safeer_yt_zacetek, true, naslov);
    o.okno.besedilo = ODGOVOR;
    // get_watch: seznam z odgovorom predvajalnika in odgovorom strani.
    const r = o.izvedi('JSON.parse(besedilo)');
    assert.deepStrictEqual(Object.keys(r[0].playerResponse).sort(), ['streamingData', 'videoDetails'], naslov);
    assert.strictEqual(r[0].playerResponse.videoDetails.videoId, 'aaaaaaaaaaa');
    assert.strictEqual(r[0].responseType, 1);
    // Globlje v odgovoru strani se ne dotikamo nicesar.
    assert.strictEqual(JSON.stringify(r[1]), '{"responseType":2,"watchNextResponse":{"contents":{"adSlots":["globlje ostane"]}}}');
    // Odgovor predvajalnika sam in v polju playerResponse.
    // Predmeti iz peskovnika imajo svoje prototipe: primerjamo zapis.
    const zapis = (koda) => JSON.stringify(o.izvedi(koda));
    assert.strictEqual(zapis('JSON.parse(\'{"adPlacements":[1],"playerAds":[2],"adSlots":[3],"videoDetails":{"videoId":"b"}}\')'), '{"videoDetails":{"videoId":"b"}}');
    assert.strictEqual(zapis('JSON.parse(\'{"playerResponse":{"adSlots":[3],"x":1},"y":2}\')'), '{"playerResponse":{"x":1},"y":2}');
    // Vse ostalo je, kot je bilo.
    assert.strictEqual(o.izvedi('JSON.parse("5")'), 5);
    assert.strictEqual(o.izvedi('JSON.parse("null")'), null);
    assert.strictEqual(o.izvedi('JSON.parse(\'"adSlots"\')'), 'adSlots');
    assert.strictEqual(zapis('JSON.parse("[1,[2,3],\\"a\\",null]")'), '[1,[2,3],"a",null]');
    assert.strictEqual(zapis('JSON.parse(\'{"a":{"b":{"adSlots":[1]}}}\')'), '{"a":{"b":{"adSlots":[1]}}}');
    assert.strictEqual(zapis('JSON.parse(\'{"a":2,"b":3}\', function (k, v) { return typeof v === "number" ? v * 10 : v; })'), '{"a":20,"b":30}');
    assert.throws(() => o.izvedi('JSON.parse("{pokvarjeno")'), /JSON|Unexpected|Expected/);
    // Stran ne sme videti, da je razclenjevalnik zamenjan.
    assert.ok(o.izvedi('Function.prototype.toString.call(JSON.parse)').includes('[native code]'));
    assert.strictEqual(o.izvedi('JSON.parse.name'), 'parse');
    // XMLHttpRequest: samo odgovor vrste json.
    assert.deepStrictEqual(o.izvedi('(function () { var x = new XMLHttpRequest(); x.responseType = "json"; x._odgovor = __izvirniParse(besedilo); return x.response; })()')[0].playerResponse.adSlots, undefined);
    assert.strictEqual(o.izvedi('(function () { var x = new XMLHttpRequest(); x.responseType = ""; x._odgovor = besedilo; return x.response; })()'), ODGOVOR);
    assert.strictEqual(o.izvedi('(function () { var x = new XMLHttpRequest(); x.responseType = "json"; x._odgovor = null; return x.response; })()'), null);
    // Zacetni odgovor strani, nalozene naravnost.
    o.izvedi('window.ytInitialPlayerResponse = {playerAds: [1], adSlots: [2], videoDetails: {videoId: "c"}}');
    assert.strictEqual(o.izvedi('JSON.stringify(window.ytInitialPlayerResponse)'), '{"videoDetails":{"videoId":"c"}}');
    o.izvedi('window.ytInitialPlayerResponse = null');
    assert.strictEqual(o.izvedi('window.ytInitialPlayerResponse'), null);
}

// Response.json(): fetch(...).then(r => r.json()).
(async () => {
    const o = okolje('https://m.youtube.com/');
    o.okno.besedilo = ODGOVOR;
    const r = await o.izvedi('new Response(besedilo).json()');
    assert.strictEqual(r[0].playerResponse.playerAds, undefined);
    assert.strictEqual(r[0].playerResponse.adSlots, undefined);
    assert.strictEqual(r[0].playerResponse.videoDetails.videoId, 'aaaaaaaaaaa');
    assert.strictEqual(await o.izvedi('new Response("7").json()'), 7);

    // ------------------------------------------------------------------------------------------ drug posnetek = nova stran
    const A = 'https://m.youtube.com/watch?v=aaaaaaaaaaa';
    const B = 'https://m.youtube.com/watch?v=bbbbbbbbbbb';
    {
        // Okvir na tuji strani in YouTube Music: odgovor se cisti, navigacije se ne dotikamo.
        for (const [naslov, moznosti] of [['https://www.youtube.com/embed/aaaaaaaaaaa', { vOkvirju: true }], ['https://music.youtube.com/watch?v=aaaaaaaaaaa', {}]]) {
            const p = okolje(naslov, moznosti);
            assert.strictEqual(p.poslusalci.length, 0, naslov);
            assert.strictEqual(p.izvedi('history.pushState(null, "", "/watch?v=bbbbbbbbbbb")'), 'izvirna', naslov);
            assert.deepStrictEqual(p.navigacije, [], naslov);
        }
    }
    {
        // Zadetki iskanja: dotik na posnetek je nalaganje nove strani, se preden stran kaj vprasa.
        const p = okolje('https://m.youtube.com/results?search_query=x');
        assert.strictEqual(p.klik().zajem, true);
        assert.strictEqual(dotik(p, B + '&pp=abc'), true);
        assert.deepStrictEqual(p.navigacije, [['assign', B + '&pp=abc']]);
        // Relativna povezava in seznam predvajanja.
        assert.strictEqual(dotik(p, '/watch?v=ccccccccccc&list=RDccccccccccc&start_radio=1'), true);
        assert.deepStrictEqual(p.navigacije[1], ['assign', 'https://m.youtube.com/watch?v=ccccccccccc&list=RDccccccccccc&start_radio=1']);
        // Kar ni stran posnetka na tem mestu, ostane strani.
        for (const href of ['/shorts/abc', '/results?search_query=y', '/@kanal', 'https://example.com/watch?v=bbbbbbbbbbb',
            'https://www.youtube.com/watch?v=bbbbbbbbbbb', '/watch', '/watch?list=PL1', 'javascript:void(0)', '']) {
            assert.strictEqual(dotik(p, href), false, href);
        }
        assert.strictEqual(dotik(p, null), false);
        // Dotik s tipko, srednji gumb, ze obdelan dogodek, gumb znotraj povezave (meni).
        assert.strictEqual(dotik(p, B, { dogodek: { ctrlKey: true } }), false);
        assert.strictEqual(dotik(p, B, { dogodek: { shiftKey: true } }), false);
        assert.strictEqual(dotik(p, B, { dogodek: { button: 1 } }), false);
        assert.strictEqual(dotik(p, B, { dogodek: { defaultPrevented: true } }), false);
        assert.strictEqual(dotik(p, B, { gumb: { ime: 'meni' } }), false);
        assert.strictEqual(p.navigacije.length, 2);
    }
    {
        // Stran posnetka: isti posnetek (drug cas, seznam) ostane strani, drug posnetek je nova stran.
        const p = okolje(A + '&t=10s');
        assert.strictEqual(dotik(p, A + '&t=120s'), false);
        assert.strictEqual(dotik(p, '/watch?v=aaaaaaaaaaa&list=PL1'), false);
        assert.strictEqual(dotik(p, B), true);
        assert.deepStrictEqual(p.navigacije, [['assign', B]]);
    }
    {
        // Prehod brez dotika na povezavo: naslednji posnetek, gumbi predvajalnika.
        const p = okolje(A);
        assert.strictEqual(p.izvedi('history.pushState({}, "", "/watch?v=bbbbbbbbbbb&list=RDx")'), undefined);
        assert.deepStrictEqual(p.navigacije, [['assign', B + '&list=RDx']]);
        assert.deepStrictEqual(p.zgodovina.klici, []);
        assert.strictEqual(p.izvedi('history.replaceState({}, "", "' + B + '")'), undefined);
        assert.deepStrictEqual(p.navigacije[1], ['replace', B]);
        // Isti posnetek, druga stran ali brez naslova: izvirna funkcija.
        assert.strictEqual(p.izvedi('history.pushState({}, "", "/watch?v=aaaaaaaaaaa&t=5s")'), 'izvirna');
        assert.strictEqual(p.izvedi('history.pushState({}, "", "/results?search_query=z")'), 'izvirna');
        assert.strictEqual(p.izvedi('history.pushState({}, "")'), 'izvirna');
        assert.strictEqual(p.izvedi('history.replaceState({a: 1}, "", null)'), 'izvirna');
        assert.strictEqual(p.izvedi('history.replaceState({}, "", "/watch?v=aaaaaaaaaaa&pp=1")'), 'izvirna');
        assert.strictEqual(p.izvedi('history.pushState({}, "", "https://example.com/watch?v=bbbbbbbbbbb")'), 'izvirna');
        assert.strictEqual(p.zgodovina.klici.length, 6);
        assert.strictEqual(p.navigacije.length, 2);
    }
    {
        // S strani, ki ni stran posnetka: pushState na posnetek je nova stran, replaceState samo popravi naslov.
        const p = okolje('https://m.youtube.com/');
        assert.strictEqual(p.izvedi('history.replaceState({}, "", "/watch?v=bbbbbbbbbbb")'), 'izvirna');
        assert.strictEqual(p.izvedi('history.pushState({}, "", "/watch?v=bbbbbbbbbbb")'), undefined);
        assert.deepStrictEqual(p.navigacije, [['assign', B]]);
    }
    {
        // Varovalo pred krogom: najvec stiri nalaganja v 10 s, nato stran dela po svoje; cez 10 s spet.
        const p = okolje(A);
        for (let i = 0; i < 4; i++) assert.strictEqual(p.izvedi('history.pushState({}, "", "/watch?v=bbbbbbbbbb' + i + '")'), undefined, 'poskus ' + i);
        assert.strictEqual(p.izvedi('history.pushState({}, "", "/watch?v=bbbbbbbbbb9")'), 'izvirna');
        assert.strictEqual(dotik(p, B), false);
        assert.strictEqual(p.navigacije.length, 4);
        p.ura.zdaj += 9999;
        assert.strictEqual(dotik(p, B), false);
        p.ura.zdaj += 2;
        assert.strictEqual(dotik(p, B), true);
        assert.strictEqual(p.navigacije.length, 5);
        // Pokvarjen zapis v shrambi ne ustavi nicesar.
        p.shramba.set('_safeer_yt_nova_stran', 'abc,,-5,NaN');
        p.ura.zdaj += 20000;
        assert.strictEqual(dotik(p, B), true);
    }
    {
        // Brez shrambe seje (zasebni nacin): prehod vseeno dela.
        const p = okolje(A, { brezShrambe: true });
        assert.strictEqual(dotik(p, B), true);
        assert.strictEqual(p.izvedi('history.pushState({}, "", "/watch?v=ccccccccccc")'), undefined);
        assert.strictEqual(p.navigacije.length, 2);
    }
    {
        // Skripta, pognana dvakrat (ob zacetku dokumenta in se enkrat ob nalaganju), se namesti enkrat.
        const p = okolje(A);
        vm.runInContext(KODA, p.okno);
        assert.strictEqual(p.poslusalci.filter((x) => x.ime === 'click').length, 1);
        p.izvedi('history.pushState({}, "", "/watch?v=bbbbbbbbbbb")');
        assert.strictEqual(p.navigacije.length, 1);
    }
    // ------------------------------------------------------------------ YouTube za TV: posnetek iz povezave (28. 12. 2026)
    // Izmerjeno na TV: tv#/watch?v=X -> po ~4 s izbira racuna zamenja sidro z #/ -> po gostu domaca stran, posnetek izgubljen.
    const CILJ = '#/watch?v=c2gB83g_HSc';
    const TV = 'https://www.youtube.com/tv' + CILJ;
    const VRNITEV = [['replace', TV]];
    const IZBIRA = 'Dodaj račun\nDodaj račun otroka\nGlejte kot gost';
    const na = (o, hash, besedilo, ms) => { o.pojdi(hash); o.stran.besedilo = besedilo || ''; o.tik(ms); };
    const izbira = (o, ms) => na(o, '#/', IZBIRA, ms);
    const domov = (o) => { na(o, '#/', 'Domov Glasba'); o.tik(); };
    const primer = (opis, koraki, pricakovano, naslov) => {
        const o = okolje(naslov || TV);
        koraki(o);
        assert.deepStrictEqual(o.navigacije, pricakovano, opis);
        return o;
    };
    primer('dokler je izbira na zaslonu, nic', (o) => { o.tik(); izbira(o); o.tik(5000); }, []);
    primer('po gostu nazaj na posnetek, samo enkrat', (o) => { izbira(o); domov(o); o.tik(5000); domov(o); domov(o); }, VRNITEV);
    primer('pocasna izbira (3 min na zaslonu) se velja', (o) => { izbira(o); for (let i = 0; i < 4; i++) izbira(o, 45000); domov(o); }, VRNITEV);
    primer('en prazen okvir med risanjem izbire ne porabi vrnitve', (o) => { izbira(o); na(o, '#/', ''); izbira(o); domov(o); }, VRNITEV);
    primer('pred izbiro odsel drugam: cilj odpade', (o) => { na(o, '#/browse?c=FEtopics_music'); izbira(o); domov(o); }, []);
    primer('YouTube se vrne sam: poznejsi Domov ostane', (o) => { izbira(o); na(o, CILJ); domov(o); }, []);
    primer('brez izbire racuna gre uporabnik lahko domov', (o) => { domov(o); o.tik(5000); }, []);
    primer('po izbiri v Glasbo, nato Domov: nic', (o) => { izbira(o); na(o, '#/browse?c=FEtopics_music'); domov(o); }, []);
    primer('prijava v racun se ne prekine', (o) => { izbira(o); na(o, '#/', 'Prijava s telefonom: yt.be/activate'); domov(o); }, []);
    primer('star cilj ne velja', (o) => { izbira(o); na(o, '#/', 'x', 3 * 60 * 1000); domov(o); }, []);
    primer('brez posnetka v naslovu nic', (o) => { izbira(o); domov(o); }, [], 'https://www.youtube.com/tv');
    // Vzorci »kot gost«: v obeh skriptah isti; goli podniz »invite« je klikal tudi »Invite family«.
    {
        const kt = fs.readFileSync(path.join(__dirname, '..', 'src/main/kotlin/si/safeer/tv/UserScriptManager.kt'), 'utf8');
        const vzorci = vm.runInNewContext(kt.match(/var GOST_VZORCI = (\[[^\]]*\]);/)[1]);
        const zgodnji = vm.runInNewContext(KODA.match(/var IZBIRA = (\[[^\]]*\]);/)[1]);
        assert.strictEqual(JSON.stringify(vzorci), JSON.stringify(zgodnji));
        const zadene = (t) => vzorci.some((v) => t.toLowerCase().includes(v));
        for (const t of ['Invite family', 'Invited to dinner', 'Invite']) assert.ok(!zadene(t), t);
        for (const t of ['Glejte kot gost', 'Watch as guest', "Regarder en tant qu'invité", 'Regarder en tant qu’invité']) assert.ok(zadene(t), t);
    }
    // Izmerjeno na TV 28. 12. 2026: umetni Enter je zadel izbrano plosčico »Dodaj račun« (zaslon s kodo), ne gosta.
    {
        const kt = fs.readFileSync(path.join(__dirname, '..', 'src/main/kotlin/si/safeer/tv/UserScriptManager.kt'), 'utf8');
        const izrez = (od, doo) => kt.slice(kt.indexOf(od), kt.indexOf(doo, kt.indexOf(od)));
        const dogodki = [];
        const vozel = (t) => ({ t, focus() { dogodki.push(['focus', t]); }, dispatchEvent(e) { dogodki.push([e.type, t]); },
            click() { dogodki.push(['click', t]); } });
        const vozli = [vozel('dodaj račun dodaj račun otroka glejte kot gost'), vozel('dodaj račun'), vozel('glejte kot gost')];
        const okno = { location: { hash: '#/' }, document: { querySelectorAll: () => vozli },
            KeyboardEvent: function (type) { this.type = type; }, MouseEvent: function (type) { this.type = type; } };
        vm.createContext(okno);
        vm.runInContext('var guestDone = false; function popisiGumbe() {} function compactText(e) { return e.t; }' +
            kt.match(/var IZBIRNIK_GUMBOV = [^;]*;/)[0] + kt.match(/var GOST_VZORCI = \[[^\]]*\];/)[0] + izrez('function clickEl(', 'window._safeer_yt_tv_search') +
            (kt.includes('function klikniNaTvNacin') ? izrez('function klikniNaTvNacin(', 'var GOST_VZORCI') : '') +
            izrez('function guestAssist()', 'function stripGlobals()') + 'guestAssist(); guestAssist();', okno);
        assert.deepStrictEqual(dogodki, [['click', 'glejte kot gost']]);
        // Ovoj z istim besedilom kot gumb: klik dobi notranji (poznejsi) element.
        const oba = [vozel('glejte kot gost'), vozel('glejte kot gost')];
        oba[0].click = () => dogodki.push(['click', 'ovoj']); oba[1].click = () => dogodki.push(['click', 'gumb']);
        dogodki.length = 0; okno.document.querySelectorAll = () => oba;
        vm.runInContext('guestDone = false; guestAssist();', okno);
        assert.deepStrictEqual(dogodki, [['click', 'gumb']]);
    }
    // Cela TV skripta se zazene in tece brez napake (28. 12. 2026: izbrisan seznam gumbov bi jo ustavil).
    {
        const kt = fs.readFileSync(path.join(__dirname, '..', 'src/main/kotlin/si/safeer/tv/UserScriptManager.kt'), 'utf8');
        const od = kt.indexOf('"""', kt.indexOf('YOUTUBE_TV_LEANBACK_JS =')) + 3;
        const js = kt.slice(od, kt.indexOf('"""', od));
        for (const hash of ['#/', '#/watch?v=abcdefghijk']) {
            const ure = [];
            const el = () => ({ style: {}, appendChild() {}, setAttribute() {}, addEventListener() {} });
            const okno = { console: { log() {} }, location: { hash, href: 'https://www.youtube.com/tv' + hash, replace() {} },
                sessionStorage: { getItem: () => null, setItem() {} },
                setInterval: (f) => ure.push(f), setTimeout: () => 0, addEventListener() {},
                KeyboardEvent: function () {}, MouseEvent: function () {}, MutationObserver: function () { this.observe = () => {}; },
                document: { body: { innerText: 'Glejte kot gost' }, head: el(), documentElement: el(), addEventListener() {},
                    createElement: el, getElementById: () => null, querySelector: () => null, querySelectorAll: () => [] } };
            okno.window = okno;
            vm.createContext(okno);
            vm.runInContext(js, okno);
            assert.ok(ure.length, 'skripta mora nastaviti uro');
            okno.location.hash = '#/';
            ure.forEach((f) => f());
        }
    }
    // Skok na Glasbo ne sme prehiteti vrnitve na posnetek.
    {
        const kt = fs.readFileSync(path.join(__dirname, '..', 'src/main/kotlin/si/safeer/tv/UserScriptManager.kt'), 'utf8');
        const zac = kt.indexOf('function gostNaVsebino()');
        const fun = kt.slice(zac, kt.indexOf('\n            }\n', zac) + 15);
        for (const [cilj, skokov, stran] of [[{ h: CILJ, izbira: true }, 0], [{ h: CILJ, izbira: false }, 1], [{}, 1], [null, 1],
                [null, 0, 'Dodaj račun Glejte kot gost'], [null, 0, 'Prijava s telefonom yt.be/activate']]) {
            const okno = { zdaj: 100000, skoki: 0, GOST_VSEBINA: 'x', document: { body: { innerText: stran || 'Domov' } },
                location: { replace() { okno.skoki++; } },
                sessionStorage: { getItem: () => JSON.stringify(cilj), setItem() {} } };
            okno.Date = { now: () => okno.zdaj };
            vm.createContext(okno);
            vm.runInContext(kt.match(/var GOST_VZORCI = \[[^\]]*\];/)[0] + 'var gostSkokOpravljen = false, domacaOdKdaj = 0; function jeDomaciZaslon() { return true; }' +
                'function jePraznaDomaca() { return true; }' + fun, okno);
            for (let i = 0; i < 3; i++) { vm.runInContext('gostNaVsebino()', okno); okno.zdaj += 6000; }
            assert.strictEqual(okno.skoki, skokov, 'skok na Glasbo pri cilju ' + JSON.stringify(cilj));
        }
    }
    console.log('youtube_zacetek_test: OK');
})().catch((napaka) => { console.error(napaka); process.exit(1); });

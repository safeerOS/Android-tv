#!/usr/bin/env node
// Preizkus nadaljevanja videa po vrnitvi iz glasbe v ozadju (PredajaGlasbiPravila.NADALJUJ_JS) brez naprave.
//   node tests/predaja_nadaljuj_test.js
//
// Zakaj (OnePlus 9, 20. 12. 2026): po dolgem skoku (stran je bila ustavljena na 0:20, glasba je igrala do 0:42) YouTube
// zamenja element <video>. Stari element ostane mrtev (t=0, readyState=0), zanka je klicala play() samo nanj, novi element
// pa je ostal ustavljen. S kratkim skokom (isti element) je stran nadaljevala. Pravilo: vsak poskus vzame TRENUTNI
// element, ponavlja do 8 s in neha, ko video res igra.
'use strict';
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const VIR = fs.readFileSync(path.join(__dirname, '..', 'src', 'main', 'kotlin', 'si', 'safeer', 'tv', 'PredajaGlasbiPravila.kt'), 'utf8');
const ZACETEK = 'const val NADALJUJ_JS = """';
const od = VIR.indexOf(ZACETEK);
assert.ok(od > 0, 'NADALJUJ_JS ni v PredajaGlasbiPravila.kt');
const KODA = VIR.slice(od + ZACETEK.length, VIR.indexOf('"""', od + ZACETEK.length));
assert.ok(!KODA.includes('$'), 'skripta vsebuje predlogo Kotlina');

function video(ime, { zaklenjen = false, igra = false, rs = 4 } = {}) {
    return {
        ime, paused: !igra, readyState: rs, muted: true, volume: 0, _safeer_user_paused: true, klicev: 0,
        play() {
            this.klicev++;
            if (zaklenjen) return Promise.reject(Object.assign(new Error('x'), { name: 'NotAllowedError' }));
            this.paused = false;
            return Promise.resolve();
        },
    };
}

function okolje() {
    let cas = 5_000_000;
    let vrsta = [];
    const stanje = { trenutni: null, playVideo: 0 };
    const mp = { playVideo() { stanje.playVideo++; } };
    const ctx = {
        Date: { now: () => cas },
        setTimeout: (f, ms) => { vrsta.push({ ob: cas + ms, f }); },
        document: {
            querySelector: (s) => (s === 'video' ? stanje.trenutni : s === '.html5-video-player' ? mp : null),
            getElementById: (id) => (id === 'movie_player' ? mp : null),
        },
        Promise,
    };
    vm.createContext(ctx);
    return {
        stanje,
        pozeni: () => vm.runInContext(KODA, ctx),
        // premakne uro in izvede zapadla opravila (tudi tista, ki jih ta dodajo)
        do: (ms) => {
            const konec = cas + ms;
            for (;;) {
                vrsta.sort((a, b) => a.ob - b.ob);
                const n = vrsta[0];
                if (!n || n.ob > konec) break;
                vrsta.shift();
                cas = n.ob;
                n.f();
            }
            cas = konec;
        },
        cakajoca: () => vrsta.length,
    };
}

// 1. YouTube po skoku zamenja element: stari je mrtev, novi mora dobiti play().
{
    const o = okolje();
    const star = video('star', { zaklenjen: true, rs: 0 });
    o.stanje.trenutni = star;
    o.pozeni();
    o.do(1_000);
    const nov = video('nov');
    o.stanje.trenutni = nov;
    o.do(1_000);
    assert.ok(nov.klicev >= 1, 'novi element ni dobil play()');
    assert.strictEqual(nov.paused, false, 'novi element ne igra');
    assert.strictEqual(nov.muted, false, 'novi element ostane utisan');
    assert.strictEqual(nov._safeer_user_paused, false, 'novi element ostane »uporabnikova pavza«');
    o.do(10_000);
    assert.strictEqual(nov.klicev, 1, 'ko igra, se play() ne ponavlja');
    assert.strictEqual(o.cakajoca(), 0, 'zanka se ni ustavila');
}

// 2. Video ze igra: brez play(), zanka neha.
{
    const o = okolje();
    const v = video('v', { igra: true });
    o.stanje.trenutni = v;
    o.pozeni();
    o.do(10_000);
    assert.strictEqual(v.klicev, 0, 'play() na videu, ki ze igra');
    assert.strictEqual(o.cakajoca(), 0, 'zanka se ni ustavila');
}

// 3. Video nikoli ne zaigra (ali ga ni): zanka neha najkasneje po 8 s, brez izjeme.
{
    const o = okolje();
    o.stanje.trenutni = video('zaklenjen', { zaklenjen: true });
    o.pozeni();
    o.do(8_600);
    assert.strictEqual(o.cakajoca(), 0, 'zanka tece dlje od 8 s');
    const p = okolje();
    p.pozeni();
    p.do(9_000);
    assert.strictEqual(p.cakajoca(), 0, 'brez videa zanka tece dlje od 8 s');
}

// 4. Pregled: uporabnikov izklop zvoka med zanko ostane (odutisamo samo ob prvem srecanju z elementom).
{
    const o = okolje();
    const v = video('v', { zaklenjen: true });
    o.stanje.trenutni = v;
    o.pozeni();
    assert.strictEqual(v.muted, false, 'ob prvem srecanju ni odutisan');
    v.muted = true; v._safeer_user_paused = true;   // uporabnik utisa / ustavi
    o.do(2_000);
    assert.strictEqual(v.muted, true, 'zanka je preglasila uporabnikov izklop zvoka');
    assert.strictEqual(v._safeer_user_paused, true, 'zanka je pobrisala uporabnikovo pavzo');
}

// 5. Pregled: koncan video se ne zazene znova.
{
    const o = okolje();
    const v = video('v');
    v.ended = true;
    o.stanje.trenutni = v;
    o.pozeni();
    o.do(9_000);
    assert.strictEqual(v.klicev, 0, 'koncan video je dobil play()');
    assert.strictEqual(o.stanje.playVideo, 0, 'koncan video je dobil playVideo()');
}

// 6. Okno zanke v JS je enako NADALJUJ_MS (okno poslusalca pavze je NADALJUJ_MS + 500).
{
    const ms = /const val NADALJUJ_MS = ([0-9_]+)L/.exec(VIR);
    assert.ok(ms, 'NADALJUJ_MS ni v PredajaGlasbiPravila.kt');
    assert.ok(KODA.includes('Date.now()+' + ms[1].replace(/_/g, '')), 'okno v NADALJUJ_JS ni NADALJUJ_MS');
}

console.log('predaja_nadaljuj_test: vse OK');

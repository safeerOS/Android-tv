#!/usr/bin/env node
// Preizkus odklepa videa YouTube ob dotiku (UserScriptManager.YT_ODKLEP_VIDEA_JS) brez naprave.
//   node tests/yt_odklep_videa_test.js
//
// Zakaj (OnePlus 9, 20. 12. 2026): WebView na dotik (mediaPlaybackRequiresUserGesture) element <video> odklene samo, ce
// play() tece med pravim dotikom. Na sveze odprti strani YouTube video zazene sam, zato element ostane zaklenjen: igra,
// a po nasi pavzi ob predaji glasbi v ozadju se brez dotika ne zazene vec (NotAllowedError; svez + kratek skok = napaka,
// ze z dotikom pognan + dolg skok = deluje). Pravilo: po pravem dotiku (do 4,5 s, dokler dotik velja) poklicemo play()
// na videu, ki igra ali se je ravno zagnal - nic se ne spremeni, element pa je odklenjen. Ustavljenega ne zazenemo.
'use strict';
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const VIR = fs.readFileSync(path.join(__dirname, '..', 'src', 'main', 'kotlin', 'si', 'safeer', 'tv', 'UserScriptManager.kt'), 'utf8');
const ZACETEK = 'const val YT_ODKLEP_VIDEA_JS = """';
const od = VIR.indexOf(ZACETEK);
assert.ok(od > 0, 'YT_ODKLEP_VIDEA_JS ni v UserScriptManager.kt');
const KODA = VIR.slice(od + ZACETEK.length, VIR.indexOf('"""', od + ZACETEK.length));
assert.ok(!KODA.includes('$'), 'skripta vsebuje predlogo Kotlina');
assert.ok(/YOUTUBE_FREEDOM_MOBILE_JS = [^\n]*YT_ODKLEP_VIDEA_JS/.test(VIR), 'skripta ni del YOUTUBE_FREEDOM_MOBILE_JS');

function okolje() {
    let cas = 7_000_000;
    const win = {}, doc = {};
    const stanje = { video: null };
    function poslusalci(o) {
        o._p = {};
        o.addEventListener = (ime, f) => { (o._p[ime] = o._p[ime] || []).push(f); };
    }
    poslusalci(win); poslusalci(doc);
    doc.querySelector = (s) => (s === 'video' ? stanje.video : null);
    win.document = doc;
    win.window = win;
    win.Date = { now: () => cas };
    vm.createContext(win);
    const o = {
        stanje,
        pozeni: () => vm.runInContext(KODA, win),
        cas: (t) => { cas = t; },
        dotik: (isTrusted = true) => (win._p.pointerup || []).forEach((f) => f({ isTrusted })),
        zagnan: (v) => (doc._p.playing || []).forEach((f) => f({ target: v })),
        stevilo: () => (win._p.pointerup || []).length,
    };
    return o;
}

function video({ igra = false } = {}) {
    return { tagName: 'VIDEO', paused: !igra, klicev: 0, play() { this.klicev++; this.paused = false; return Promise.resolve(); } };
}

// 1. Dotik, video se zazene 2 s pozneje (YouTube ga pozene sam po nalaganju): play() v oknu dotika.
{
    const o = okolje(); o.pozeni();
    const v = video(); o.stanje.video = v;
    o.cas(7_000_000); o.dotik();
    o.cas(7_002_000); v.paused = false; o.zagnan(v);
    assert.strictEqual(v.klicev, 1, 'zagon po dotiku ni odklenil videa');
}

// 2. Dotik na videu, ki ze igra (npr. vklop zvoka): play() takoj.
{
    const o = okolje(); o.pozeni();
    const v = video({ igra: true }); o.stanje.video = v;
    o.dotik();
    assert.strictEqual(v.klicev, 1, 'dotik na igrajocem videu ni odklenil videa');
}

// 3. Ustavljen video ob dotiku (uporabnik ga je morda ravno ustavil): brez play().
{
    const o = okolje(); o.pozeni();
    const v = video(); o.stanje.video = v;
    o.dotik();
    assert.strictEqual(v.klicev, 0, 'dotik je zagnal ustavljen video');
}

// 4. Zagon po izteku okna in zagon brez pravega dotika: brez play().
{
    const o = okolje(); o.pozeni();
    const v = video(); o.stanje.video = v;
    o.cas(7_000_000); o.dotik();
    o.cas(7_005_000); v.paused = false; o.zagnan(v);
    assert.strictEqual(v.klicev, 0, 'play() po izteku okna dotika');
    const p = okolje(); p.pozeni();
    const w = video(); p.stanje.video = w;
    p.dotik(false);
    p.cas(7_001_000); w.paused = false; p.zagnan(w);
    assert.strictEqual(w.klicev, 0, 'nepravi dotik je odklenil video');
}

// 5. Zagon drugega elementa (ne <video>) ne sprozi nicesar; dvojni vnos skripte ne podvoji poslusalcev.
{
    const o = okolje(); o.pozeni(); o.pozeni();
    assert.strictEqual(o.stevilo(), 1, 'skripta je poslusalce namestila dvakrat');
    const a = { tagName: 'AUDIO', paused: false, klicev: 0, play() { this.klicev++; return Promise.resolve(); } };
    o.dotik(); o.zagnan(a);
    assert.strictEqual(a.klicev, 0, 'odklep na elementu, ki ni video');
}

console.log('yt_odklep_videa_test: vse OK');

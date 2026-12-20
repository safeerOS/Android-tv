#!/usr/bin/env node
// Preizkus: video, katerega glasbo je uporabnik v ozadju ustavil (obvestilo, tipka), po vrnitvi v brskalnik ostane ustavljen.
//   node tests/predaja_ostani_ustavljen_test.js
//
// Zakaj (OnePlus 9, 20. 12. 2026): SafeerGlasba PAUSED v ozadju, ob vrnitvi pa je stran video spet zagnala. Nadzornik v
// UserScriptManager.BACKGROUND_PLAYBACK_JS vsakih 500 ms zazene ustavljen video, razen ce je pavza uporabnikova (pause() v
// 800 ms po uporabnikovem dogodku v strani). PredajaGlasbiPravila.OSTANI_USTAVLJEN_JS to pavzo oznaci kot uporabnikovo.
'use strict';
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const KOREN = path.join(__dirname, '..', 'src', 'main', 'kotlin', 'si', 'safeer', 'tv');
function izvleci(datoteka, ime) {
    const vir = fs.readFileSync(path.join(KOREN, datoteka), 'utf8');
    const z = `const val ${ime} = """`;
    const od = vir.indexOf(z);
    assert.ok(od > 0, `${ime} ni v ${datoteka}`);
    const koda = vir.slice(od + z.length, vir.indexOf('"""', od + z.length));
    assert.ok(!koda.includes('${'), `${ime} vsebuje predlogo Kotlina`);
    return koda;
}
const OZADJE = izvleci('UserScriptManager.kt', 'BACKGROUND_PLAYBACK_JS');
const OSTANI = izvleci('PredajaGlasbiPravila.kt', 'OSTANI_USTAVLJEN_JS');

function okolje() {
    let cas = 1_000_000;
    const intervali = [];
    let casovniki = [];
    function poslusalci(o) {
        o._p = {};
        o.addEventListener = (ime, f) => { (o._p[ime] = o._p[ime] || []).push(f); };
        o.dispatchEvent = (e) => { (o._p[e.type] || []).forEach((f) => f(e)); return true; };
    }
    const win = {}, doc = {};
    poslusalci(win); poslusalci(doc);
    function Media() {}
    Media.prototype.play = function () { this.klicev = (this.klicev || 0) + 1; this.paused = false; return Promise.resolve(); };
    Media.prototype.pause = function () { this.paused = true; };
    let video = new Media();
    Object.assign(video, { paused: true, ended: false, readyState: 4, duration: 200, currentTime: 60 });
    doc.querySelector = (s) => (s === 'video' ? video : null);
    doc.getElementById = () => null;
    Object.assign(win, {
        document: doc, location: { href: 'https://m.youtube.com/watch?v=x' }, navigator: {},
        HTMLMediaElement: Media, Event: function (t) { this.type = t; },
        Date: { now: () => cas }, Object, Math, isFinite,
        setInterval: (f) => { intervali.push(f); return intervali.length; },
        setTimeout: (f, ms) => { casovniki.push({ f, ob: cas + (ms || 0) }); return casovniki.length; },
    });
    win.window = win;
    vm.createContext(win);
    vm.runInContext(OZADJE, win);
    return {
        win, get video() { return video; },
        zamenjaj: (n) => { video = n; },
        pozeni: (koda) => vm.runInContext(koda, win),
        cas: (ms) => { cas += ms; },
        // Tik: najprej zapadli casovniki (nasa zanka), nato nadzornik (interval 500 ms).
        tik: () => {
            const zdaj = casovniki.filter((c) => c.ob <= cas); casovniki = casovniki.filter((c) => c.ob > cas);
            zdaj.forEach((c) => c.f());
            intervali.forEach((f) => f());
        },
    };
}

// Izhodisce: ob odhodu (_safeer_app_bg) je video ustavljen; ob vrnitvi brskalnik _safeer_app_bg pobrise.
function vrnitev(o) {
    o.win._safeer_app_bg = true; o.video.pause(); o.win._safeer_app_bg = false;
    o.cas(30_000);
}

// 1. Brez oznake nadzornik video zazene (to je pricakovano za tujo pavzo; dokaz, da preizkus res tece skozi nadzornik).
{
    const o = okolje(); vrnitev(o);
    o.tik();
    assert.strictEqual(o.video.paused, false, 'nadzornik ni zagnal tuje pavze - preizkus ne preverja prave poti');
}

// 2. Z OSTANI_USTAVLJEN_JS (v = trenutni video) ostane ustavljen tudi po vec tikih in casu.
{
    const o = okolje(); vrnitev(o);
    o.pozeni("var v=document.querySelector('video');" + OSTANI);
    for (let i = 0; i < 12; i++) { o.cas(250); o.tik(); }
    assert.strictEqual(o.video.paused, true, 'video je po pavzi glasbe v ozadju spet zaigral');
    assert.ok(!o.video.klicev, 'play() je bil poklican');
}

// 3. Uporabnik ga potem sam zazene: play() pobrise oznako, nadzornik ga spet varuje pred tujo pavzo.
{
    const o = okolje(); vrnitev(o);
    o.pozeni("var v=document.querySelector('video');" + OSTANI);
    for (let i = 0; i < 12; i++) { o.cas(250); o.tik(); }
    o.video.play();
    o.cas(5_000); o.video.pause(); // tuja pavza (brez uporabnikovega dogodka) se zavrze
    o.tik();
    assert.strictEqual(o.video.paused, false, 'po uporabnikovem zagonu tuja pavza ni bila zavrzena');
}

// 5. Skok na nenalozeno mesto (readyState 1) pred pavzo: po nalaganju (readyState 4) video se vedno ostane ustavljen.
{
    const o = okolje(); vrnitev(o);
    o.video.readyState = 1;
    o.pozeni("var v=document.querySelector('video');" + OSTANI);
    for (let i = 0; i < 3; i++) { o.cas(100); o.tik(); }
    o.video.readyState = 4;
    for (let i = 0; i < 20; i++) { o.cas(100); o.tik(); }
    assert.strictEqual(o.video.paused, true, 'po skoku na nenalozeno mesto je video zaigral');
}

// 6. Naslov se je v ozadju spremenil (YouTube): prva pavza le posodobi naslov, oznaka mora vseeno obveljati.
{
    const o = okolje(); vrnitev(o);
    o.win.location.href = 'https://m.youtube.com/watch?v=y';
    o.pozeni("var v=document.querySelector('video');" + OSTANI);
    for (let i = 0; i < 20; i++) { o.cas(100); o.tik(); }
    assert.strictEqual(o.video.paused, true, 'po spremembi naslova je video zaigral');
}

// 8. Uporabnik med cakanjem (readyState < 2) sam tapne predvajaj: zanka ga ne ustavi.
{
    const o = okolje(); vrnitev(o);
    o.video.readyState = 1;
    o.pozeni("var v=document.querySelector('video');" + OSTANI);
    o.cas(100); o.tik();
    o.win.dispatchEvent({ type: 'pointerdown', isTrusted: true }); o.video.play();
    o.video.readyState = 4;
    for (let i = 0; i < 20; i++) { o.cas(100); o.tik(); }
    assert.strictEqual(o.video.paused, false, 'zanka je ustavila video, ki ga je uporabnik zagnal');
}

// 9. YouTube med cakanjem zamenja <video>: ustavljen ostane novi element (in nanj se postavi _safeer_user_paused).
{
    const o = okolje(); vrnitev(o);
    const star = o.video; star.readyState = 0;
    o.pozeni("var v=document.querySelector('video');" + OSTANI);
    o.cas(100); o.tik();
    const nov = Object.create(Object.getPrototypeOf(star));
    Object.assign(nov, { paused: true, ended: false, readyState: 4, duration: 200, currentTime: 60 });
    o.zamenjaj(nov);
    for (let i = 0; i < 20; i++) { o.cas(100); o.tik(); }
    assert.strictEqual(nov.paused, true, 'novi video je zaigral');
    assert.strictEqual(nov._safeer_user_paused, true, 'novi video nima oznake _safeer_user_paused');
}

// 4. Brez videa skript ne vrze napake.
{
    const o = okolje();
    o.pozeni('var v=null;' + OSTANI);
}

// 7. Okno zanke v JS je enako NADALJUJ_MS.
{
    const vir = fs.readFileSync(path.join(KOREN, 'PredajaGlasbiPravila.kt'), 'utf8');
    const ms = Number((vir.match(/const val NADALJUJ_MS = ([0-9_]+)L/) || [])[1].replace(/_/g, ''));
    assert.ok(OSTANI.includes('Date.now()+' + ms), 'okno OSTANI_USTAVLJEN_JS ni enako NADALJUJ_MS');
}

console.log('predaja_ostani_ustavljen_test: vse OK');

#!/usr/bin/env node
// Preizkus zapiranja vsiljenih oken na YouTubu (UserScriptManager.YT_VSILJENA_OKNA_JS) brez naprave.
//   node tests/yt_vsiljena_okna_test.js
//
// Zakaj (lastnik 20. 12. 2026, posnetek s S25): Deli pod videom je odprl okno, Safeer ga je takoj zaprl in stran je
// skocila na domaco stran YouTuba. Izmerjeno v brskalniku: okno Deli doda v zgodovino #bottom-sheet in ima DVA gumba
// »Zapri« (ytWebScrimHiddenButton in close-button, oba v bottom-sheet-container); vsak klik je korak nazaj, zato je
// zanka, ki je kliknila vse ujemajoce gumbe, sla mimo videa. Pravilo: okno, ki se odpre ob uporabnikovem dotiku,
// ostane odprto; okno, ki se odpre samo, zapremo z enim samim klikom.
'use strict';
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const VIR = fs.readFileSync(path.join(__dirname, '..', 'src', 'main', 'kotlin', 'si', 'safeer', 'tv', 'UserScriptManager.kt'), 'utf8');
const ZACETEK = 'const val YT_VSILJENA_OKNA_JS = """';
const od = VIR.indexOf(ZACETEK);
assert.ok(od > 0, 'YT_VSILJENA_OKNA_JS ni v UserScriptManager.kt');
const KODA = VIR.slice(od + ZACETEK.length, VIR.indexOf('"""', od + ZACETEK.length));
assert.ok(!KODA.includes('$'), 'skripta vsebuje predlogo Kotlina');

// Zanka YouTuba mora klicati to pravilo, ne vec klikati vseh gumbov sama.
const yt = VIR.slice(VIR.indexOf('healErrors: function()'), VIR.indexOf('// 🚫 Odstrani zatemnitev'));
assert.ok(yt.includes('__safeerZapriVsiljena'), 'healErrors ne uporablja __safeerZapriVsiljena');
assert.ok(!/playlistCloseBtns\[pcb\]\.click\(\)/.test(yt), 'healErrors se vedno klikne vsak gumb Zapri');

function okolje() {
    let cas = 1_000_000;
    const poslusalci = {};
    const window = {
        addEventListener(ime, fn) { (poslusalci[ime] = poslusalci[ime] || []).push(fn); },
    };
    const ctx = { window, Date: { now: () => cas } };
    vm.createContext(ctx);
    vm.runInContext(KODA, ctx);
    return {
        window,
        cas: (v) => { cas = v; },
        dotik: (target) => (poslusalci.pointerdown || []).forEach((f) => f({ isTrusted: true, target })),
        tipka: () => (poslusalci.keydown || []).forEach((f) => f({ isTrusted: true, target: {} })),
        zapri: (gumbi) => window.__safeerZapriVsiljena(gumbi),
    };
}

function okno(ime) { return { ime }; }
function gumb(o) { return { klikov: 0, click() { this.klikov++; }, closest() { return o; } }; }

// 1. Uporabnik tapne Deli: okno z dvema gumboma Zapri ostane odprto ves cas (vec obhodov zanke).
{
    const o = okolje();
    o.cas(1_000_000); o.dotik();
    const sheet = okno('deli');
    const g = [gumb(sheet), gumb(sheet)];
    for (let t = 1_000_400; t < 1_030_000; t += 1500) { o.cas(t); o.zapri(g); }
    assert.strictEqual(g[0].klikov + g[1].klikov, 0, 'uporabnikovo okno Deli je bilo zaprto');
}

// 2. Okno, ki se odpre samo (brez dotika): en sam klik, ceprav ima dva gumba in zanka tece veckrat.
{
    const o = okolje();
    const sheet = okno('miks');
    const g = [gumb(sheet), gumb(sheet)];
    for (let t = 1_000_000; t < 1_004_000; t += 350) { o.cas(t); o.zapri(g); }
    assert.strictEqual(g[0].klikov + g[1].klikov, 1, 'vsiljeno okno: pricakovan natanko en klik');
}

// 3. Okno, ki se pojavi dolgo po zadnjem dotiku, je vsiljeno: zapremo ga.
{
    const o = okolje();
    o.cas(1_000_000); o.dotik();
    const sheet = okno('pozno');
    const g = [gumb(sheet)];
    o.cas(1_010_000); o.zapri(g);
    assert.strictEqual(g[0].klikov, 1, 'okno 10 s po dotiku bi se moralo zapreti');
}

// 4. Ko uporabnik okno zapre in se pozneje isti vsebnik odpre sam, ga zapremo (oznaka ne ostane za vedno).
{
    const o = okolje();
    o.cas(1_000_000); o.dotik();
    const sheet = okno('isti');
    const g = [gumb(sheet)];
    o.cas(1_000_500); o.zapri(g);          // uporabnikovo: ostane
    o.cas(1_002_000); o.zapri([]);         // uporabnik ga je zaprl: gumba ni vec
    o.cas(1_020_000); o.zapri(g);          // isti vsebnik se odpre sam
    assert.strictEqual(g[0].klikov, 1, 'ponovno odprt vsebnik brez dotika bi se moral zapreti');
}

// 5. Pregled (najdba 1): dotik PO prvem pojavu okna ga ne naredi uporabnikovega; vsiljeno okno se po 5 s znova zapre.
{
    const o = okolje();
    const sheet = okno('trmasto');
    const g = [gumb(sheet)];
    o.cas(1_000_000); o.zapri(g);          // vsiljeno: klik 1 (okno ostane)
    o.cas(1_001_000); o.dotik();           // uporabnik se dotakne strani
    o.cas(1_006_000); o.zapri(g);          // po 5 s: klik 2
    assert.strictEqual(g[0].klikov, 2, 'dotik po pojavu okna je izklopil zapiranje vsiljenega okna');
}

// 6. Pregled (najdba 2): dotik slicice (povezava) ne odpira okna; miks, ki se odpre ob novem videu, se zapre.
{
    const o = okolje();
    const povezava = { closest: (s) => (s === 'a[href]' ? {} : null) };
    o.cas(1_000_000); o.dotik(povezava);
    const sheet = okno('miks-ob-videu');
    const g = [gumb(sheet)];
    o.cas(1_001_000); o.zapri(g);
    assert.strictEqual(g[0].klikov, 1, 'miks po dotiku slicice bi se moral zapreti');
}

// 7. Pregled (najdba 4): gumba v razlicnih vsebnikih v enem obhodu - najvec en klik (en korak nazaj) na obhod.
{
    const o = okolje();
    const a = [gumb(okno('a')), gumb(okno('b'))];
    o.cas(1_000_000); o.zapri(a);
    assert.strictEqual(a[0].klikov + a[1].klikov, 1, 'v enem obhodu vec kot en klik');
}

// 8. Pregled (Grok, 20. 12. 2026): tipkanje (npr. v iskalnik YouTuba) ni dotik, ki odpre okno - vsiljeno se zapre.
{
    const o = okolje();
    const g = [gumb(okno('vsiljeno-po-tipkanju'))];
    o.cas(1_000_000); o.tipka();
    o.cas(1_000_500); o.zapri(g);
    assert.strictEqual(g[0].klikov, 1, 'tipka je zascitila vsiljeno okno');
}

console.log('yt_vsiljena_okna_test: vse OK');

#!/usr/bin/env bash
# Pravila brskalnika 2.1.242 (sklop 3: velikost besedila, obnova po smrti izrisovalnika, stran napake omrezja, ciscenje podatkov,
# blokator oglasov, izbira zavihka za zaprtje; sklop 5: nacin klika) v navadnem JVM, brez Androida. Vsak preizkus se prevede
# posebej; padec enega ne skrije drugih (izhod 1, ce kaj pade).
#   KOTLINC=/pot/do/kotlinc tests/run_brskalnik_tests.sh
set -uo pipefail
TEST_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(dirname "$TEST_DIR")"
SRC="$PROJECT_DIR/src/main/kotlin"
S="$SRC/si/safeer/tv"
BC="$PROJECT_DIR/libs/bcprov-ed25519-1.78.1.jar:$PROJECT_DIR/libs/okhttp-4.12.0.jar:$PROJECT_DIR/libs/okio-jvm-3.6.0.jar"
TOOLS_DIR="${SAFEER_TOOLS_DIR:-$PROJECT_DIR/.tools}"
KOTLINC="${KOTLINC:-$TOOLS_DIR/kotlinc/bin/kotlinc}"
command -v "$KOTLINC" >/dev/null 2>&1 || KOTLINC="kotlinc"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
PADLO=0

# pozeni <razred> <argument za main ali ""> <datoteke...>
pozeni() {
    local razred="$1" arg="$2"; shift 2
    local jar="$OUT/$razred.jar"
    if "$KOTLINC" -J-Xmx3g -cp "$BC" "$@" -include-runtime -d "$jar" >"$OUT/$razred.log" 2>&1 \
        && java -cp "$jar:$BC" "si.safeer.tv.${razred}Kt" $arg >>"$OUT/$razred.log" 2>&1; then
        tail -1 "$OUT/$razred.log"
    else
        PADLO=$((PADLO + 1)); echo "PADLO $razred"; tail -12 "$OUT/$razred.log"
    fi
}

pozeni BesediloVelikostPravilaTest "" "$S/BesediloVelikostPravila.kt" "$TEST_DIR/BesediloVelikostPravilaTest.kt"
pozeni ObnovaPoSmrtiPravilaTest "$SRC" "$S/ObnovaPoSmrtiPravila.kt" "$TEST_DIR/ObnovaPoSmrtiPravilaTest.kt"
pozeni StranNapakeOmrezjaTest "$SRC" "$S/StranNapakeOmrezja.kt" "$S/SslNapaka.kt" "$TEST_DIR/StranNapakeOmrezjaTest.kt"
pozeni CiscenjePodatkovPravilaTest "$SRC" "$S/CiscenjePodatkovPravila.kt" "$TEST_DIR/CiscenjePodatkovPravilaTest.kt"
pozeni ZrtevZavihkaPravilaTest "" "$S/ZrtevZavihkaPravila.kt" "$TEST_DIR/ZrtevZavihkaPravilaTest.kt"
pozeni SpanjePravilaTest "" "$S/SpanjePravila.kt" "$TEST_DIR/SpanjePravilaTest.kt"
pozeni PredajaGlasbiPravilaTest "" "$S/PredajaGlasbiPravila.kt" "$TEST_DIR/PredajaGlasbiPravilaTest.kt"
# Blokator oglasov: isti viri kot run_adblock_tests.sh.
pozeni AdBlockStikaloTest "$SRC" "$TEST_DIR"/stubs/*.kt \
    "$S/DomainSuffixTrie.kt" "$S/GooglePravila.kt" "$S/ScitGostitelji.kt" "$S/ThreatBlockEngine.kt" "$S/ZascitaZagona.kt" "$S/PresuMerilnik.kt" \
    "$S/AdBlockEngine.kt" "$S/os/Zasebno.kt" "$S/CosmeticFilterEngine.kt" "$S/AbStikala.kt" "$S/SignedThreatIntel.kt" \
    "$SRC/com/safeer/threatfeed/FilterListEngine.kt" "$SRC/com/safeer/threatfeed/SignedThreatFeed.kt" \
    "$SRC/com/safeer/threatfeed/SortedStringTable.kt" "$SRC/com/safeer/threatfeed/BankGuard.kt" \
    "$SRC/com/safeer/threatfeed/BankGuardData.kt" "$SRC/com/safeer/threatfeed/ThreatListAgent.kt" \
    "$TEST_DIR/AdBlockStikaloTest.kt"


if [ "$PADLO" -gt 0 ]; then echo "PADLO: $PADLO"; exit 1; fi
echo "VSE OK"

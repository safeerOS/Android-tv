#!/usr/bin/env bash
# JVM checks for ThreatBlockEngine and the signed feed glue (Android classes stubbed in tests/stubs).
#   KOTLINC=/path/to/kotlinc tests/run_threat_policy_tests.sh
set -euo pipefail
TEST_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(dirname "$TEST_DIR")"
SRC="$PROJECT_DIR/src/main/kotlin"
KOTLINC="${KOTLINC:-kotlinc}"
# ThreatListAgent (HttpsListFetcher) uporablja OkHttp: vsak skok preusmeritve in razresitev imena gresta skozi preverbo naslova (TV3 N3).
BC_JAR="$PROJECT_DIR/libs/bcprov-ed25519-1.78.1.jar:$PROJECT_DIR/libs/okhttp-4.12.0.jar:$PROJECT_DIR/libs/okio-jvm-3.6.0.jar"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
"$KOTLINC" -cp "$BC_JAR" "$TEST_DIR"/stubs/*.kt "$SRC/si/safeer/tv/DomainSuffixTrie.kt" \
    "$SRC/si/safeer/tv/GooglePravila.kt" "$SRC/si/safeer/tv/ScitGostitelji.kt" "$SRC/si/safeer/tv/ThreatBlockEngine.kt" "$SRC/si/safeer/tv/ZascitaZagona.kt" "$SRC/si/safeer/tv/PresuMerilnik.kt" "$SRC/si/safeer/tv/AdBlockEngine.kt" "$SRC/si/safeer/tv/os/Zasebno.kt" "$SRC/si/safeer/tv/SignedThreatIntel.kt" \
    "$SRC/com/safeer/threatfeed/FilterListEngine.kt" \
    "$SRC/com/safeer/threatfeed/SignedThreatFeed.kt" "$SRC/com/safeer/threatfeed/SortedStringTable.kt" "$SRC/com/safeer/threatfeed/BankGuard.kt" \
    "$SRC/com/safeer/threatfeed/BankGuardData.kt" "$SRC/com/safeer/threatfeed/ThreatListAgent.kt" \
    "$TEST_DIR/ThreatPolicyTest.kt" "$TEST_DIR/ZascitaZagonaTest.kt" "$TEST_DIR/ScitGoogleTest.kt" -include-runtime -d "$OUT/threat.jar"
java -cp "$OUT/threat.jar:$BC_JAR" si.safeer.tv.ThreatPolicyTestKt
# Zascita od prve zahteve hladnega zagona (4. 11. 2026): svoj JVM, ker je stanje zapaha enkratno na proces.
java -cp "$OUT/threat.jar:$BC_JAR" si.safeer.tv.ZascitaZagonaTestKt
# Googlovi gostitelji (5. 11. 2026): lazna pot na sites/script blokirana, iskanje in prijava nikoli; svoj JVM (enojec).
java -cp "$OUT/threat.jar:$BC_JAR" si.safeer.tv.ScitGoogleTestKt
"$KOTLINC" "$SRC/com/safeer/threatfeed/BankGuard.kt" "$SRC/com/safeer/threatfeed/BankGuardData.kt" "$TEST_DIR/BankGuardTest.kt" \
    -include-runtime -d "$OUT/bank-guard.jar"
java -cp "$OUT/bank-guard.jar" com.safeer.threatfeed.BankGuardTestKt "$TEST_DIR/bank-guard-cases.json"
"$KOTLINC" -cp "$BC_JAR" "$SRC/com/safeer/threatfeed/ThreatListAgent.kt" "$TEST_DIR/ThreatListAgentTest.kt" "$TEST_DIR/HttpsListFetcherPreverbaTest.kt" -include-runtime -d "$OUT/list-agent.jar"
java -cp "$OUT/list-agent.jar:$BC_JAR" com.safeer.threatfeed.ThreatListAgentTestKt
# Prenos seznamov: vsak skok preusmeritve in razresitev imena prek preverbe zasebnih naslovov, pripenjanje naslova (slepi pregled TV3, N3).
java -cp "$OUT/list-agent.jar:$BC_JAR" com.safeer.threatfeed.HttpsListFetcherPreverbaTestKt
"$KOTLINC" "$TEST_DIR/stubs/JSONObject.kt" "$SRC/com/safeer/threatfeed/SponsorBlock.kt" "$SRC/com/safeer/threatfeed/BankGuard.kt" "$SRC/com/safeer/threatfeed/BankGuardData.kt" \
    "$TEST_DIR/SponsorBlockTest.kt" -include-runtime -d "$OUT/sponsorblock.jar"
java -cp "$OUT/sponsorblock.jar" com.safeer.threatfeed.SponsorBlockTestKt
"$KOTLINC" "$SRC/com/safeer/threatfeed/FilterListEngine.kt" "$TEST_DIR/FilterListEngineTest.kt" -include-runtime -d "$OUT/filter-list.jar"
java -cp "$OUT/filter-list.jar" com.safeer.threatfeed.FilterListEngineTestKt
"$KOTLINC" "$SRC/si/safeer/tv/PrijavnaOkna.kt" "$TEST_DIR/PrijavnaOknaTest.kt" -include-runtime -d "$OUT/prijavna-okna.jar"
java -cp "$OUT/prijavna-okna.jar" si.safeer.tv.PrijavnaOknaTestKt
"$KOTLINC" "$SRC/si/safeer/tv/os/Relevantnost.kt" "$TEST_DIR/RelevantnostTest.kt" -include-runtime -d "$OUT/relevantnost.jar"
java -cp "$OUT/relevantnost.jar" si.safeer.tv.os.RelevantnostTestKt

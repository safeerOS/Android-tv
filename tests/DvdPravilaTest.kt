package si.safeer.tv.os

/** Pregled D1, najdba 1: pokvarjen ISO z dolzino korenske mape 0 ne sme sprozitev branja z dolzino 0. */
fun main() {
    val p = DvdPravila
    check(p.dolzinaMape(0) == 0)
    check(!p.smemBrati(p.dolzinaMape(0))) { "dolzina 0 ni dovoljena" }
    check(!p.smemBrati(-1))
    check(p.smemBrati(p.dolzinaMape(2048)))
    check(p.dolzinaMape(10_000_000) == 64 * 2048) { "meja 64 sektorjev" }
    check(p.smemBrati(p.dolzinaMape(10_000_000)))
    println("DvdPravilaTest: OK")
}

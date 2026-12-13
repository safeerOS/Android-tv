package si.safeer.tv.os

fun main() {
    val p = ZaslonVnosPravila
    // C22: stranska gumba miske (BACK = 8, FORWARD = 16) ne smeta postati levi klik.
    check(p.gumbMiske(1) == "levi" && p.gumbMiske(2) == "desni" && p.gumbMiske(4) == "srednji") { "glavni gumbi" }
    check(p.gumbMiske(8) == null) { "BUTTON_BACK: ne posiljaj" }
    check(p.gumbMiske(16) == null) { "BUTTON_FORWARD: ne posiljaj" }
    check(p.gumbMiske(0) == null) { "brez gumba: ne posiljaj" }
    println("ZaslonVnosPravilaTest: OK")
}

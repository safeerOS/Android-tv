package si.safeer.tv.os

/** Cista pravila vnosa miske za zaslon racunalnika (brez Androida). */
object ZaslonVnosPravila {
    // Vrednosti MotionEvent.BUTTON_PRIMARY / SECONDARY / TERTIARY (BACK = 8 in FORWARD = 16 nista podprta).
    private const val PRIMARY = 1
    private const val SECONDARY = 2
    private const val TERTIARY = 4

    /** Gumb miske za racunalnik; null = ne posiljaj (stranska gumba nazaj/naprej niso levi klik). */
    fun gumbMiske(actionButton: Int): String? = when (actionButton) {
        PRIMARY -> "levi"
        SECONDARY -> "desni"
        TERTIARY -> "srednji"
        else -> null
    }
}

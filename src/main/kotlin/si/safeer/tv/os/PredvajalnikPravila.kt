package si.safeer.tv.os

/** Cista pravila PredvajalnikActivity (video/glasba z racunalnika), preizkusljiva brez Androida. */
object PredvajalnikPravila {
    private const val KONEC_MEJA_MS = 5_000L

    /**
     * Kje nadaljujemo po vrnitvi na zaslon (onStop sprosti predvajalnik): od shranjenega polozaja; 0, ce polozaja ni
     * ali je predvajanje ze skoraj na koncu (nadaljevanje zadnjih sekund bi takoj zaprlo zaslon).
     */
    fun polozajPoVrnitvi(polozajMs: Long, trajanjeMs: Long): Long = when {
        polozajMs <= 0L -> 0L
        trajanjeMs > 0L && polozajMs >= trajanjeMs - KONEC_MEJA_MS -> 0L
        else -> polozajMs
    }

    /** Cilj preskoka (premik v ms): nikoli pod 0, pri kratkem mediju (< 500 ms) ne negativen. */
    fun ciljPremika(polozajMs: Long, premikMs: Long, trajanjeMs: Long): Long {
        val cilj = (polozajMs + premikMs).coerceAtLeast(0L)
        return if (trajanjeMs > 0L) minOf(cilj, (trajanjeMs - 500L).coerceAtLeast(0L)) else cilj
    }
}

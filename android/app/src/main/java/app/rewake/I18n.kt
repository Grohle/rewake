package app.rewake

import java.util.Locale

/**
 * Lightweight runtime i18n (English / Spanish) that works from any thread and without a Context.
 * Setting "language": "auto" (follow the system), "en" or "es".
 */
object I18n {
    @Volatile private var app: Boolean = Locale.getDefault().language == "es"
    /** Per-thread override: a voice turn answers in the language you spoke, whatever the app language is. */
    private val turn = ThreadLocal<Boolean?>()

    val spanish: Boolean get() = turn.get() ?: app

    /** Runs [block] on this thread with the given language (true = Spanish). */
    fun <T> with(spanish: Boolean, block: () -> T): T {
        val prev = turn.get()
        turn.set(spanish)
        try { return block() } finally { turn.set(prev) }
    }

    val locale: Locale get() = if (spanish) Locale("es", "ES") else Locale.US

    fun apply(setting: String) {
        app = when (setting) {
            "es" -> true
            "en" -> false
            else -> Locale.getDefault().language == "es"
        }
    }
}

/** Returns the English or Spanish text depending on the current language. */
fun tr(en: String, es: String): String = if (I18n.spanish) es else en

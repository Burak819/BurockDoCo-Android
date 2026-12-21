package com.burock.doco.engine

/** Removes session cookies from any text before it reaches the screen or a file. */
object Redactor {
    private val pairs =
        Regex("""(?i)\b(sessionid|csrftoken|ds_user_id|rur|mid|ig_did|datr|x-csrftoken|c_user|xs|fr|sb)(["']?\s*[=:]\s*["']?)[^;\s"',}]+""")

    @Volatile
    private var secrets = emptySet<String>()

    /** They count until the app ends: a program that is still running may name a session the user has just removed. */
    @Synchronized
    fun addSecrets(values: Collection<String>) {
        secrets = secrets + values.filter { it.length >= 6 }
    }

    @Synchronized
    internal fun forget() {
        secrets = emptySet()
    }

    fun clean(text: String): String {
        var out = text
        secrets.sortedByDescending { it.length }.forEach { out = out.replace(it, "***") }
        return pairs.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}***" }
    }
}

package com.burock.doco.engine

/** Removes session cookies from any text before it reaches the screen or a file. */
object Redactor {
    private val pairs = Regex("""(?i)\b(sessionid|csrftoken|ds_user_id|rur|mid|ig_did|datr|x-csrftoken)(["']?\s*[=:]\s*["']?)[^;\s"',}]+""")

    @Volatile
    private var secrets: List<String> = emptyList()

    fun setSecrets(values: Collection<String>) {
        secrets = values.filter { it.length >= 6 }.distinct().sortedByDescending { it.length }
    }

    fun clean(text: String): String {
        var out = text
        secrets.forEach { out = out.replace(it, "***") }
        return pairs.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}***" }
    }
}

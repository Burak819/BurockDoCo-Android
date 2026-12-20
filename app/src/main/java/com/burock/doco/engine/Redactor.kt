package com.burock.doco.engine

/** Removes session cookies from any text before it reaches the screen or a file. */
object Redactor {
    private val pairs =
        Regex("""(?i)\b(sessionid|csrftoken|ds_user_id|rur|mid|ig_did|datr|x-csrftoken|c_user|xs|fr|sb)(["']?\s*[=:]\s*["']?)[^;\s"',}]+""")

    @Volatile
    private var secrets = emptyMap<Platform, List<String>>()

    @Synchronized
    fun setSecrets(platform: Platform, values: Collection<String>) {
        secrets = secrets + (platform to values.filter { it.length >= 6 }.distinct())
    }

    fun clean(text: String): String {
        var out = text
        secrets.values.flatten().sortedByDescending { it.length }.forEach { out = out.replace(it, "***") }
        return pairs.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}***" }
    }
}

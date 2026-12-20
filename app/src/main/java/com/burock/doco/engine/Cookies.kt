package com.burock.doco.engine

/* cookies.txt ("Netscape format"), which yt-dlp and gallery-dl read. The rules of the desktop's accounts.rs. */

/** The cookies that prove somebody is signed in. */
private val SESSION_COOKIES = mapOf(Platform.INSTAGRAM to listOf("sessionid"), Platform.FACEBOOK to listOf("c_user", "xs"))

/** The site that [Platform]'s cookies belong to. */
internal val Platform.site get() = "${name.lowercase()}.com"

/** [line] as it stood in the file; [expires] in seconds, 0 for "until the browser is closed". */
internal class Cookie(val line: String, val domain: String, val expires: Long, val name: String, val value: String)

internal fun parseCookies(text: String): List<Cookie> = text.lines().mapNotNull { line ->
    val body = line.removePrefix("#HttpOnly_")
    if (body.startsWith("#")) return@mapNotNull null
    val parts = body.split('\t')
    if (parts.size < 7) null
    else Cookie(line, parts[0].trimStart('.').lowercase(), parts[4].trim().toLongOrNull() ?: 0, parts[5], parts[6])
}

internal fun List<Cookie>.of(platform: Platform) = filter { it.domain == platform.site || it.domain.endsWith(".${platform.site}") }

/** True if all cookies of a session are there and not expired at [now] (seconds). */
internal fun hasSession(cookies: List<Cookie>, platform: Platform, now: Long) = SESSION_COOKIES[platform].orEmpty().let { names ->
    names.isNotEmpty() && names.all { name ->
        cookies.of(platform).any { it.name == name && it.value.isNotEmpty() && it.value != "0" && (it.expires == 0L || it.expires > now) }
    }
}

internal fun netscape(cookies: List<Cookie>) = "# Netscape HTTP Cookie File\n" + cookies.joinToString("") { it.line + "\n" }

/** What a login page left: names and values without dates, so they get one a year from [now]. */
internal fun netscape(cookies: Map<String, String>, platform: Platform, now: Long) = netscape(
    cookies.map { (name, value) ->
        val expires = now + 365 * 24 * 3600
        Cookie(".${platform.site}\tTRUE\t/\tTRUE\t$expires\t$name\t$value", platform.site, expires, name, value)
    },
)

/** The sessions in a cookies.txt the user chose, each with only its own site's cookies; throws the error to show if there are none. */
internal fun importedSessions(text: String, now: Long): Map<Platform, String> {
    val cookies = parseCookies(text)
    if (cookies.isEmpty()) throw EngineError(ErrorCode.COOKIES_INVALID)
    return SESSION_COOKIES.keys.filter { hasSession(cookies, it, now) }.associateWith { netscape(cookies.of(it)) }
        .ifEmpty { throw EngineError(ErrorCode.COOKIES_NO_SESSION) }
}

/** Instagram / Facebook user names: letters, digits, dots and underscores. */
internal fun cleanUsername(name: String?) = name?.trim()?.trimStart('@')?.takeIf { Regex("[A-Za-z0-9._]{1,64}").matches(it) }

/** "https://www.facebook.com/kullanici" → "kullanici": where facebook.com/me leads. */
internal fun facebookName(location: String?): String? {
    val path = location?.substringAfter("://")?.substringAfter('/', "")?.substringBefore('?')?.trim('/') ?: return null
    return cleanUsername(path)?.takeIf { it.lowercase() !in setOf("profile.php", "me", "login", "login.php", "checkpoint", "home.php") }
}

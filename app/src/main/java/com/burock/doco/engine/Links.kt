package com.burock.doco.engine

/** Shared text often carries a title next to the link; returns only the first http(s) link. */
fun firstLink(text: String?): String? =
    text?.let { Regex("""https?://[^\s<>"]+""").find(it)?.value?.trimEnd('.', ',', ')', '!') }

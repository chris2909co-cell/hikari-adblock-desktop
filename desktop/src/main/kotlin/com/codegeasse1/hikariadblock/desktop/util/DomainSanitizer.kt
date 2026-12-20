package com.codegeasse1.hikariadblock.desktop.util

/**
 * Normalizes user-entered domains, URLs, and hosts into a canonical lowercase
 * domain (or wildcard domain like `*.example.com`) suitable for DNS matching.
 */
object DomainSanitizer {

    private val VALID_HOST_REGEX = Regex(
        "^(\\*\\.)?[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$"
    )

    fun sanitizeDomain(raw: String): String {
        var s = raw.trim().lowercase()
        if (s.isEmpty()) return ""

        if (s.startsWith("@@||")) s = s.removePrefix("@@||")
        else if (s.startsWith("@@")) s = s.removePrefix("@@")
        if (s.startsWith("||")) s = s.removePrefix("||")
        if (s.endsWith("^")) s = s.removeSuffix("^")

        val schemeIdx = s.indexOf("://")
        if (schemeIdx >= 0) {
            s = s.substring(schemeIdx + 3)
        }

        val atIdx = s.lastIndexOf('@')
        if (atIdx >= 0) {
            s = s.substring(atIdx + 1)
        }

        val cutIdx = s.indexOfAny(charArrayOf('/', '?', '#'))
        if (cutIdx >= 0) {
            s = s.substring(0, cutIdx)
        }

        if (s.startsWith("[")) {
            val closeBracket = s.indexOf(']')
            if (closeBracket > 1) {
                s = s.substring(1, closeBracket)
            }
        } else {
            val colonIdx = s.indexOf(':')
            if (colonIdx > 0) {
                s = s.substring(0, colonIdx)
            }
        }

        s = s.trimEnd('.')
        if (s.isEmpty() || s.contains("..")) return ""

        return if (VALID_HOST_REGEX.matches(s)) s else ""
    }
}

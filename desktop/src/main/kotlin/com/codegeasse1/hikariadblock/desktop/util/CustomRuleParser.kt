package com.codegeasse1.hikariadblock.desktop.util

import com.codegeasse1.hikariadblock.desktop.model.CustomDnsRule
import com.codegeasse1.hikariadblock.desktop.model.RuleType
import java.util.UUID

/**
 * Parses and formats Adblock-style and plain DNS rules (`||example.com^`,
 * `@@||example.com^`, `*.ads.example.com`, `! comments`).
 */
object CustomRuleParser {

    private val DOMAIN_REGEX = Regex(
        "^(\\*\\.)*[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?)*$"
    )

    fun parseRule(ruleText: String): CustomDnsRule? {
        val trimmed = ruleText.trim()
        if (trimmed.isEmpty()) return null

        return when {
            trimmed.startsWith("!") || trimmed.startsWith("#") -> {
                CustomDnsRule(
                    id = UUID.randomUUID().toString(),
                    rule = trimmed,
                    ruleType = RuleType.COMMENT,
                    domain = "",
                    isEnabled = true
                )
            }

            trimmed.startsWith("@@||") -> {
                val raw = trimmed.removePrefix("@@||").substringBefore("^").substringBefore("$").trim()
                val domain = DomainSanitizer.sanitizeDomain(raw)
                if (domain.isEmpty() || !isValidDomain(domain)) return null
                CustomDnsRule(
                    id = UUID.randomUUID().toString(),
                    rule = trimmed,
                    ruleType = RuleType.ALLOW,
                    domain = domain,
                    isEnabled = true
                )
            }

            trimmed.startsWith("@@") -> {
                val raw = trimmed.removePrefix("@@").substringBefore("^").substringBefore("$").trim()
                val domain = DomainSanitizer.sanitizeDomain(raw)
                if (domain.isEmpty() || !isValidDomain(domain)) return null
                CustomDnsRule(
                    id = UUID.randomUUID().toString(),
                    rule = trimmed,
                    ruleType = RuleType.ALLOW,
                    domain = domain,
                    isEnabled = true
                )
            }

            trimmed.startsWith("||") -> {
                val raw = trimmed.removePrefix("||").substringBefore("^").substringBefore("$").trim()
                val domain = DomainSanitizer.sanitizeDomain(raw)
                if (domain.isEmpty() || !isValidDomain(domain)) return null
                CustomDnsRule(
                    id = UUID.randomUUID().toString(),
                    rule = trimmed,
                    ruleType = RuleType.BLOCK,
                    domain = domain,
                    isEnabled = true
                )
            }

            else -> {
                val domain = DomainSanitizer.sanitizeDomain(trimmed)
                if (domain.isEmpty() || !isValidDomain(domain)) return null
                CustomDnsRule(
                    id = UUID.randomUUID().toString(),
                    rule = trimmed,
                    ruleType = RuleType.BLOCK,
                    domain = domain,
                    isEnabled = true
                )
            }
        }
    }

    fun parseRules(rulesText: String): List<CustomDnsRule> =
        rulesText.lines().mapNotNull(::parseRule)

    fun isValidDomain(domain: String): Boolean {
        if (domain.isEmpty() || domain.startsWith(".") || domain.endsWith(".") || domain.contains("..")) {
            return false
        }
        return DOMAIN_REGEX.matches(domain)
    }

    fun formatBlockRule(domain: String, useAdblockFormat: Boolean = true): String =
        if (useAdblockFormat) "||${domain.lowercase()}^" else domain.lowercase()

    fun formatAllowRule(domain: String): String = "@@||${domain.lowercase()}^"
}

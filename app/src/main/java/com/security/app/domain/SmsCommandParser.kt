package com.security.app.domain

enum class SmsCommandType {
    STOLEN,
    STOP,
    LOCATE
}

data class ParsedSmsCommand(
    val type: SmsCommandType,
    val pin: String?
)

/**
 * Pure parser and phone-number matcher for case-insensitive SMS commands:
 * - "STOLEN <PIN>" -> start emergency mode
 * - "STOP <PIN>" -> stop emergency mode
 * - "LOCATE <PIN>" -> send one location reply, no alarm
 * Malformed messages are returned as null and silently ignored.
 */
object SmsCommandParser {

    private val commandRegex = Regex(
        pattern = "^\\s*(STOLEN|STOP|LOCATE)(?:\\s+(\\S+))?\\s*$",
        option = RegexOption.IGNORE_CASE
    )

    fun parse(body: String?): ParsedSmsCommand? {
        if (body.isNullOrBlank()) return null
        val match = commandRegex.matchEntire(body.trim()) ?: return null
        val cmd = when (match.groupValues[1].uppercase()) {
            "STOLEN" -> SmsCommandType.STOLEN
            "STOP" -> SmsCommandType.STOP
            "LOCATE" -> SmsCommandType.LOCATE
            else -> return null
        }
        val pin = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
        return ParsedSmsCommand(type = cmd, pin = pin)
    }

    /**
     * Normalizes phone numbers for comparison across international / national formatting
     * (e.g., "+1 (555) 123-4567" vs "5551234567" vs "5551234").
     */
    fun normalizePhone(phone: String): String {
        val trimmed = phone.trim()
        val hasPlus = trimmed.startsWith("+")
        val digitsOnly = trimmed.filter { it.isDigit() }
        return if (hasPlus && digitsOnly.isNotEmpty()) "+$digitsOnly" else digitsOnly
    }

    fun isTrustedSender(sender: String, trustedNumbers: List<String>): Boolean {
        val normalizedSender = sender.filter { it.isDigit() }
        if (normalizedSender.isEmpty()) return false
        return trustedNumbers.any { trusted ->
            val normalizedTrusted = trusted.filter { it.isDigit() }
            if (normalizedTrusted.isEmpty()) return@any false
            if (normalizedSender == normalizedTrusted) return@any true
            // Match last 10 digits if both numbers have >= 7 digits (handles country code differences)
            val minCompare = minOf(normalizedSender.length, normalizedTrusted.length, 10)
            minCompare >= 7 && normalizedSender.takeLast(minCompare) == normalizedTrusted.takeLast(minCompare)
        }
    }
}

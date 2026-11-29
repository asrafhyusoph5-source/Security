package com.security.app.domain

import com.security.app.data.model.BuiltInCommandRole
import com.security.app.data.model.CommandConfig
import com.security.app.data.model.CommandProfile

enum class SmsCommandType {
    STOLEN,
    STOP,
    LOCATE,
    CUSTOM
}

data class ParsedSmsCommand(
    val type: SmsCommandType,
    val keyword: String,
    val profile: CommandProfile,
    val pin: String?
)

/**
 * Pure parser and phone-number matcher for case-insensitive SMS commands driven by
 * configurable CommandProfiles (defaults: STOLEN, STOP, LOCATE, plus custom commands such as
 * ALARM, FLASH, SILENT, WIPEALERT).
 * Malformed or disabled commands return null and are silently ignored.
 */
object SmsCommandParser {

    private val commandRegex = Regex(
        pattern = "^\\s*([A-Za-z0-9_-]{2,24})(?:\\s+(\\S+))?\\s*$"
    )

    fun parse(
        body: String?,
        profiles: List<CommandProfile> = CommandConfig.defaultCommandProfiles()
    ): ParsedSmsCommand? {
        if (body.isNullOrBlank()) return null
        val match = commandRegex.matchEntire(body.trim()) ?: return null
        val keywordToken = match.groupValues[1].trim()
        val matchedProfile = profiles.firstOrNull { profile ->
            profile.enabled && profile.keyword.equals(keywordToken, ignoreCase = true)
        } ?: return null

        val cmdType = when (matchedProfile.role) {
            BuiltInCommandRole.STOLEN -> SmsCommandType.STOLEN
            BuiltInCommandRole.STOP -> SmsCommandType.STOP
            BuiltInCommandRole.LOCATE -> SmsCommandType.LOCATE
            BuiltInCommandRole.CUSTOM -> SmsCommandType.CUSTOM
        }
        val pin = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
        return ParsedSmsCommand(
            type = cmdType,
            keyword = matchedProfile.keyword.uppercase(),
            profile = matchedProfile,
            pin = pin
        )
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

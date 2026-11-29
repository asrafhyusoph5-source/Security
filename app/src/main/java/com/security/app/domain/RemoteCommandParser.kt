package com.security.app.domain

import java.util.Locale

enum class RemoteActionType {
    SIREN,
    FLASHLIGHT,
    START_EMERGENCY,
    STOP_EMERGENCY,
    LOCATE_NOW,
    SET_INTERVAL,
    UPDATE_MESSAGE,
    UNKNOWN
}

object RemoteCommandParser {

    fun normalizeAction(rawAction: String): String =
        rawAction.trim().uppercase(Locale.US)

    fun classifyAction(rawAction: String): RemoteActionType {
        return when (normalizeAction(rawAction)) {
            "SIREN", "ALARM", "SIREN_ON", "SIREN_OFF", "ALARM_ON", "ALARM_OFF" ->
                RemoteActionType.SIREN

            "FLASHLIGHT", "FLASH", "TORCH",
            "FLASH_ON", "FLASH_OFF",
            "FLASHLIGHT_ON", "FLASHLIGHT_OFF" ->
                RemoteActionType.FLASHLIGHT

            "START_EMERGENCY" -> RemoteActionType.START_EMERGENCY
            "STOP_EMERGENCY" -> RemoteActionType.STOP_EMERGENCY
            "LOCATE_NOW" -> RemoteActionType.LOCATE_NOW
            "SET_INTERVAL" -> RemoteActionType.SET_INTERVAL
            "UPDATE_MESSAGE" -> RemoteActionType.UPDATE_MESSAGE
            else -> RemoteActionType.UNKNOWN
        }
    }

    /**
     * Determines desired ON/OFF state for SIREN / FLASHLIGHT remote commands:
     * 1. Explicit _ON / _OFF suffix in the action name always wins.
     * 2. Otherwise checks params.enabled, params.on, params.state, params.value
     *    supporting booleans, numbers (0/1), or strings ("on"/"off", "true"/"false").
     * 3. If no state is given, toggles [currentState].
     */
    fun resolveDesiredToggleState(
        rawAction: String,
        params: Map<String, Any?>,
        currentState: Boolean
    ): Boolean {
        val normalized = normalizeAction(rawAction)
        if (normalized.endsWith("_ON")) return true
        if (normalized.endsWith("_OFF")) return false

        val candidateKeys = listOf("enabled", "on", "state", "value")
        for (key in candidateKeys) {
            if (!params.containsKey(key)) continue
            val parsed = parseBooleanParam(params[key])
            if (parsed != null) return parsed
        }

        return !currentState
    }

    fun shouldUseSosStrobe(params: Map<String, Any?>): Boolean {
        val sosFlag = parseBooleanParam(params["sos"]) == true ||
            parseBooleanParam(params["strobe"]) == true
        val mode = (params["mode"] as? String)?.trim()?.lowercase(Locale.US)
        return sosFlag || mode == "sos" || mode == "strobe"
    }

    private fun parseBooleanParam(raw: Any?): Boolean? = when (raw) {
        is Boolean -> raw
        is Number -> raw.toInt() != 0
        is String -> when (raw.trim().lowercase(Locale.US)) {
            "on", "true", "1", "yes", "enable", "enabled", "start", "active" -> true
            "off", "false", "0", "no", "disable", "disabled", "stop", "inactive" -> false
            else -> null
        }
        else -> null
    }
}

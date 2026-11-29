package com.security.app

import com.security.app.data.model.CommandConfig
import com.security.app.domain.SmsCommandParser
import com.security.app.domain.SmsCommandType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsCommandParserTest {

    @Test
    fun `parses case insensitive default commands with pin`() {
        val stolen = SmsCommandParser.parse("  stolen 1234 ")
        assertNotNull(stolen)
        assertEquals(SmsCommandType.STOLEN, stolen?.type)
        assertEquals("1234", stolen?.pin)

        val stop = SmsCommandParser.parse("StOp 9988")
        assertNotNull(stop)
        assertEquals(SmsCommandType.STOP, stop?.type)
        assertEquals("9988", stop?.pin)

        val locate = SmsCommandParser.parse("LOCATE 0000")
        assertNotNull(locate)
        assertEquals(SmsCommandType.LOCATE, locate?.type)
        assertEquals("0000", locate?.pin)
    }

    @Test
    fun `parses user-defined custom command profiles and ignores disabled ones`() {
        val profiles = CommandConfig.defaultCommandProfiles() + CommandConfig.presetTemplates()
        val alarm = SmsCommandParser.parse("alarm 4321", profiles)
        assertNotNull(alarm)
        assertEquals(SmsCommandType.CUSTOM, alarm?.type)
        assertEquals("ALARM", alarm?.keyword)
        assertTrue(alarm?.profile?.siren == true)
        assertFalse(alarm?.profile?.flashlightSos == true)

        val flash = SmsCommandParser.parse("FLASH 4321", profiles)
        assertNotNull(flash)
        assertTrue(flash?.profile?.flashlightSos == true)
        assertFalse(flash?.profile?.siren == true)

        val silent = SmsCommandParser.parse("SiLeNt 4321", profiles)
        assertNotNull(silent)
        assertTrue(silent?.profile?.gpsTracking == true)
        assertFalse(silent?.profile?.siren == true)
        assertFalse(silent?.profile?.lockScreenMessage == true)

        val disabledProfiles = profiles.map {
            if (it.keyword == "ALARM") it.copy(enabled = false) else it
        }
        assertNull(SmsCommandParser.parse("ALARM 4321", disabledProfiles))
    }

    @Test
    fun `parses command without pin when trusted bypass is checked`() {
        val cmd = SmsCommandParser.parse("STOLEN")
        assertNotNull(cmd)
        assertEquals(SmsCommandType.STOLEN, cmd?.type)
        assertNull(cmd?.pin)
    }

    @Test
    fun `ignores malformed messages silently`() {
        assertNull(SmsCommandParser.parse(""))
        assertNull(SmsCommandParser.parse("Hey are you home?"))
        assertNull(SmsCommandParser.parse("STOLEN 1234 extra tokens"))
        assertNull(SmsCommandParser.parse("HELP 1234"))
    }

    @Test
    fun `matches trusted numbers across formatting differences`() {
        val trusted = listOf("+1 (555) 867-5309", "5551234")
        assertTrue(SmsCommandParser.isTrustedSender("15558675309", trusted))
        assertTrue(SmsCommandParser.isTrustedSender("5558675309", trusted))
        assertTrue(SmsCommandParser.isTrustedSender("555-1234", trusted))
        assertFalse(SmsCommandParser.isTrustedSender("5559999", trusted))
    }
}

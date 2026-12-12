package com.example.classview

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class ProtocolTest {
    @Test
    fun parseCommand_parsesAllValidCommands() {
        assertEquals(Command.LOCK, parseCommand("""{"type":"cmd","cmd":"lock"}"""))
        assertEquals(Command.UNLOCK, parseCommand("""{"type":"cmd","cmd":"unlock"}"""))
        assertEquals(Command.FOCUS_ON, parseCommand("""{"type":"cmd","cmd":"focus_on"}"""))
        assertEquals(Command.FOCUS_OFF, parseCommand("""{"type":"cmd","cmd":"focus_off"}"""))
    }

    @Test
    fun parseCommand_ignoresBadInputAndUnknownCommands() {
        assertNull(parseCommand("not json"))
        assertNull(parseCommand("[1, 2, 3]"))
        assertNull(parseCommand("""{"type":"status","cmd":"lock"}"""))
        assertNull(parseCommand("""{"type":"cmd","cmd":"wipe_device"}"""))
        assertNull(parseCommand("""{"type":"cmd"}"""))
    }

    @Test
    fun studentState_afterTransitionsLockedAndFocusIndependently() {
        val initial = StudentState()
        val locked = initial.after(Command.LOCK)
        assertEquals(StudentState(locked = true, focus = false), locked)

        val both = locked.after(Command.FOCUS_ON)
        assertEquals(StudentState(locked = true, focus = true), both)

        val focusOnly = both.after(Command.UNLOCK)
        assertEquals(StudentState(locked = false, focus = true), focusOnly)

        val clear = focusOnly.after(Command.FOCUS_OFF)
        assertEquals(StudentState(locked = false, focus = false), clear)
    }

    @Test
    fun statusMessage_serializesExpectedJson() {
        val json = JSONObject(statusMessage(StudentState(locked = true, focus = false)))
        assertEquals("status", json.getString("type"))
        assertEquals(true, json.getBoolean("locked"))
        assertEquals(false, json.getBoolean("focus"))
    }

    @Test
    fun frameMessage_encodesJpegAsBase64() {
        val raw = byteArrayOf(1, 2, 3, 4, -1)
        val json = JSONObject(frameMessage(raw))
        assertEquals("frame", json.getString("type"))
        assertEquals(Base64.getEncoder().encodeToString(raw), json.getString("jpeg"))
    }

    @Test
    fun classSocket_backoffDoublesAndCapsAtThirtySeconds() {
        assertEquals(1_000L, ClassSocket.backoffDelayMs(0))
        assertEquals(2_000L, ClassSocket.backoffDelayMs(1))
        assertEquals(4_000L, ClassSocket.backoffDelayMs(2))
        assertEquals(8_000L, ClassSocket.backoffDelayMs(3))
        assertEquals(16_000L, ClassSocket.backoffDelayMs(4))
        assertEquals(30_000L, ClassSocket.backoffDelayMs(5))
        assertEquals(30_000L, ClassSocket.backoffDelayMs(99))
    }
}

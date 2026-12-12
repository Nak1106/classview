package com.example.classview

import org.json.JSONException
import org.json.JSONObject
import java.util.Base64

enum class Command { LOCK, UNLOCK, FOCUS_ON, FOCUS_OFF }

data class StudentState(val locked: Boolean = false, val focus: Boolean = false)

fun parseCommand(text: String): Command? = try {
    val obj = JSONObject(text)
    if (obj.optString("type") != "cmd") {
        null
    } else {
        when (obj.optString("cmd")) {
            "lock" -> Command.LOCK
            "unlock" -> Command.UNLOCK
            "focus_on" -> Command.FOCUS_ON
            "focus_off" -> Command.FOCUS_OFF
            else -> null // unknown commands are ignored, never crash
        }
    }
} catch (e: JSONException) {
    null
}

fun StudentState.after(cmd: Command): StudentState = when (cmd) {
    Command.LOCK -> copy(locked = true)
    Command.UNLOCK -> copy(locked = false)
    Command.FOCUS_ON -> copy(focus = true)
    Command.FOCUS_OFF -> copy(focus = false)
}

fun statusMessage(s: StudentState): String =
    JSONObject()
        .put("type", "status")
        .put("locked", s.locked)
        .put("focus", s.focus)
        .toString()

fun frameMessage(jpeg: ByteArray): String =
    JSONObject()
        .put("type", "frame")
        .put("jpeg", Base64.getEncoder().encodeToString(jpeg))
        .toString()

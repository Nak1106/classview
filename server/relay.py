"""FastAPI WebSocket relay for ClassView student screens and teacher commands."""

from __future__ import annotations

import json
import logging
from typing import Any

from fastapi import FastAPI, WebSocket, WebSocketDisconnect

logger = logging.getLogger("classview.relay")

VALID_STUDENT_TYPES = frozenset({"frame", "status"})
VALID_COMMANDS = frozenset({"lock", "unlock", "focus_on", "focus_off"})

app = FastAPI(title="ClassView Relay")

students: dict[str, WebSocket] = {}
teachers: set[WebSocket] = set()


@app.get("/health")
async def health() -> dict[str, Any]:
    """Return current relay status along with connected student IDs and teacher count."""
    return {
        "status": "ok",
        "students": sorted(students.keys()),
        "teachers": len(teachers),
    }


def parse(text: str) -> dict[str, Any] | None:
    """Parse a raw text payload into a JSON object dict, returning None if invalid."""
    try:
        msg = json.loads(text)
        return msg if isinstance(msg, dict) else None
    except json.JSONDecodeError:
        return None


async def close_quietly(websocket: WebSocket, code: int = 1000, reason: str = "") -> None:
    """Close a WebSocket without raising if it is already disconnected."""
    try:
        await websocket.close(code=code, reason=reason)
    except Exception:
        pass


async def broadcast_to_teachers(message: dict[str, Any]) -> None:
    """Send a JSON message to all connected teachers, dropping any dead sockets."""
    payload = json.dumps(message)
    dead: list[WebSocket] = []

    for teacher in list(teachers):
        try:
            await teacher.send_text(payload)
        except Exception:
            dead.append(teacher)

    for teacher in dead:
        teachers.discard(teacher)
        await close_quietly(teacher)


async def send_presence(sid: str, online: bool) -> None:
    """Broadcast a student's online/offline presence update to all teachers."""
    await broadcast_to_teachers(
        {"type": "presence", "student": sid, "online": online}
    )


async def register_student(sid: str, websocket: WebSocket) -> None:
    """Accept a student socket, replace any stale socket for sid, and notify teachers."""
    await websocket.accept()
    stale = students.get(sid)
    students[sid] = websocket

    if stale is not None and stale is not websocket:
        logger.info("Replacing stale WebSocket for student %s", sid)
        await close_quietly(stale, code=1000, reason="Replaced by newer connection")

    await send_presence(sid, online=True)


async def unregister_student(sid: str, websocket: WebSocket) -> None:
    """Remove sid and broadcast offline presence only if websocket is still active for sid."""
    if students.get(sid) is websocket:
        students.pop(sid, None)
        await send_presence(sid, online=False)


async def handle_student_message(sid: str, msg: dict[str, Any]) -> None:
    """Validate a parsed student message, enforce the server-side student ID, and relay to teachers."""
    if msg.get("type") not in VALID_STUDENT_TYPES:
        return

    # Always stamp the authenticated path sid so a client cannot spoof another student.
    msg["student"] = sid
    await broadcast_to_teachers(msg)


async def handle_teacher_message(msg: dict[str, Any]) -> None:
    """Validate a parsed teacher command message and forward it to the target student if online."""
    if msg.get("type") != "cmd":
        return

    target_sid = msg.get("student")
    cmd = msg.get("cmd")
    if not isinstance(target_sid, str) or cmd not in VALID_COMMANDS:
        return

    target_ws = students.get(target_sid)
    if target_ws is None:
        return

    outbound = json.dumps({"type": "cmd", "student": target_sid, "cmd": cmd})
    try:
        await target_ws.send_text(outbound)
    except Exception:
        await unregister_student(target_sid, target_ws)
        await close_quietly(target_ws)


@app.websocket("/ws/student/{sid}")
async def student_ws(websocket: WebSocket, sid: str) -> None:
    """Handle the WebSocket lifecycle for a student connection identified by sid."""
    await register_student(sid, websocket)
    try:
        while True:
            msg = parse(await websocket.receive_text())
            if msg is None:
                continue  # ignore malformed messages, keep the connection alive
            await handle_student_message(sid, msg)
    except WebSocketDisconnect:
        pass
    except Exception:
        logger.exception("Unexpected error in student WebSocket for %s", sid)
    finally:
        await unregister_student(sid, websocket)


@app.websocket("/ws/teacher")
async def teacher_ws(websocket: WebSocket) -> None:
    """Handle the WebSocket lifecycle for a teacher console connection."""
    await websocket.accept()
    teachers.add(websocket)

    try:
        for sid in sorted(students.keys()):
            await websocket.send_text(
                json.dumps({"type": "presence", "student": sid, "online": True})
            )
        while True:
            msg = parse(await websocket.receive_text())
            if msg is None:
                continue  # ignore malformed messages, keep the connection alive
            await handle_teacher_message(msg)
    except WebSocketDisconnect:
        pass
    except Exception:
        logger.exception("Unexpected error in teacher WebSocket")
    finally:
        teachers.discard(websocket)

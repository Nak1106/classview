"""End-to-end test: lock and unlock student s1 through the relay within 5 seconds."""

from __future__ import annotations

import asyncio
import json
import os
import sys
import time

import websockets

RELAY_WS = os.environ.get("CLASSVIEW_RELAY_WS", "ws://localhost:8000/ws/teacher")
STUDENT_ID = os.environ.get("CLASSVIEW_STUDENT_ID", "s1")
TIMEOUT_SEC = 5.0


async def wait_for_student_online(ws: websockets.ClientConnection) -> None:
    """Wait until relay reports STUDENT_ID online, ignoring unrelated messages."""
    deadline = time.monotonic() + TIMEOUT_SEC
    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError(
                f"Student '{STUDENT_ID}' did not appear online within {TIMEOUT_SEC}s"
            )
        raw = await asyncio.wait_for(ws.recv(), timeout=remaining)
        msg = json.loads(raw)
        if msg.get("student") != STUDENT_ID:
            continue
        if msg.get("type") == "presence" and msg.get("online") is True:
            return
        if msg.get("type") in {"frame", "status"}:
            return


async def send_and_assert_locked(
    ws: websockets.ClientConnection, cmd: str, expected_locked: bool
) -> dict:
    """Send cmd to STUDENT_ID and assert matching status reply arrives within TIMEOUT_SEC."""
    await ws.send(json.dumps({"type": "cmd", "student": STUDENT_ID, "cmd": cmd}))
    deadline = time.monotonic() + TIMEOUT_SEC

    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError(
                f"Timed out after {TIMEOUT_SEC}s waiting for locked={expected_locked}"
            )
        raw = await asyncio.wait_for(ws.recv(), timeout=remaining)
        msg = json.loads(raw)
        if (
            msg.get("type") == "status"
            and msg.get("student") == STUDENT_ID
            and msg.get("locked") is expected_locked
        ):
            return msg


async def run_roundtrip() -> None:
    async with websockets.connect(RELAY_WS) as ws:
        await wait_for_student_online(ws)
        locked_status = await send_and_assert_locked(ws, "lock", expected_locked=True)
        print(f"PASS lock   -> {locked_status}")

        unlocked_status = await send_and_assert_locked(
            ws, "unlock", expected_locked=False
        )
        print(f"PASS unlock -> {unlocked_status}")


def main() -> int:
    try:
        asyncio.run(run_roundtrip())
        return 0
    except Exception as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

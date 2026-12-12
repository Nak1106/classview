"""Protocol, reconnect, and dead-socket tests for ClassView relay."""

from __future__ import annotations

import asyncio
import json
import socket
import threading
import time
import unittest

import uvicorn
import websockets

import relay


def _find_free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


class _DeadTeacherSocket:
    """Fake WebSocket whose send_text always raises to simulate a dead teacher."""

    def __init__(self) -> None:
        self.closed = False

    async def send_text(self, _: str) -> None:
        raise RuntimeError("socket gone")

    async def close(self, code: int = 1000, reason: str = "") -> None:
        self.closed = True


class RelayTestCase(unittest.IsolatedAsyncioTestCase):
    server: uvicorn.Server
    server_thread: threading.Thread
    port: int

    @classmethod
    def setUpClass(cls) -> None:
        cls.port = _find_free_port()
        config = uvicorn.Config(
            relay.app, host="127.0.0.1", port=cls.port, log_level="warning"
        )
        cls.server = uvicorn.Server(config)
        cls.server_thread = threading.Thread(target=cls.server.run, daemon=True)
        cls.server_thread.start()

        deadline = time.monotonic() + 5.0
        while not cls.server.started:
            if time.monotonic() > deadline:
                raise RuntimeError("Uvicorn test server failed to start")
            time.sleep(0.05)

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.should_exit = True
        cls.server_thread.join(timeout=5.0)

    def setUp(self) -> None:
        relay.students.clear()
        relay.teachers.clear()

    async def test_full_protocol_and_server_sets_student_id(self) -> None:
        base = f"ws://127.0.0.1:{self.port}"
        async with websockets.connect(f"{base}/ws/teacher") as teacher:
            async with websockets.connect(f"{base}/ws/student/s1") as student:
                presence_on = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
                self.assertEqual(
                    presence_on, {"type": "presence", "student": "s1", "online": True}
                )

                # Spoofed student="evil" must be overwritten by the relay to "s1".
                await student.send(
                    json.dumps({"type": "frame", "student": "evil", "jpeg": "abc=="})
                )
                frame = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
                self.assertEqual(
                    frame, {"type": "frame", "student": "s1", "jpeg": "abc=="}
                )

                await teacher.send(
                    json.dumps({"type": "cmd", "student": "s1", "cmd": "lock"})
                )
                cmd = json.loads(await asyncio.wait_for(student.recv(), 2.0))
                self.assertEqual(cmd, {"type": "cmd", "student": "s1", "cmd": "lock"})

                await student.send(
                    json.dumps({"type": "status", "locked": True, "focus": False})
                )
                status = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
                self.assertEqual(
                    status,
                    {"type": "status", "student": "s1", "locked": True, "focus": False},
                )

            presence_off = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
            self.assertEqual(
                presence_off, {"type": "presence", "student": "s1", "online": False}
            )

    async def test_reconnect_replaces_stale_socket_without_false_offline(self) -> None:
        base = f"ws://127.0.0.1:{self.port}"
        async with websockets.connect(f"{base}/ws/teacher") as teacher:
            old_student = await websockets.connect(f"{base}/ws/student/s1")
            first_presence = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
            self.assertEqual(first_presence["online"], True)

            async with websockets.connect(f"{base}/ws/student/s1") as new_student:
                # Old socket should be closed by the server when replaced.
                with self.assertRaises(websockets.ConnectionClosed):
                    await asyncio.wait_for(old_student.recv(), 2.0)

                reconnect_presence = json.loads(
                    await asyncio.wait_for(teacher.recv(), 2.0)
                )
                self.assertEqual(
                    reconnect_presence,
                    {"type": "presence", "student": "s1", "online": True},
                )

                # Commands must route to the replacement socket, not the stale one.
                await teacher.send(
                    json.dumps({"type": "cmd", "student": "s1", "cmd": "focus_on"})
                )
                cmd = json.loads(await asyncio.wait_for(new_student.recv(), 2.0))
                self.assertEqual(cmd["cmd"], "focus_on")

            final_presence = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
            self.assertEqual(
                final_presence, {"type": "presence", "student": "s1", "online": False}
            )

    async def test_dead_teacher_socket_is_dropped_on_broadcast(self) -> None:
        dead_teacher = _DeadTeacherSocket()
        relay.teachers.add(dead_teacher)  # type: ignore[arg-type]

        await relay.broadcast_to_teachers(
            {"type": "presence", "student": "s1", "online": True}
        )

        self.assertNotIn(dead_teacher, relay.teachers)
        self.assertTrue(dead_teacher.closed)

    async def test_malformed_messages_are_ignored_without_disconnecting(self) -> None:
        base = f"ws://127.0.0.1:{self.port}"
        async with websockets.connect(f"{base}/ws/teacher") as teacher:
            async with websockets.connect(f"{base}/ws/student/s1") as student:
                await asyncio.wait_for(teacher.recv(), 2.0)  # presence online

                # Send invalid JSON and non-dict JSON from both sides; sockets must stay alive.
                await student.send("{not valid json")
                await student.send("[1, 2, 3]")
                await student.send(json.dumps({"type": "frame", "jpeg": "ok=="}))
                frame = json.loads(await asyncio.wait_for(teacher.recv(), 2.0))
                self.assertEqual(
                    frame, {"type": "frame", "student": "s1", "jpeg": "ok=="}
                )

                await teacher.send("oops")
                await teacher.send("42")
                await teacher.send(
                    json.dumps({"type": "cmd", "student": "s1", "cmd": "unlock"})
                )
                cmd = json.loads(await asyncio.wait_for(student.recv(), 2.0))
                self.assertEqual(cmd, {"type": "cmd", "student": "s1", "cmd": "unlock"})


if __name__ == "__main__":
    unittest.main()

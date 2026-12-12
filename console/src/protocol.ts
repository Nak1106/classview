export type CommandName = "lock" | "unlock" | "focus_on" | "focus_off";

export interface TeacherCmd {
  type: "cmd";
  student: string;
  cmd: CommandName;
}

export interface FrameMsg {
  type: "frame";
  student: string;
  jpeg: string;
}

export interface StatusMsg {
  type: "status";
  student: string;
  locked: boolean;
  focus: boolean;
}

export interface PresenceMsg {
  type: "presence";
  student: string;
  online: boolean;
}

export type ServerMsg = FrameMsg | StatusMsg | PresenceMsg;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Parse and validate an inbound JSON string into a typed ServerMsg union member. */
export function parseServerMsg(raw: string): ServerMsg | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isRecord(parsed) || typeof parsed.student !== "string" || parsed.student.length === 0) {
    return null;
  }

  switch (parsed.type) {
    case "frame":
      return typeof parsed.jpeg === "string"
        ? { type: "frame", student: parsed.student, jpeg: parsed.jpeg }
        : null;
    case "status":
      return typeof parsed.locked === "boolean" && typeof parsed.focus === "boolean"
        ? { type: "status", student: parsed.student, locked: parsed.locked, focus: parsed.focus }
        : null;
    case "presence":
      return typeof parsed.online === "boolean"
        ? { type: "presence", student: parsed.student, online: parsed.online }
        : null;
    default:
      return null;
  }
}

export function encodeCmd(student: string, cmd: CommandName): string {
  const payload: TeacherCmd = { type: "cmd", student, cmd };
  return JSON.stringify(payload);
}

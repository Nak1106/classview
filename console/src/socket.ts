import { CommandName, ServerMsg, encodeCmd, parseServerMsg } from "./protocol";

export interface RelaySocketOptions {
  url: string;
  onMessage: (msg: ServerMsg) => void;
  onStatus: (connected: boolean, retryInMs?: number) => void;
}

/** WebSocket client for /ws/teacher with capped exponential backoff (1s -> 30s). */
export class RelaySocket {
  private ws: WebSocket | null = null;
  private attempt = 0;
  private retryTimer: number | null = null;
  private closed = false;

  constructor(private readonly options: RelaySocketOptions) {}

  connect(): void {
    if (this.closed || this.ws !== null) return;
    this.clearRetryTimer();

    const socket = new WebSocket(this.options.url);
    this.ws = socket;

    socket.addEventListener("open", () => {
      if (socket !== this.ws || this.closed) return;
      this.attempt = 0;
      this.options.onStatus(true);
    });

    socket.addEventListener("message", (event) => {
      if (socket !== this.ws || this.closed || typeof event.data !== "string") return;
      const msg = parseServerMsg(event.data);
      if (msg !== null) {
        this.options.onMessage(msg);
      }
    });

    const handleDisconnect = () => {
      if (socket !== this.ws) return;
      this.ws = null;
      if (this.closed) {
        this.options.onStatus(false);
        return;
      }
      const waitMs = Math.min(30_000, 1_000 * 2 ** Math.min(this.attempt, 5));
      this.attempt += 1;
      this.options.onStatus(false, waitMs);
      this.scheduleRetry(waitMs);
    };

    socket.addEventListener("close", handleDisconnect);
    socket.addEventListener("error", () => {
      if (socket === this.ws) {
        socket.close();
      }
    });
  }

  sendCommand(student: string, cmd: CommandName): boolean {
    if (this.ws === null || this.ws.readyState !== WebSocket.OPEN) {
      return false;
    }
    this.ws.send(encodeCmd(student, cmd));
    return true;
  }

  close(): void {
    this.closed = true;
    this.clearRetryTimer();
    const current = this.ws;
    this.ws = null;
    current?.close(1000, "Console closed");
  }

  private scheduleRetry(waitMs: number): void {
    this.clearRetryTimer();
    this.retryTimer = window.setTimeout(() => {
      this.retryTimer = null;
      this.connect();
    }, waitMs);
  }

  private clearRetryTimer(): void {
    if (this.retryTimer !== null) {
      window.clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
  }
}

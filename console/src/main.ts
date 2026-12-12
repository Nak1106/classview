import "./style.css";
import { CommandName, ServerMsg } from "./protocol";
import { RelaySocket } from "./socket";

interface StudentViewState {
  online: boolean;
  locked: boolean;
  focus: boolean;
  jpeg: string | null;
}

interface TileRefs {
  root: HTMLElement;
  badge: HTMLElement;
  img: HTMLImageElement;
  placeholder: HTMLElement;
  buttons: Record<CommandName, HTMLButtonElement>;
}

const COMMAND_LABELS: ReadonlyArray<readonly [CommandName, string]> = [
  ["lock", "Lock"],
  ["unlock", "Unlock"],
  ["focus_on", "Focus on"],
  ["focus_off", "Focus off"],
];

function el<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className?: string,
  text?: string,
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function assertNever(value: never): never {
  throw new Error(`Unhandled message variant: ${JSON.stringify(value)}`);
}

function resolveRelayUrl(): string {
  const host = window.location.hostname || "localhost";
  return `ws://${host}:8000/ws/teacher`;
}

function formatBadge(state: StudentViewState): string {
  if (!state.online) return "Offline";
  const lockLabel = state.locked ? "Locked" : "Unlocked";
  const focusLabel = state.focus ? "Focus on" : "Focus off";
  return `Online · ${lockLabel} · ${focusLabel}`;
}

class ConsoleApp {
  private readonly students = new Map<string, StudentViewState>();
  private readonly tiles = new Map<string, TileRefs>();
  private readonly grid: HTMLElement;
  private readonly emptyState: HTMLElement;
  private readonly connPill: HTMLElement;
  private readonly countPill: HTMLElement;
  private readonly socket: RelaySocket;

  constructor(mount: HTMLElement) {
    const shell = el("div", "console-shell");
    const header = el("header", "console-header");
    const titleWrap = el("div", "title-wrap");
    titleWrap.append(
      el("h1", undefined, "ClassView Teacher Console"),
      el("p", "subtitle", "Live student screens & exam controls"),
    );

    const statusWrap = el("div", "status-wrap");
    this.countPill = el("span", "pill pill-neutral", "0 online");
    this.connPill = el("span", "pill pill-warn", "Connecting...");
    statusWrap.append(this.countPill, this.connPill);

    header.append(titleWrap, statusWrap);

    this.emptyState = el(
      "div",
      "empty-state",
      "Waiting for students to connect to the relay...",
    );
    this.grid = el("main", "student-grid");

    shell.append(header, this.emptyState, this.grid);
    mount.replaceChildren(shell);

    this.socket = new RelaySocket({
      url: resolveRelayUrl(),
      onMessage: (msg) => this.handleMessage(msg),
      onStatus: (connected, retryInMs) => this.updateConnectionStatus(connected, retryInMs),
    });
    this.socket.connect();
  }

  private updateConnectionStatus(connected: boolean, retryInMs?: number): void {
    if (connected) {
      this.connPill.className = "pill pill-ok";
      this.connPill.textContent = "Relay connected";
      return;
    }
    this.connPill.className = "pill pill-warn";
    this.connPill.textContent =
      retryInMs !== undefined
        ? `Reconnecting in ${Math.round(retryInMs / 1000)}s...`
        : "Disconnected";
  }

  private handleMessage(msg: ServerMsg): void {
    const current = this.students.get(msg.student) ?? {
      online: true,
      locked: false,
      focus: false,
      jpeg: null,
    };

    switch (msg.type) {
      case "frame":
        current.online = true;
        current.jpeg = msg.jpeg;
        break;
      case "status":
        current.online = true;
        current.locked = msg.locked;
        current.focus = msg.focus;
        break;
      case "presence":
        current.online = msg.online;
        break;
      default:
        assertNever(msg);
    }

    this.students.set(msg.student, current);
    this.renderStudent(msg.student, current);
    this.refreshHeaderCounts();
  }

  private refreshHeaderCounts(): void {
    let onlineCount = 0;
    for (const st of this.students.values()) {
      if (st.online) onlineCount += 1;
    }
    this.countPill.textContent = `${onlineCount} / ${this.students.size} online`;
    this.emptyState.hidden = this.students.size > 0;
  }

  private getOrCreateTile(studentId: string): TileRefs {
    const existing = this.tiles.get(studentId);
    if (existing) return existing;

    const root = el("article", "student-tile");
    const topBar = el("div", "tile-header");
    const title = el("h2", "student-name", studentId);
    const badge = el("span", "badge");
    topBar.append(title, badge);

    const screenBox = el("div", "screen-box");
    const img = el("img", "screen-frame");
    img.alt = `${studentId} screen`;
    img.hidden = true;
    const placeholder = el("div", "screen-placeholder", "No screen frame yet");
    screenBox.append(img, placeholder);

    const controls = el("div", "tile-controls");
    const buttons = {} as Record<CommandName, HTMLButtonElement>;

    for (const [cmd, label] of COMMAND_LABELS) {
      const btn = el("button", `cmd-btn cmd-${cmd}`, label);
      btn.type = "button";
      btn.addEventListener("click", () => {
        this.socket.sendCommand(studentId, cmd);
      });
      buttons[cmd] = btn;
      controls.append(btn);
    }

    root.append(topBar, screenBox, controls);
    this.grid.append(root);

    const refs: TileRefs = { root, badge, img, placeholder, buttons };
    this.tiles.set(studentId, refs);
    return refs;
  }

  private renderStudent(studentId: string, state: StudentViewState): void {
    const tile = this.getOrCreateTile(studentId);

    tile.root.classList.toggle("offline", !state.online);
    tile.badge.textContent = formatBadge(state);
    tile.badge.className = "badge";
    if (!state.online) {
      tile.badge.classList.add("badge-offline");
    } else if (state.locked) {
      tile.badge.classList.add("badge-locked");
    } else if (state.focus) {
      tile.badge.classList.add("badge-focus");
    } else {
      tile.badge.classList.add("badge-online");
    }

    if (state.jpeg !== null && state.jpeg.length > 0) {
      tile.img.src = `data:image/jpeg;base64,${state.jpeg}`;
      tile.img.hidden = false;
      tile.placeholder.hidden = true;
    } else {
      tile.img.hidden = true;
      tile.placeholder.hidden = false;
    }

    for (const [cmd] of COMMAND_LABELS) {
      tile.buttons[cmd].disabled = !state.online;
    }
  }
}

const mount = document.getElementById("app");
if (mount) {
  new ConsoleApp(mount);
}

import { Chess } from "chess.js";

/** Wire protocol version; bump when messages change incompatibly. */
export const PROTOCOL = 1;

export type Color = "w" | "b";
export type Result = { winner: Color | null; reason: "checkmate" | "stalemate" | "draw" | "agreement" | "resignation" | "timeout" | "abandoned" };

/** Time controls the app offers: minutes + increment seconds, or none. */
export const CLOCKS: Record<string, { base: number; inc: number } | null> = {
	none: null,
	"3+2": { base: 3 * 60_000, inc: 2_000 },
	"5+0": { base: 5 * 60_000, inc: 0 },
	"10+0": { base: 10 * 60_000, inc: 0 },
	"15+10": { base: 15 * 60_000, inc: 10_000 },
};

export type GameData = {
	code: string;
	createdAt: number;
	clockKey: string;
	seats: { w: string | null; b: string | null }; // secrets
	moves: string[]; // UCI, e.g. e2e4, e7e8q
	status: "waiting" | "active" | "finished";
	result: Result | null;
	drawOffer: Color | null;
	remaining: { w: number; b: number }; // ms, as of turnSince
	turnSince: number; // epoch ms when the side to move started thinking
	lastActivity: number;
	/** Engine hints: held[c] = hints colour c has been given and not yet used; given[c] = hints colour c has given away. Absent in older games. */
	hints?: { held: { w: number; b: number }; given: { w: number; b: number } };
};

/** Hints one player may give the other per game. */
export const MAX_GIFTS = 3;
export const UCI = /^[a-h][1-8][a-h][1-8][qrbn]?$/;
const ABANDON_UNTIMED_MS = 48 * 3600_000;
const WAITING_EXPIRY_MS = 60 * 60_000;
export const FINISHED_KEEP_MS = 60 * 60_000;

export const turnOf = (g: GameData): Color => (g.moves.length % 2 === 0 ? "w" : "b");
export const other = (c: Color): Color => (c === "w" ? "b" : "w");

export function newGame(code: string, clockKey: string, now: number): GameData {
	const clock = CLOCKS[clockKey] ?? null;
	return {
		code, createdAt: now, clockKey: clock ? clockKey : "none", seats: { w: null, b: null }, moves: [], status: "waiting", result: null,
		drawOffer: null, remaining: { w: clock?.base ?? 0, b: clock?.base ?? 0 }, turnSince: now, lastActivity: now,
	};
}

export function seatOf(g: GameData, secret: string | null): Color | null {
	if (!secret) return null;
	if (g.seats.w === secret) return "w";
	if (g.seats.b === secret) return "b";
	return null;
}

/** Takes a seat (a given colour, or any free one). Starts the game once both seats are taken. */
export function takeSeat(g: GameData, secret: string, want: Color | "any", now: number): Color | null {
	if (g.status !== "waiting") return null;
	let c: Color | null = null;
	if (want === "any") c = g.seats.w === null ? "w" : g.seats.b === null ? "b" : null;
	else c = g.seats[want] === null ? want : null;
	if (!c) return null;
	g.seats[c] = secret;
	if (g.seats.w && g.seats.b) { g.status = "active"; g.turnSince = now; g.lastActivity = now; }
	return c;
}

export type MoveOutcome = { ok: true } | { ok: false; error: string };

function finish(g: GameData, result: Result, now: number) {
	g.status = "finished"; g.result = result; g.drawOffer = null; g.lastActivity = now;
}

function replay(moves: string[]): Chess {
	const c = new Chess();
	for (const m of moves) c.move({ from: m.slice(0, 2), to: m.slice(2, 4), promotion: m[4] });
	return c;
}

export function fenOf(g: GameData): string { return replay(g.moves).fen(); }

export function playMove(g: GameData, who: Color, uci: string, now: number): MoveOutcome {
	if (g.status !== "active") return { ok: false, error: "The game is not in progress" };
	if (turnOf(g) !== who) return { ok: false, error: "It is not your turn" };
	if (!UCI.test(uci)) return { ok: false, error: "Bad move" };
	const clock = CLOCKS[g.clockKey];
	if (clock) {
		const left = g.remaining[who] - (now - g.turnSince);
		if (left <= 0) { g.remaining[who] = 0; finish(g, { winner: other(who), reason: "timeout" }, now); return { ok: true }; }
	}
	const chess = replay(g.moves);
	try { chess.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] }); } catch { return { ok: false, error: "Illegal move" }; }
	if (clock) g.remaining[who] = g.remaining[who] - (now - g.turnSince) + clock.inc;
	g.moves.push(uci); g.turnSince = now; g.lastActivity = now; g.drawOffer = null;
	if (chess.isCheckmate()) finish(g, { winner: who, reason: "checkmate" }, now);
	else if (chess.isStalemate()) finish(g, { winner: null, reason: "stalemate" }, now);
	else if (chess.isDraw()) finish(g, { winner: null, reason: "draw" }, now);
	return { ok: true };
}

export function resign(g: GameData, who: Color, now: number): MoveOutcome {
	if (g.status !== "active") return { ok: false, error: "The game is not in progress" };
	finish(g, { winner: other(who), reason: "resignation" }, now);
	return { ok: true };
}

export function offerDraw(g: GameData, who: Color, now: number): MoveOutcome {
	if (g.status !== "active") return { ok: false, error: "The game is not in progress" };
	if (g.drawOffer === who) return { ok: true };
	if (g.drawOffer === other(who)) { finish(g, { winner: null, reason: "agreement" }, now); return { ok: true }; }
	g.drawOffer = who; g.lastActivity = now;
	return { ok: true };
}

export function answerDraw(g: GameData, who: Color, accept: boolean, now: number): MoveOutcome {
	if (g.status !== "active" || g.drawOffer !== other(who)) return { ok: false, error: "There is no draw offer" };
	if (accept) finish(g, { winner: null, reason: "agreement" }, now); else { g.drawOffer = null; g.lastActivity = now; }
	return { ok: true };
}

function hintsOf(g: GameData) { return (g.hints ??= { held: { w: 0, b: 0 }, given: { w: 0, b: 0 } }); }

/** [who] gives the opponent one engine hint, to be used whenever the opponent chooses (on their own turn). */
export function giftHint(g: GameData, who: Color, now: number): MoveOutcome {
	if (g.status !== "active") return { ok: false, error: "The game is not in progress" };
	const h = hintsOf(g);
	if (h.given[who] >= MAX_GIFTS) return { ok: false, error: "You have given all the hints you can in this game" };
	h.given[who]++; h.held[other(who)]++; g.lastActivity = now;
	return { ok: true };
}

/** [who] spends a hint they were given. Only on their own turn, when it can help. The caller then lets that player's own engine look. */
export function useHint(g: GameData, who: Color, now: number): MoveOutcome {
	if (g.status !== "active") return { ok: false, error: "The game is not in progress" };
	if (turnOf(g) !== who) return { ok: false, error: "Use the hint on your own turn" };
	const h = hintsOf(g);
	if (h.held[who] <= 0) return { ok: false, error: "You have no hint to use" };
	h.held[who]--; g.lastActivity = now;
	return { ok: true };
}

/** Applies time-outs and expiry. Returns true when [g] changed. */
export function tick(g: GameData, now: number): boolean {
	if (g.status === "active") {
		if (CLOCKS[g.clockKey]) {
			const t = turnOf(g);
			if (g.remaining[t] - (now - g.turnSince) <= 0) { g.remaining[t] = 0; finish(g, { winner: other(t), reason: "timeout" }, now); return true; }
		} else if (now - g.lastActivity > ABANDON_UNTIMED_MS) { finish(g, { winner: null, reason: "abandoned" }, now); return true; }
	} else if (g.status === "waiting" && now - g.createdAt > WAITING_EXPIRY_MS) { finish(g, { winner: null, reason: "abandoned" }, now); return true; }
	return false;
}

/** When the next [tick] could change something (epoch ms), or null when nothing is pending. */
export function nextDeadline(g: GameData): number | null {
	if (g.status === "active") return CLOCKS[g.clockKey] ? g.turnSince + g.remaining[turnOf(g)] : g.lastActivity + ABANDON_UNTIMED_MS;
	if (g.status === "waiting") return g.createdAt + WAITING_EXPIRY_MS;
	return g.lastActivity + FINISHED_KEEP_MS;
}

/** What one player is told. Secrets are never included. */
export function view(g: GameData, you: Color, opponentConnected: boolean, now: number) {
	return {
		v: PROTOCOL, t: "state" as const, code: g.code, you, status: g.status, moves: g.moves,
		clock: CLOCKS[g.clockKey], remaining: g.remaining, turnSince: g.turnSince, serverNow: now,
		drawOffer: g.drawOffer, result: g.result, opponentConnected,
		hints: { have: hintsOf(g).held[you], opponentHas: hintsOf(g).held[other(you)], canGive: MAX_GIFTS - hintsOf(g).given[you] },
	};
}

const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
export function randomCode(len = 6): string {
	const b = crypto.getRandomValues(new Uint8Array(len));
	return Array.from(b, (x) => ALPHABET[x % ALPHABET.length]).join("");
}
export const CODE_RE = /^[A-HJKMNP-Z2-9]{6}$/;
export function randomSecret(): string {
	return Array.from(crypto.getRandomValues(new Uint8Array(16)), (x) => x.toString(16).padStart(2, "0")).join("");
}

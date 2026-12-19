import { DurableObject } from "cloudflare:workers";
import {
	CLOCKS, CODE_RE, FINISHED_KEEP_MS, PROTOCOL, answerDraw, giftHint, newGame, nextDeadline, offerDraw, playMove, randomCode, randomSecret, resign, seatOf, useHint,
	takeSeat, tick, view, type Color, type GameData,
} from "./game";

const json = (data: unknown, status = 200) =>
	new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json", "cache-control": "no-store" } });
const err = (msg: string, status = 400) => json({ error: msg }, status);

const MAX_MESSAGE = 200;

/** One Durable Object per game: the referee. Holds the moves, checks every move, runs the clock. */
export class Game extends DurableObject {
	private g: GameData | null = null;
	/** Recent message times per socket (in memory; a hibernating object simply starts counting again). */
	private recent = new WeakMap<WebSocket, number[]>();

	/** True when this socket is sending too fast: over 12 messages in 5 s are ignored, over 40 close the socket. */
	private tooFast(ws: WebSocket, now: number): boolean {
		const list = (this.recent.get(ws) ?? []).filter((t) => now - t < 5_000);
		list.push(now); this.recent.set(ws, list);
		if (list.length > 40) { try { ws.close(4008, "too many messages"); } catch {} return true; }
		return list.length > 12;
	}

	constructor(ctx: DurableObjectState, env: Cloudflare.Env) {
		super(ctx, env);
		ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
		ctx.blockConcurrencyWhile(async () => { this.g = (await ctx.storage.get<GameData>("g")) ?? null; });
	}

	private save() {
		const g = this.g!;
		void this.ctx.storage.put("g", g);
		const d = nextDeadline(g);
		if (d !== null) void this.ctx.storage.setAlarm(Math.max(d, Date.now() + 500));
	}

	/** Creates the game and seats the creator. Null if the code is already taken. */
	create(code: string, clockKey: string, color: Color | "random"): { secret: string; color: Color; clock: string } | null {
		if (this.g) return null;
		if (!(clockKey in CLOCKS)) clockKey = "none";
		const g = newGame(code, clockKey, Date.now());
		const secret = randomSecret();
		const c = color === "random" ? (crypto.getRandomValues(new Uint8Array(1))[0] % 2 ? "w" : "b") : color;
		takeSeat(g, secret, c, Date.now());
		this.g = g; this.save();
		return { secret, color: c, clock: g.clockKey };
	}

	/** Creates an already-started game for quick match; returns both seat secrets. */
	createMatched(code: string, clockKey: string): { w: string; b: string } | null {
		if (this.g) return null;
		const g = newGame(code, clockKey, Date.now());
		const w = randomSecret(), b = randomSecret();
		takeSeat(g, w, "w", Date.now()); takeSeat(g, b, "b", Date.now());
		this.g = g; this.save();
		return { w, b };
	}

	/** Takes the free seat. */
	join(): { secret: string; color: Color; clock: string } | "none" | "full" {
		const g = this.g;
		if (!g) return "none";
		const secret = randomSecret();
		const c = takeSeat(g, secret, "any", Date.now());
		if (!c) return "full";
		this.save(); this.broadcast();
		return { secret, color: c, clock: g.clockKey };
	}

	private open(color: Color): WebSocket[] {
		return this.ctx.getWebSockets(color).filter((w) => w.readyState === WebSocket.OPEN);
	}

	private broadcast() {
		const g = this.g;
		if (!g) return;
		const now = Date.now();
		for (const color of ["w", "b"] as const) {
			const text = JSON.stringify(view(g, color, this.open(color === "w" ? "b" : "w").length > 0, now));
			for (const ws of this.open(color)) ws.send(text);
		}
	}

	async fetch(request: Request): Promise<Response> {
		const url = new URL(request.url);
		const g = this.g;
		if (request.headers.get("upgrade") !== "websocket") return err("Expected a WebSocket", 426);
		if (url.searchParams.get("v") !== String(PROTOCOL)) return err("Please update Chess Scan to play online", 426);
		if (!g) return err("Game not found", 404);
		// The seat secret travels in the Sec-WebSocket-Protocol header ("seat.<secret>"), not in the URL, so it does not end up in logs.
		const offered = (request.headers.get("sec-websocket-protocol") ?? "").split(",").map((x) => x.trim()).find((x) => x.startsWith("seat."));
		const seat = seatOf(g, offered ? offered.slice(5) : null);
		if (!seat) return err("Not a player in this game", 403);
		const pair = new WebSocketPair();
		const [client, server] = [pair[0], pair[1]];
		for (const old of this.ctx.getWebSockets(seat)) { try { old.close(4001, "replaced"); } catch {} }
		this.ctx.acceptWebSocket(server, [seat]);
		this.broadcast();
		return new Response(null, { status: 101, webSocket: client, headers: { "sec-websocket-protocol": offered! } });
	}

	webSocketMessage(ws: WebSocket, message: string | ArrayBuffer) {
		const g = this.g;
		const seat = this.ctx.getTags(ws)[0] as Color | undefined;
		if (!g || !seat || typeof message !== "string" || message.length > MAX_MESSAGE) return;
		const now = Date.now();
		if (this.tooFast(ws, now)) return;
		let m: { t?: string; uci?: string };
		try { m = JSON.parse(message); } catch { return; }
		if (tick(g, now)) { this.save(); this.broadcast(); return; }
		let out;
		switch (m.t) {
			case "move": out = playMove(g, seat, String(m.uci ?? ""), now); break;
			case "resign": out = resign(g, seat, now); break;
			case "draw": out = offerDraw(g, seat, now); break;
			case "accept": out = answerDraw(g, seat, true, now); break;
			case "decline": out = answerDraw(g, seat, false, now); break;
			case "gift": out = giftHint(g, seat, now); break;
			case "usehint":
				out = useHint(g, seat, now);
				if (out.ok) ws.send(JSON.stringify({ v: PROTOCOL, t: "hintok" }));   // that player's own engine now analyses; the server never sees a move
				break;
			default: return;
		}
		if (!out.ok) ws.send(JSON.stringify({ v: PROTOCOL, t: "error", msg: out.error }));
		else this.save();
		this.broadcast();   // always resync, so a client that guessed wrong gets the truth
	}

	webSocketClose(ws: WebSocket, code: number, reason: string) {
		try { ws.close(code, reason); } catch {}
		this.broadcast();
	}
	webSocketError() { this.broadcast(); }

	async alarm() {
		const g = this.g;
		if (!g) return;
		const now = Date.now();
		if (g.status === "finished" && now - g.lastActivity >= FINISHED_KEEP_MS) {
			for (const ws of this.ctx.getWebSockets()) { try { ws.close(1000, "game over"); } catch {} }
			await this.ctx.storage.deleteAll();
			this.g = null;
			return;
		}
		if (tick(g, now)) this.broadcast();
		this.save();
	}
}

/** Quick match: one object pairs players who asked for the same time control. */
export class Lobby extends DurableObject {
	private static WAIT_MS = 120_000;

	async fetch(request: Request): Promise<Response> {
		const url = new URL(request.url);
		if (request.headers.get("upgrade") !== "websocket") return err("Expected a WebSocket", 426);
		if (url.searchParams.get("v") !== String(PROTOCOL)) return err("Please update Chess Scan to play online", 426);
		const clock = (url.searchParams.get("clock") ?? "none").replace(" ", "+");   // a raw + in a query string decodes to a space
		if (!(clock in CLOCKS)) return err("Unknown time control");
		const pair = new WebSocketPair();
		const [client, server] = [pair[0], pair[1]];
		this.ctx.acceptWebSocket(server, [clock]);
		server.serializeAttachment({ since: Date.now() });
		const mate = this.ctx.getWebSockets(clock).find((w) => w !== server && w.readyState === WebSocket.OPEN);
		if (mate) await this.match(mate, server, clock);
		else await this.ctx.storage.setAlarm(Date.now() + Lobby.WAIT_MS);
		return new Response(null, { status: 101, webSocket: client });
	}

	private async match(a: WebSocket, b: WebSocket, clock: string) {
		for (let i = 0; i < 5; i++) {
			const code = randomCode();
			const seats = await this.ctx.exports.Game.getByName(code).createMatched(code, clock);
			if (!seats) continue;
			const swap = crypto.getRandomValues(new Uint8Array(1))[0] % 2 === 0;
			const [white, black] = swap ? [a, b] : [b, a];
			for (const [ws, color] of [[white, "w"], [black, "b"]] as const) {
				ws.send(JSON.stringify({ v: PROTOCOL, t: "matched", code, secret: seats[color], color, clock }));
				ws.close(1000, "matched");
			}
			return;
		}
		for (const ws of [a, b]) { ws.send(JSON.stringify({ v: PROTOCOL, t: "nomatch" })); ws.close(1011, "try again"); }
	}

	webSocketMessage() {}
	webSocketClose(ws: WebSocket, code: number, reason: string) { try { ws.close(code, reason); } catch {} }

	async alarm() {
		const now = Date.now();
		let left = false;
		for (const ws of this.ctx.getWebSockets()) {
			if (ws.readyState !== WebSocket.OPEN) continue;
			const since = (ws.deserializeAttachment() as { since: number } | null)?.since ?? 0;
			if (now - since >= Lobby.WAIT_MS) { ws.send(JSON.stringify({ v: PROTOCOL, t: "nomatch" })); ws.close(1000, "no match"); }
			else left = true;
		}
		if (left) await this.ctx.storage.setAlarm(now + 15_000);
	}
}

/** Tiny per-address rate limiter (in memory; resets if the object is evicted, which is fine for this). */
export class Limiter extends DurableObject {
	private hits = new Map<string, number[]>();
	hit(kind: string, limit: number, windowMs: number): boolean {
		const now = Date.now();
		const list = (this.hits.get(kind) ?? []).filter((t) => now - t < windowMs);
		if (list.length >= limit) { this.hits.set(kind, list); return false; }
		list.push(now); this.hits.set(kind, list);
		return true;
	}
}

const RELEASES = "https://github.com/l3ok/chess-scan/releases/latest";

const page = (body: string) =>
	new Response(
		`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Chess Scan</title>` +
			`<style>body{font:18px system-ui;max-width:30em;margin:2em auto;padding:0 1em;text-align:center}.code{font:700 2.4em monospace;letter-spacing:.15em;margin:.4em}` +
			`a.b{display:block;margin:.6em 0;padding:.8em;border-radius:.5em;background:#2e6b3a;color:#fff;text-decoration:none}</style>${body}`,
		{ headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff", "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'" } },
	);

async function body(request: Request): Promise<any | null> {
	const text = await request.text();
	if (text.length > 500) return null;
	try { return JSON.parse(text || "{}"); } catch { return null; }
}

/** Rate-limit key for an address: IPv6 users get a whole /64 (they can switch addresses inside it for free). */
export function ipKey(ip: string): string {
	if (!ip.includes(":")) return ip;
	const [head, tail = ""] = ip.split("::");
	const a = head ? head.split(":") : [], b = tail ? tail.split(":") : [];
	const groups = ip.includes("::") ? [...a, ...Array(Math.max(0, 8 - a.length - b.length)).fill("0"), ...b] : a;
	return groups.slice(0, 4).map((x) => x.toLowerCase().padStart(4, "0")).join(":") + "::/64";
}

export default {
	async fetch(request: Request, _env: Cloudflare.Env, ctx: ExecutionContext): Promise<Response> {
		const url = new URL(request.url);
		const path = url.pathname;
		const ip = request.headers.get("cf-connecting-ip") ?? "local";
		// No limits for local `cf dev` (its Host is localhost, which production traffic can never carry: the only route is the real hostname).
		const local = url.hostname === "localhost";
		// Per-address limits, plus a global circuit breaker per kind so a crowd of addresses cannot run up the bill unnoticed.
		const GLOBAL: Record<string, number> = { create: 120, join: 600, lobby: 300, ws: 3000 };
		const limited = async (kind: string, limit: number) =>
			!local &&
			(!(await ctx.exports.Limiter.getByName(ipKey(ip)).hit(kind, limit, 60_000)) ||
				!(await ctx.exports.Limiter.getByName("global").hit(kind, GLOBAL[kind], 60_000)));

		if (request.method === "GET" && path === "/") {
			return page(`<h1>Chess Scan</h1><p>Play chess against friends from the Chess Scan app.</p><a class="b" href="${RELEASES}">Get the app</a>`);
		}
		const invite = path.match(/^\/j\/([A-Z0-9]{6})$/);
		if (request.method === "GET" && invite) {
			const code = invite[1];
			if (!CODE_RE.test(code)) return err("Bad code", 400);
			const intent = `intent://join/${code}#Intent;scheme=chessscan;package=za.chessscan;S.browser_fallback_url=${encodeURIComponent(RELEASES)};end`;
			return page(`<h1>You are invited to a chess game</h1><div class="code">${code}</div>` +
				`<a class="b" href="${intent}">Open in Chess Scan</a><p>Or open Chess Scan, tap Play online and enter the code.</p><p><a href="${RELEASES}">Get the app</a></p>`);
		}

		if (request.method === "POST" && path === "/api/create") {
			if (await limited("create", 8)) return err("Too many requests, wait a minute", 429);
			const b = await body(request);
			if (!b) return err("Bad request");
			const color = b.color === "w" || b.color === "b" ? b.color : "random";
			const clock = typeof b.clock === "string" && b.clock in CLOCKS ? b.clock : "none";
			for (let i = 0; i < 6; i++) {
				const code = randomCode();
				const seat = await ctx.exports.Game.getByName(code).create(code, clock, color);
				if (seat) return json({ code, ...seat });
			}
			return err("Could not create a game, try again", 503);
		}

		if (request.method === "POST" && path === "/api/join") {
			if (await limited("join", 20)) return err("Too many requests, wait a minute", 429);
			const b = await body(request);
			const code = typeof b?.code === "string" ? b.code.trim().toUpperCase() : "";
			if (!CODE_RE.test(code)) return err("That is not a game code", 400);
			const r = await ctx.exports.Game.getByName(code).join();
			if (r === "none") return err("No game with that code", 404);
			if (r === "full") return err("That game already has two players", 409);
			return json({ code, ...r });
		}

		if (path === "/ws/lobby") {
			if (await limited("lobby", 10)) return err("Too many requests, wait a minute", 429);
			return ctx.exports.Lobby.getByName("lobby").fetch(request);
		}
		const ws = path.match(/^\/ws\/([A-Z0-9]{6})$/);
		if (ws && CODE_RE.test(ws[1])) {
			if (await limited("ws", 60)) return err("Too many requests, wait a minute", 429);
			return ctx.exports.Game.getByName(ws[1]).fetch(request);
		}
		return err("Not found", 404);
	},
} satisfies ExportedHandler<Cloudflare.Env>;

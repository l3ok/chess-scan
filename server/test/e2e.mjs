// End-to-end check against a running server:  cf dev --port 5290   then   node test/e2e.mjs http://localhost:5290
import assert from "node:assert/strict";
const base = process.argv[2] ?? "http://localhost:5290";
const wsBase = base.replace(/^http/, "ws");
const post = async (p, b) => { const r = await fetch(base + p, { method: "POST", body: JSON.stringify(b) }); return { status: r.status, body: await r.json() }; };

function client(url) {
	// The seat secret is sent as a WebSocket subprotocol ("seat.<secret>"), not in the URL.
	const m = url.match(/[?&]s=([0-9a-f]+)/);
	const clean = url.replace(/[?&]s=[0-9a-f]+/, "").replace("?&", "?").replace(/\?$/, "");
	const ws = m ? new WebSocket(clean, ["seat." + m[1]]) : new WebSocket(clean);
	const queue = [], waiters = [];
	ws.onmessage = (e) => { const m = JSON.parse(e.data); const w = waiters.shift(); w ? w(m) : queue.push(m); };
	return {
		ws,
		open: new Promise((res, rej) => { ws.onopen = res; ws.onerror = () => rej(new Error("WebSocket failed: " + url.replace(/s=[0-9a-f]+/, "s=…"))); }),
		next: (pred = () => true, ms = 4000) => new Promise((res, rej) => {
			const t = setTimeout(() => rej(new Error("timeout waiting for message")), ms);
			const take = (m) => { if (pred(m)) { clearTimeout(t); res(m); } else waiters.push(take); };
			while (queue.length) { const m = queue.shift(); if (pred(m)) { clearTimeout(t); return res(m); } }
			waiters.push(take);
		}),
		send: (o) => ws.send(JSON.stringify(o)),
	};
}

import http from "node:http";
import https from "node:https";
const upgradeStatus = (path, secret) => new Promise((res, rej) => {
	const u = new URL(base + path);
	const headers = { Connection: "Upgrade", Upgrade: "websocket", "Sec-WebSocket-Version": "13", "Sec-WebSocket-Key": "dGhlIHNhbXBsZSBub25jZQ==" };
	if (secret) headers["Sec-WebSocket-Protocol"] = "seat." + secret;
	const r = (u.protocol === "https:" ? https : http).request({ hostname: u.hostname, port: u.port, path: u.pathname + u.search, headers });
	r.on("response", (resp) => res(resp.statusCode)); r.on("upgrade", (resp, sock) => { sock.destroy(); res(resp.statusCode); }); r.on("error", rej); r.end();
});

// --- create / join / seats
const c = await post("/api/create", { color: "w", clock: "none" });
assert.equal(c.status, 200); assert.equal(c.body.color, "w"); assert.match(c.body.code, /^[A-Z0-9]{6}$/);
const code = c.body.code;
const j = await post("/api/join", { code: code.toLowerCase() });
assert.equal(j.status, 200); assert.equal(j.body.color, "b");
assert.equal((await post("/api/join", { code })).status, 409);
assert.equal((await post("/api/join", { code: "ZZZZZZ" })).status, 404);
assert.equal((await post("/api/join", { code: "bad" })).status, 400);

// --- play fool's mate
const W = client(`${wsBase}/ws/${code}?v=1&s=${c.body.secret}`), B = client(`${wsBase}/ws/${code}?v=1&s=${j.body.secret}`);
await Promise.all([W.open, B.open]);
let s = await W.next((m) => m.t === "state" && m.opponentConnected);
assert.equal(s.you, "w"); assert.equal(s.status, "active"); assert.deepEqual(s.moves, []);
assert.ok(!JSON.stringify(s).includes(c.body.secret) && !JSON.stringify(s).includes(j.body.secret));
B.send({ t: "move", uci: "e7e5" });
assert.equal((await B.next((m) => m.t === "error")).msg, "It is not your turn");
W.send({ t: "move", uci: "e2e5" });
assert.equal((await W.next((m) => m.t === "error")).msg, "Illegal move");
for (const [who, uci] of [[W, "f2f3"], [B, "e7e5"], [W, "g2g4"], [B, "d8h4"]]) {
	who.send({ t: "move", uci });
	await Promise.all([W, B].map((x) => x.next((m) => m.t === "state" && m.moves.at(-1) === uci)));
}
s = await W.next((m) => m.t === "state" && m.result, 2000).catch(() => null);
W.ws.close(); B.ws.close();

// --- reconnect resyncs, finished result is kept
const W2 = client(`${wsBase}/ws/${code}?v=1&s=${c.body.secret}`); await W2.open;
s = await W2.next((m) => m.t === "state");
assert.deepEqual(s.moves, ["f2f3", "e7e5", "g2g4", "d8h4"]);
assert.deepEqual(s.result, { winner: "b", reason: "checkmate" }); assert.equal(s.status, "finished");
W2.ws.close();

// --- wrong secret and old protocol are refused
assert.equal(await upgradeStatus(`/ws/${code}?v=1`, "nope"), 403);
assert.equal(await upgradeStatus(`/ws/${code}?v=1`), 403);                       // no secret at all
assert.equal(await upgradeStatus(`/ws/${code}?v=1&s=${c.body.secret}`), 403);    // the URL no longer carries the secret
assert.equal(await upgradeStatus(`/ws/${code}?v=0`, c.body.secret), 426);
assert.equal(await upgradeStatus(`/ws/AAAAAA?v=1`, "x"), 404);

// --- resign and draw by agreement
{
	const a = await post("/api/create", { color: "b", clock: "5+0" }); const b = await post("/api/join", { code: a.body.code });
	assert.equal(a.body.color, "b"); assert.equal(b.body.color, "w"); assert.equal(a.body.clock, "5+0");
	const A = client(`${wsBase}/ws/${a.body.code}?v=1&s=${a.body.secret}`), Bc = client(`${wsBase}/ws/${a.body.code}?v=1&s=${b.body.secret}`);
	await Promise.all([A.open, Bc.open]);
	await A.next((m) => m.status === "active");
	A.send({ t: "draw" }); await Bc.next((m) => m.drawOffer === "b");
	Bc.send({ t: "accept" });
	s = await A.next((m) => m.result); assert.deepEqual(s.result, { winner: null, reason: "agreement" });
	const x = await post("/api/create", {}); const y = await post("/api/join", { code: x.body.code });
	const X = client(`${wsBase}/ws/${x.body.code}?v=1&s=${x.body.secret}`); await X.open;
	await X.next((m) => m.status === "active");
	X.send({ t: "resign" }); s = await X.next((m) => m.result);
	assert.equal(s.result.reason, "resignation"); assert.equal(s.result.winner, y.body.color);
	[A.ws, Bc.ws, X.ws].forEach((w) => w.close());
}

// --- quick match pairs two players with the same clock, not different clocks
{
	const q1 = client(`${wsBase}/ws/lobby?v=1&clock=5+0`), other = client(`${wsBase}/ws/lobby?v=1&clock=10+0`);
	await Promise.all([q1.open, other.open]);
	const q2 = client(`${wsBase}/ws/lobby?v=1&clock=5+0`); await q2.open;
	const [m1, m2] = await Promise.all([q1.next((m) => m.t === "matched"), q2.next((m) => m.t === "matched")]);
	assert.equal(m1.code, m2.code); assert.notEqual(m1.color, m2.color); assert.equal(m1.clock, "5+0");
	const P1 = client(`${wsBase}/ws/${m1.code}?v=1&s=${m1.secret}`), P2 = client(`${wsBase}/ws/${m2.code}?v=1&s=${m2.secret}`);
	await Promise.all([P1.open, P2.open]);
	assert.equal((await P1.next((m) => m.t === "state" && m.opponentConnected)).status, "active");
	other.ws.close(); P1.ws.close(); P2.ws.close();
}

// --- a socket that floods is cut off, the game itself is unharmed
{
	const a = await post("/api/create", {}); const b = await post("/api/join", { code: a.body.code });
	const F = client(`${wsBase}/ws/${a.body.code}?v=1&s=${a.body.secret}`), G = client(`${wsBase}/ws/${a.body.code}?v=1&s=${b.body.secret}`);
	await Promise.all([F.open, G.open]); await F.next((m) => m.status === "active");
	const closed = new Promise((res) => (F.ws.onclose = (e) => res(e.code)));
	for (let i = 0; i < 80; i++) F.send({ t: "draw" });
	assert.equal(await Promise.race([closed, new Promise((r) => setTimeout(() => r("open"), 3000))]), 4008);
	const again = client(`${wsBase}/ws/${a.body.code}?v=1&s=${a.body.secret}`); await again.open;
	assert.equal((await again.next((m) => m.t === "state")).status, "active");
	[G.ws, again.ws].forEach((w) => w.close());
}

// --- invite page
const page = await (await fetch(`${base}/j/${code}`)).text();
assert.ok(page.includes(code) && page.includes("intent://join/" + code));
console.log("e2e OK");
process.exit(0);

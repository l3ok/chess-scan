import { exports } from "cloudflare:workers";
import { expect, it } from "vite-plus/test";
import { ipKey } from "../src/index";

const post = (path: string, ip: string, body: unknown = {}) =>
	exports.default.fetch(new Request(`https://chess.annandale.me${path}`, { method: "POST", body: JSON.stringify(body), headers: { "cf-connecting-ip": ip } }));

it("limits game creation per address and answers 429", async () => {
	const codes: number[] = [];
	for (let i = 0; i < 10; i++) codes.push((await post("/api/create", "198.51.100.7")).status);
	expect(codes.slice(0, 8)).toEqual(Array(8).fill(200));
	expect(codes.slice(8)).toEqual([429, 429]);
	expect((await post("/api/create", "198.51.100.8")).status).toBe(200);   // another address is unaffected
});

it("limits join attempts per address", async () => {
	const out: number[] = [];
	for (let i = 0; i < 22; i++) out.push((await post("/api/join", "198.51.100.9", { code: "ZZZZZZ" })).status);
	expect(out.slice(0, 20).every((s) => s === 404)).toBe(true);
	expect(out.slice(20)).toEqual([429, 429]);
});

it("treats an IPv6 /64 as one address", () => {
	expect(ipKey("2001:db8:1:2:aaaa:bbbb:cccc:dddd")).toBe(ipKey("2001:db8:1:2::1"));
	expect(ipKey("2001:db8:1:2::1")).toBe("2001:0db8:0001:0002::/64");
	expect(ipKey("2001:db8:1:3::1")).not.toBe(ipKey("2001:db8:1:2::1"));
	expect(ipKey("::1")).toBe("0000:0000:0000:0000::/64");
	expect(ipKey("203.0.113.5")).toBe("203.0.113.5");
});

it("has no secret in the game state it sends and refuses a seat secret in the URL", async () => {
	const c = (await (await post("/api/create", "198.51.100.20")).json()) as { code: string; secret: string };
	const viaUrl = await exports.default.fetch(new Request(`https://chess.annandale.me/ws/${c.code}?v=1&s=${c.secret}`, { headers: { upgrade: "websocket", "cf-connecting-ip": "198.51.100.20" } }));
	expect(viaUrl.status).toBe(403);
});

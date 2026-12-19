import { describe, expect, it } from "vite-plus/test";
import { CODE_RE, MAX_GIFTS, giftHint, useHint, answerDraw, newGame, nextDeadline, offerDraw, playMove, randomCode, resign, takeSeat, tick, turnOf, view, type GameData } from "../src/game";

const started = (clock = "none", t = 1000): GameData => {
	const g = newGame("ABC234", clock, t);
	expect(takeSeat(g, "sw", "w", t)).toBe("w");
	expect(takeSeat(g, "sb", "any", t)).toBe("b");
	return g;
};
const play = (g: GameData, who: "w" | "b", uci: string, t = 2000) => playMove(g, who, uci, t);

describe("seats", () => {
	it("starts the game when both seats are taken and refuses a third", () => {
		const g = newGame("ABC234", "none", 0);
		expect(g.status).toBe("waiting");
		takeSeat(g, "a", "b", 0); expect(g.status).toBe("waiting");
		expect(takeSeat(g, "x", "b", 0)).toBeNull();           // black already taken
		expect(takeSeat(g, "c", "any", 0)).toBe("w"); expect(g.status).toBe("active");
		expect(takeSeat(g, "d", "any", 0)).toBeNull();
	});
});

describe("moves", () => {
	it("accepts legal moves in turn and rejects the rest", () => {
		const g = started();
		expect(play(g, "b", "e7e5")).toEqual({ ok: false, error: "It is not your turn" });
		expect(play(g, "w", "e2e5")).toEqual({ ok: false, error: "Illegal move" });
		expect(play(g, "w", "zz")).toEqual({ ok: false, error: "Bad move" });
		expect(play(g, "w", "e2e4")).toEqual({ ok: true });
		expect(turnOf(g)).toBe("b");
		expect(g.moves).toEqual(["e2e4"]);
	});
	it("handles castling, en passant and promotion", () => {
		const g = started();
		for (const [w, m] of [["w", "e2e4"], ["b", "a7a6"], ["w", "e4e5"], ["b", "d7d5"], ["w", "e5d6"]] as const) expect(play(g, w, m).ok).toBe(true); // en passant
		const h = started();
		for (const [w, m] of [["w", "g1f3"], ["b", "g8f6"], ["w", "e2e3"], ["b", "e7e6"], ["w", "f1e2"], ["b", "f8e7"], ["w", "e1g1"]] as const) expect(play(h, w, m).ok).toBe(true); // castle
		const p = started();
		for (const [w, m] of [["w", "a2a4"], ["b", "b7b5"], ["w", "a4b5"], ["b", "a7a6"], ["w", "b5a6"], ["b", "c7c6"], ["w", "a6a7"], ["b", "c6c5"]] as const) expect(play(p, w, m).ok).toBe(true);
		expect(play(p, "w", "a7a8").ok).toBe(false);            // promotion piece required
		expect(play(p, "w", "a7b8q")).toEqual({ ok: true });
	});
	it("detects checkmate and stalemate", () => {
		const g = started();
		for (const [w, m] of [["w", "f2f3"], ["b", "e7e5"], ["w", "g2g4"], ["b", "d8h4"]] as const) play(g, w, m);
		expect(g.status).toBe("finished"); expect(g.result).toEqual({ winner: "b", reason: "checkmate" });
		expect(play(g, "w", "a2a3").ok).toBe(false);
	});
	it("ends a game drawn by repetition", () => {
		const g = started();
		for (let i = 0; i < 2; i++) for (const [w, m] of [["w", "g1f3"], ["b", "g8f6"], ["w", "f3g1"], ["b", "f6g8"]] as const) play(g, w, m);
		expect(g.status).toBe("finished"); expect(g.result?.winner).toBeNull();
	});
});

describe("resign and draws", () => {
	it("resignation gives the other side the win", () => {
		const g = started(); resign(g, "w", 5);
		expect(g.result).toEqual({ winner: "b", reason: "resignation" });
	});
	it("a draw needs an offer and an accept; a move cancels the offer", () => {
		const g = started();
		expect(answerDraw(g, "b", true, 1).ok).toBe(false);
		offerDraw(g, "w", 1); expect(g.drawOffer).toBe("w");
		play(g, "w", "e2e4"); expect(g.drawOffer).toBeNull();
		offerDraw(g, "b", 3); expect(answerDraw(g, "w", true, 4).ok).toBe(true);
		expect(g.result).toEqual({ winner: null, reason: "agreement" });
	});
	it("mutual offers draw immediately and a decline clears the offer", () => {
		const g = started(); offerDraw(g, "w", 1); offerDraw(g, "b", 2); expect(g.result?.reason).toBe("agreement");
		const h = started(); offerDraw(h, "w", 1); answerDraw(h, "b", false, 2); expect(h.drawOffer).toBeNull(); expect(h.status).toBe("active");
	});
});

describe("clocks", () => {
	it("runs the mover's clock, adds the increment and flags on time", () => {
		const g = started("3+2", 0);                 // 3 min + 2 s
		play(g, "w", "e2e4", 10_000);                // White used 10 s, gets +2 s
		expect(g.remaining.w).toBe(180_000 - 10_000 + 2_000);
		expect(nextDeadline(g)).toBe(10_000 + 180_000);   // Black to move since t=10 s
		expect(tick(g, 10_000 + 179_999)).toBe(false);
		expect(tick(g, 10_000 + 180_000)).toBe(true);
		expect(g.result).toEqual({ winner: "w", reason: "timeout" });
	});
	it("a move made after time ran out loses on time", () => {
		const g = started("5+0", 0);
		expect(play(g, "w", "e2e4", 5 * 60_000 + 1).ok).toBe(true);
		expect(g.result).toEqual({ winner: "b", reason: "timeout" });
	});
});

describe("expiry and views", () => {
	it("expires waiting and idle untimed games", () => {
		const w = newGame("ABC234", "none", 0);
		expect(tick(w, 59 * 60_000)).toBe(false); expect(tick(w, 61 * 60_000)).toBe(true);
		const g = started("none", 0); expect(tick(g, 49 * 3600_000)).toBe(true); expect(g.result?.reason).toBe("abandoned");
	});
	it("never leaks seat secrets", () => {
		const g = started();
		const s = JSON.stringify(view(g, "w", true, 5));
		expect(s).not.toContain("sw"); expect(s).not.toContain("sb");
		expect(view(g, "b", false, 5)).toMatchObject({ you: "b", opponentConnected: false, status: "active" });
	});
	it("makes codes that match the pattern", () => {
		for (let i = 0; i < 200; i++) expect(randomCode()).toMatch(CODE_RE);
	});
});

describe("gifted hints", () => {
	it("lets a player give hints that the other spends on their own turn", () => {
		const g = started();
		expect(useHint(g, "w", 2000)).toEqual({ ok: false, error: "You have no hint to use" });
		expect(giftHint(g, "b", 2000)).toEqual({ ok: true });            // Black gives White a hint
		expect(view(g, "w", true, 2000).hints).toEqual({ have: 1, opponentHas: 0, canGive: MAX_GIFTS });
		expect(view(g, "b", true, 2000).hints).toEqual({ have: 0, opponentHas: 1, canGive: MAX_GIFTS - 1 });
		play(g, "w", "e2e4");
		expect(useHint(g, "w", 3000)).toEqual({ ok: false, error: "Use the hint on your own turn" });
		play(g, "b", "e7e5");
		expect(useHint(g, "w", 4000)).toEqual({ ok: true });
		expect(useHint(g, "w", 4000).ok).toBe(false);                     // spent
	});
	it("limits gifts and refuses them outside a running game", () => {
		const g = started();
		for (let i = 0; i < MAX_GIFTS; i++) expect(giftHint(g, "w", 2000).ok).toBe(true);
		expect(giftHint(g, "w", 2000).ok).toBe(false);
		expect(view(g, "b", true, 2000).hints.have).toBe(MAX_GIFTS);
		const w = newGame("ABC234", "none", 0); expect(giftHint(w, "w", 0).ok).toBe(false);
	});
});

import { defineConfig, exports } from "cf/config";
import * as entrypoint from "./src/index.ts" with { type: "cf-worker" };

export default defineConfig({
	worker: {
		name: "chess-scan-games",
		compatibilityDate: "2026-11-17",
		entrypoint,
		domains: ["chess.annandale.me"],
		workersDev: false,
		previewUrls: false,
		exports: {
			Game: exports.durableObject({ storage: "sqlite" }),
			Lobby: exports.durableObject({ storage: "sqlite" }),
			Limiter: exports.durableObject({ storage: "sqlite" }),
		},
	},
});

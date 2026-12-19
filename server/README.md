# Chess Scan game server

Cloudflare Worker + Durable Objects (TypeScript). One `Game` object per game referees it with chess.js (legal moves, turn order,
mate/draws, clocks, resign, draw offers); one `Lobby` object pairs quick-match players; `Limiter` throttles requests per address.

Protocol (version 1): `POST /api/create {color, clock}` and `POST /api/join {code}` hand out a seat (`code`, `secret`, `color`);
then a WebSocket to `/ws/<code>?v=1&s=<secret>` receives a full `state` message after every change and sends
`move`/`resign`/`draw`/`accept`/`decline`, plus `gift` (give the opponent one of up to 3 engine hints) and `usehint` (spend one on your own turn; the server answers `hintok` and your own engine then analyses — the server never sees an engine move). The state message carries `hints: {have, opponentHas, canGive}`; older servers and clients simply omit/ignore it. Quick match: WebSocket `/ws/lobby?v=1&clock=5%2B0`. `/j/<code>` is an invitation page.

```
npm install
npx vp test run                       # rules, clocks, seats (pure logic)
cf dev --port 5290                    # local server
node test/e2e.mjs http://localhost:5290
CHESS_SERVER=http://localhost:5290 ../gradlew -p .. testDebugUnitTest --tests '*RealServerTest*'   # the real app client against it
cf deploy                             # needs your own Cloudflare account; set the hostname in cloudflare.config.ts
```

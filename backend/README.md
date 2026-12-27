# TrackSeed backend

Fastify + TypeScript on Node 26 (Node runs the `.ts` files directly, no build step), PostgreSQL in Docker.

## Run it

From `TrackSeed/`:

```bash
cp .env.example .env      # then set your own password in both lines
docker compose up -d      # starts PostgreSQL on localhost:5432
cd backend && npm install && npm run dev
```

The API listens on http://localhost:3000. The dashboard's dev server forwards `/api` to it, WebSocket included.

Without PostgreSQL, remove or comment out `DATABASE_URL` in `.env`: everything is then kept in memory and lost when the server stops.

## API

With `TEAM_TOKEN` set, every request needs it: `Authorization: Bearer <token>` (the app), or the cookie from `/api/login` (the dashboard).

| Method | Path | |
|---|---|---|
| `POST` | `/api/login` | `{token}`; answers with the cookie |
| `GET` | `/api/tracks` | List of tracks (summaries) |
| `GET` | `/api/tracks/:id` | One track with its cones, in their current state if a session is active |
| `POST` | `/api/tracks` | Upload a track; the body must match `../shared/track.schema.json` |
| `PATCH` | `/api/tracks/:id` | Rename (`{name}`) or move the alignment markers (`{markers: {a: {x, y}, b: {x, y}}}`, refused during a session) |
| `PUT` | `/api/tracks/:id/cones` | Save all the cones of an edited track |
| `DELETE` | `/api/tracks/:id` | Delete a track (its session reports stay) |
| `GET` | `/api/sessions`, `/api/sessions/:id` | Sessions, and one with its cones (the report) |
| `POST` | `/api/sessions` | Start a session without the app |
| `PATCH` | `/api/sessions/:id` | Change `car` or `notes` |
| `POST` | `/api/sessions/:id/finish` | End it; cones not confirmed become missing |
| `DELETE` | `/api/sessions/:id` | Delete an ended session |
| WebSocket | `/api/tracks/:id/live` | Follow a track; the phone also sends its actions here |

The WebSocket messages are in `../shared/messages.ts`. The server decides every cone's state (`src/live.ts`) and broadcasts it. Each message from the phone has a `msgId`, so one sent twice counts once.

## Checks

```bash
npm test             # in memory and on PGlite (PostgreSQL inside Node): no database needed
npm run type-check
```

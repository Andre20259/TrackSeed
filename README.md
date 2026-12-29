# TrackSeed

AR cone placement and a live track digital twin for Formula Student Driverless.

Setting out an FS track today takes several people, a tape measure, and trigonometry, and nobody checks the result afterwards. TrackSeed lets one person do it with one phone:

1. **Load the plan.** Upload the track as JSON in the web dashboard.
2. **Align.** Scan two markers on the start line, then realign at markers along the track to limit drift.
3. **Place and verify.** AR shows where each cone goes, and the phone checks the position and colour.
4. **Live twin.** The dashboard follows placement as it happens, and edits made there go back to the phone.
5. **Identify the car.** An on-device classifier links each test session to the car that ran it.


## Status

Prototype. Upload a track, set it out with the app, follow it live in the dashboard, and read the session report. On the phone, one model finds the cones and another names the car when the track is finished; the placer confirms both, and can always choose by hand.

Placing cones needs an [ARCore phone](https://developers.google.com/ar/devices). It has not been tried in the field yet: see `docs/validation/`.

## Repository layout

| Path | Contents |
|------|----------|
| `android/` | Android app (Kotlin, Jetpack Compose, ARCore through SceneView). |
| `backend/` | REST API and WebSocket server (Fastify, PostgreSQL). See its README. |
| `dashboard/` | Web dashboard (Vue 3, Vite, Vuetify, Pinia): track list, live twin map and editor, upload, session reports. |
| `shared/` | Types and messages shared by the dashboard and the backend, and mirrored in the Android app. |
| `docs/validation/` | How to measure accuracy, setup time and delay in the field. |
| `docs/LaTeX_paper/` | State-of-the-art paper and project proposal (IEEE format). |
| `docs/presentation/` | Slide decks (EN and PT). |
| `docs/markers/` | Printable markers (ARCore Augmented Images): A and B align the track, C to H correct drift, and the script that makes them. |

Track coordinates are in metres in the track's local frame, with x pointing east and y pointing north. Marker A is at the origin unless the track says otherwise.

## Running

Start the backend first, as described in `backend/README.md`.

### Dashboard

Requires Node 22.18+ or 24.12+.

```bash
cd dashboard
npm install
npm run dev
```

Other scripts:

| Command | What it does |
|---------|--------------|
| `npm run test:unit` | Run the unit tests (Vitest) |
| `npm run build` | Type-check and build |
| `npm run lint` | Lint the code |

### Android app

Open `android/` in Android Studio and run the `app` configuration, or build from the command line:

```bash
cd android
./gradlew assembleDebug
```

The app needs Android 8.0 (API 26) or later; placing cones also needs ARCore and the camera. Set the server's address (and the team token) in Settings.

The unit tests run with `./gradlew testDebugUnitTest`. Two of them talk to a real backend and are skipped unless `TRACKSEED_TEST_SERVER` points to one, e.g. `http://127.0.0.1:3000`. Use one without a database: they leave test tracks behind.

### Everything on one server

```bash
cp .env.example .env      # set POSTGRES_PASSWORD, TEAM_TOKEN and SITE_ADDRESS
docker compose -f docker-compose.prod.yml up -d --build
```

With a domain in `SITE_ADDRESS`, Caddy gets the HTTPS certificate by itself (ports 80 and 443 must be open). With `:80` it is plain HTTP, so the token travels unencrypted: only on a network you trust.

### Paper

Compile `docs/LaTeX_paper/main.tex` with pdfLaTeX and BibTeX. See `docs/LaTeX_paper/README.txt` for the steps.

## Architecture

- **Android app:** AR alignment and guidance, manual cone confirmation, offline queue, pictures for training.
- **Backend:** REST API, WebSocket sync, and the digital twin database.
- **Web dashboard:** a live 2D digital twin, a track editor, and session reports.
- **Models on the phone (LiteRT):** `cones.tflite` finds the cones, `car_classifier.tflite` names the car.
- **Still to come:** the repository that updates the models.

The server is the only writer of the twin. The phone sends `cone_confirmed` messages over WebSocket and queues them while it is offline. The server broadcasts `snapshot`, `cone_upserted`, and `cone_removed` messages to every client. Both vision models run on the phone with LiteRT.

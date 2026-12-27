import { createHash, randomBytes, timingSafeEqual } from 'node:crypto'
import { readFileSync } from 'node:fs'
import websocket from '@fastify/websocket'
import Fastify, { type FastifyRequest } from 'fastify'
import {
  DEFAULT_TOLERANCE_CM, MIN_MARKER_DISTANCE_M, markerDistance, type ClientMessage, type Markers, type TrackPlan,
} from '../../shared/messages.ts'
import { createLive } from './live.ts'
import type { SavedCone, TrackStore } from './store.ts'

// The same file the dashboard and other FS tools can use to produce valid tracks.
const trackSchema = JSON.parse(readFileSync(new URL('../../shared/track.schema.json', import.meta.url), 'utf8'))
const coneSchema = trackSchema.properties.cones.items
// A saved track is its full cone list; each cone keeps its id so edits never renumber the others.
const savedConesSchema = {
  ...trackSchema.properties.cones,
  items: {
    ...coneSchema,
    required: [...coneSchema.required, 'id'],
    properties: { ...coneSchema.properties, id: { type: 'integer', minimum: 1, maximum: 1_000_000 } },
  },
}

const text = (maxLength: number) => ({ type: 'string', maxLength })
const id = { type: 'string', pattern: '^[A-Za-z0-9_-]{1,64}$' }
const at = { type: 'string', format: 'date-time' }
const toleranceCm = { type: 'number', minimum: 1, maximum: 200 }
const object = (required: Record<string, unknown>, optional: Record<string, unknown> = {}) => ({
  type: 'object',
  required: Object.keys(required),
  properties: { ...required, ...optional },
  additionalProperties: false,
})
// What the phone may send over the WebSocket (ClientMessage in shared/messages.ts).
const clientMessageSchema = {
  oneOf: [
    object({ type: { const: 'session_start' }, msgId: id, at, sessionId: id, placer: text(80), toleranceCm }),
    object(
      {
        type: { const: 'cone_confirmed' }, msgId: id, at, sessionId: id, coneId: { type: 'integer' },
        colour: coneSchema.properties.colour, x: coneSchema.properties.x, y: coneSchema.properties.y,
        source: { enum: ['manual', 'model'] },
      },
      { confidence: { type: 'number', minimum: 0, maximum: 1 } },
    ),
    object({ type: { const: 'session_finish' }, msgId: id, at, sessionId: id, car: text(40) }),
  ],
}

const tooClose = (m?: Markers) => !!m && markerDistance(m) < MIN_MARKER_DISTANCE_M
const TOO_CLOSE = { message: `Markers A and B must be at least ${MIN_MARKER_DISTANCE_M} m apart.` }

type Id = { Params: { id: string } }

/** URL-friendly id from the track name, with a random suffix so two uploads never clash. */
export const newTrackId = (name: string) =>
  `${name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 48) || 'track'}-${randomBytes(2).toString('hex')}`

const COOKIE = 'trackseed'
const sha = (v: string) => createHash('sha256').update(v).digest('hex')

export interface AppOptions {
  logger?: boolean
  /** When set, every request needs this team token. */
  teamToken?: string
}

export function buildApp(store: TrackStore, { logger = false, teamToken }: AppOptions = {}) {
  const app = Fastify({
    logger,
    // Reject "12" where a number is expected instead of silently converting it, and unknown fields instead of dropping them.
    ajv: { customOptions: { coerceTypes: false, removeAdditional: false } },
  })
  const live = createLive(store)
  // Compared as hashes: equal lengths for timingSafeEqual, and the cookie never holds the token itself.
  const expected = teamToken ? sha(teamToken) : ''
  const isHash = (v: string) => v.length === expected.length && timingSafeEqual(Buffer.from(v), Buffer.from(expected))

  // The phone sends the token in the Authorization header; the dashboard signs in once and then has the cookie,
  // which browsers also send when opening a WebSocket.
  const signedIn = (req: FastifyRequest) => {
    const cookie = req.headers.cookie?.split('; ').find((c) => c.startsWith(`${COOKIE}=`))
    return isHash(sha(req.headers.authorization?.replace(/^Bearer /, '') ?? '')) || isHash(cookie?.slice(COOKIE.length + 1) ?? '')
  }
  app.register(websocket, { options: { maxPayload: 16 * 1024 } })
  // After the plugin, whose own hook must run first: it closes the connection of a refused WebSocket.
  app.after(() => {
    app.addHook('onRequest', async (req, reply) => {
      if (teamToken && req.routeOptions.url !== '/api/login' && !signedIn(req)) {
        return reply.code(401).send({ message: 'The team token is missing or wrong.' })
      }
    })
  })

  app.post<{ Body: { token: string } }>('/api/login', { schema: { body: object({ token: text(200) }) } }, (req, reply) => {
    if (!teamToken) return reply.code(204).send()
    if (!isHash(sha(req.body.token))) return reply.code(401).send({ message: 'Wrong team token.' })
    const secure = req.headers['x-forwarded-proto'] === 'https' ? '; Secure' : ''
    return reply
      .header('set-cookie', `${COOKIE}=${expected}; Path=/api; HttpOnly; SameSite=Strict; Max-Age=2592000${secure}`)
      .code(204)
      .send()
  })

  app.get('/api/tracks', () => live.tracks())
  app.get<Id>('/api/tracks/:id', (req) => live.track(req.params.id))

  app.post<{ Body: TrackPlan }>('/api/tracks', { schema: { body: trackSchema } }, async (req, reply) => {
    if (tooClose(req.body.markers)) return reply.code(400).send(TOO_CLOSE)
    const plan = { ...req.body, name: req.body.name.trim() }
    return reply.code(201).send(await store.insert(newTrackId(plan.name), plan))
  })

  app.patch<Id & { Body: { name?: string; markers?: Markers } }>(
    '/api/tracks/:id',
    {
      schema: {
        body: {
          ...object({}, { name: trackSchema.properties.name, markers: trackSchema.properties.markers }),
          minProperties: 1,
          definitions: trackSchema.definitions,
        },
      },
    },
    (req, reply) => {
      const { name, markers } = req.body
      if (tooClose(markers)) return reply.code(400).send(TOO_CLOSE)
      return live.patchTrack(req.params.id, { name: name?.trim(), markers })
    },
  )

  // Saves an edited track in one go: cones left out are removed, new ids are added.
  app.put<Id & { Body: SavedCone[] }>('/api/tracks/:id/cones', { schema: { body: savedConesSchema } }, (req, reply) => {
    if (new Set(req.body.map((c) => c.id)).size !== req.body.length) {
      return reply.code(400).send({ message: 'Two cones have the same id' })
    }
    return live.saveCones(req.params.id, req.body)
  })

  app.delete<Id>('/api/tracks/:id', async (req, reply) => {
    await live.removeTrack(req.params.id)
    return reply.code(204).send()
  })

  app.get('/api/sessions', () => live.sessions())
  app.get<Id>('/api/sessions/:id', (req) => live.report(req.params.id))

  app.post<{ Body: { id: string; trackId: string; placer: string; toleranceCm?: number } }>(
    '/api/sessions',
    { schema: { body: object({ id, trackId: text(200), placer: text(80) }, { toleranceCm }) } },
    async (req, reply) => {
      const { id: sessionId, trackId, placer, toleranceCm = DEFAULT_TOLERANCE_CM } = req.body
      await live.start(trackId, { sessionId, placer, toleranceCm, at: new Date().toISOString() })
      return reply.code(201).send(await live.report(sessionId))
    },
  )
  app.post<Id>('/api/sessions/:id/finish', async (req) => {
    await live.finish(req.params.id)
    return live.report(req.params.id)
  })
  app.patch<Id & { Body: { car?: string; notes?: string } }>(
    '/api/sessions/:id',
    { schema: { body: object({}, { car: text(40), notes: text(5000) }) } },
    (req) => live.patchSession(req.params.id, req.body),
  )
  app.delete<Id>('/api/sessions/:id', async (req, reply) => {
    await live.removeSession(req.params.id)
    return reply.code(204).send()
  })

  // In its own plugin, so the WebSocket plugin above is loaded first.
  app.register(async (ws) => {
    ws.get<Id>(
      '/api/tracks/:id/live',
      {
        websocket: true,
        // Browsers let any website open a WebSocket here: accept only pages served from this same address.
        preValidation: async (req, reply) => {
          const { origin, host } = req.headers
          if (origin && URL.parse(origin)?.host !== host) return reply.code(403).send({ message: 'Wrong origin' })
        },
      },
      (socket, req) => {
        const trackId = req.params.id
        const send = (m: unknown) => socket.send(JSON.stringify(m))
        const fail = (e: unknown) => {
          // The phone keeps what was not acknowledged and sends it again after reconnecting.
          req.log.error(e)
          socket.close(1011, 'Server error')
        }
        const valid = req.compileValidationSchema(clientMessageSchema)

        const following = live.follow(trackId, send)
        following.catch((e) => ('statusCode' in e ? socket.close(4404, e.message) : fail(e)))
        socket.on('close', () => following.then((stop) => stop(), () => {}))

        socket.on('message', (data) => {
          let m: ClientMessage
          try {
            m = JSON.parse(String(data))
          } catch {
            return socket.close(1007, 'Not JSON')
          }
          if (!valid(m)) {
            const msgId = typeof m?.msgId === 'string' ? m.msgId : ''
            return send({ type: 'ack', msgId, ok: false, reason: 'The server does not understand this message.' })
          }
          live.receive(trackId, m).then(send, fail)
        })
      },
    )
  })

  return app
}

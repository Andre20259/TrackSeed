import assert from 'node:assert/strict'
import { once } from 'node:events'
import { connect as dial, type AddressInfo } from 'node:net'
import { describe, test } from 'node:test'
import { PGlite } from '@electric-sql/pglite'
import type { ClientMessage, ConeConfirmed, ServerMessage, Session, SessionReport, Track, TrackPlan, TrackSummary } from '../../shared/messages.ts'
import { trackLength } from '../../shared/trackLength.ts'
import { buildApp, type AppOptions } from './app.ts'
import { memoryStore, pgStore, type TrackStore } from './store.ts'

const plan: TrackPlan = {
  name: 'Accel',
  type: 'acceleration',
  cones: [
    { x: 0, y: 1.5, colour: 'blue' },
    { x: 5, y: 1.5, colour: 'blue' },
    { x: 0, y: -1.5, colour: 'yellow' },
  ],
}
const at = (s: number) => new Date(Date.UTC(2026, 11, 15, 10, 0, s)).toISOString()
const start = (over = {}): ClientMessage => ({ type: 'session_start', msgId: 'm-start', at: at(0), sessionId: 's1', placer: 'Ana', toleranceCm: 25, ...over })
const confirm = (msgId: string, coneId: number, over: Partial<ConeConfirmed> = {}): ClientMessage => ({
  type: 'cone_confirmed', msgId, at: at(10), sessionId: 's1', coneId, colour: 'blue', x: 0, y: 1.5, source: 'manual', ...over,
})
const finish = (over = {}): ClientMessage => ({ type: 'session_finish', msgId: 'm-finish', at: at(600), sessionId: 's1', car: 'T26', ...over })

async function setup(store: TrackStore, options: AppOptions = {}) {
  const app = buildApp(store, options)
  await app.ready()
  const { id } = await store.insert('t1', plan)
  const get = async <T>(url: string) => (await app.inject({ url })).json<T>()

  /** One connected client. `next(type)` waits for the next message of that type; `send` waits for its ack. */
  async function connect(headers = {}) {
    const inbox: ServerMessage[] = []
    let wake = () => {}
    const socket = await app.injectWS(`/api/tracks/${id}/live`, { headers }, {
      onInit: (ws) => ws.on('message', (d) => { inbox.push(JSON.parse(String(d))); wake() }),
    })
    async function next<K extends ServerMessage['type']>(type: K): Promise<Extract<ServerMessage, { type: K }>> {
      for (;;) {
        const i = inbox.findIndex((m) => m.type === type)
        if (i >= 0) return inbox.splice(i, 1)[0] as Extract<ServerMessage, { type: K }>
        await new Promise<void>((r) => (wake = r))
      }
    }
    return { socket, inbox, next, send: (m: unknown) => { socket.send(JSON.stringify(m)); return next('ack') } }
  }
  return { app, id, get, connect }
}

const stores: [string, () => Promise<TrackStore>][] = [
  ['memory', async () => memoryStore()],
  ['PostgreSQL', async () => { const db = new PGlite(); return pgStore((text, params) => db.query(text, params)) }],
]

for (const [name, make] of stores) {
  describe(`live session on the ${name} store`, () => {
    test('the server decides each cone and the dashboard follows', async () => {
      const { get, connect, id } = await setup(await make())
      const phone = await connect()
      const dashboard = await connect()
      assert.equal((await dashboard.next('snapshot')).track.activeSessionId, undefined)

      assert.equal((await phone.send(start())).ok, true)
      assert.equal((await dashboard.next('snapshot')).track.activeSessionId, 's1')
      assert.equal((await get<TrackSummary[]>('/api/tracks'))[0]?.activeSessionId, 's1')

      await phone.send(confirm('a', 1, { x: 0.06, y: 1.58 }))
      const ok = (await dashboard.next('cone_upserted')).cone
      assert.deepEqual([ok.id, ok.state, ok.offsetCm, ok.attempts, ok.confirmedAt], [1, 'verified', 10, 1, at(10)])

      await phone.send(confirm('b', 2, { x: 5.3, y: 1.5 }))
      assert.equal((await dashboard.next('cone_upserted')).cone.state, 'placed')
      await phone.send(confirm('c', 2, { x: 5, y: 1.5 }))
      const fixed = (await dashboard.next('cone_upserted')).cone
      assert.deepEqual([fixed.state, fixed.attempts], ['verified', 2])

      await phone.send(confirm('d', 3, { y: -1.5 }))
      const wrong = (await dashboard.next('cone_upserted')).cone
      assert.deepEqual([wrong.state, wrong.colour, wrong.foundColour], ['wrong_colour', 'yellow', 'blue'])

      // The states are stored: a page opened now sees them.
      assert.deepEqual((await get<Track>(`/api/tracks/${id}`)).cones.map((c) => c.state), ['verified', 'verified', 'wrong_colour'])
    })

    test('a resent message counts once', async () => {
      const { get, connect } = await setup(await make())
      const phone = await connect()
      await phone.send(start())
      await phone.send(start())
      await phone.send(confirm('a', 1))
      assert.equal((await phone.send(confirm('a', 1))).ok, true)
      assert.equal((await get<SessionReport>('/api/sessions/s1')).cones[0]?.attempts, 1)
    })

    test('finishing marks what is left as missing, frees the track and keeps the report after the track is deleted', async () => {
      const { app, get, connect, id } = await setup(await make())
      const phone = await connect()
      await phone.send(start())
      await phone.send(confirm('a', 1, { x: 0.1 }))
      assert.equal((await app.inject({ method: 'DELETE', url: `/api/tracks/${id}` })).statusCode, 409)
      await phone.send(finish())
      await phone.send(finish())

      // Confirmed offline before the end, arriving after it: still counts. After the end: refused.
      assert.equal((await phone.send(confirm('late', 2, { x: 5 }))).ok, true)
      assert.equal((await phone.send(confirm('too-late', 3, { at: at(601) }))).ok, false)

      const track = await get<Track>(`/api/tracks/${id}`)
      assert.equal(track.activeSessionId, undefined)
      assert.deepEqual(track.cones.map((c) => c.state), ['planned', 'planned', 'planned'])

      assert.equal((await app.inject({ method: 'DELETE', url: `/api/tracks/${id}` })).statusCode, 204)
      const report = await get<SessionReport>('/api/sessions/s1')
      assert.equal(report.trackId, null)
      assert.deepEqual(
        [report.trackName, report.car, report.setupMin, report.conesPlaced, report.missing, report.medianOffsetCm, report.maxOffsetCm],
        ['Accel', 'T26', 10, 2, 1, 5, 10],
      )
      assert.deepEqual(report.cones.map((c) => c.state), ['verified', 'verified', 'missing'])

      await app.inject({ method: 'PATCH', url: '/api/sessions/s1', payload: { notes: 'Wet' } })
      assert.equal((await get<Session[]>('/api/sessions'))[0]?.notes, 'Wet')
      assert.equal((await app.inject({ method: 'DELETE', url: '/api/sessions/s1' })).statusCode, 204)
      assert.deepEqual(await get<Session[]>('/api/sessions'), [])
    })

    test('an edit in the dashboard reaches the phone and only resets the cones it changed', async () => {
      const { app, connect, id } = await setup(await make())
      const phone = await connect()
      await phone.send(start())
      await phone.send(confirm('a', 1))
      await phone.send(confirm('b', 2, { x: 5 }))
      phone.inbox.length = 0

      const saved = await app.inject({
        method: 'PUT', url: `/api/tracks/${id}/cones`,
        payload: [{ id: 1, x: 0, y: 1.5, colour: 'blue' }, { id: 2, x: 6, y: 1.5, colour: 'blue' }, { id: 4, x: 9, y: 0, colour: 'orange' }],
      })
      assert.deepEqual(saved.json<Track>().cones.map((c) => [c.id, c.state]), [[1, 'verified'], [2, 'planned'], [4, 'planned']])
      assert.deepEqual((await phone.next('cone_upserted')).cone, { id: 2, x: 6, y: 1.5, colour: 'blue', state: 'planned' })
      assert.equal((await phone.next('cone_upserted')).cone.id, 4)
      assert.equal((await phone.next('cone_removed')).coneId, 3)

      const gone = await phone.send(confirm('c', 3))
      assert.equal(gone.ok, false)
    })

    test('a second session on the same track is refused until the first ends', async () => {
      const { app, connect } = await setup(await make())
      const phone = await connect()
      await phone.send(start())
      assert.equal((await phone.send(start({ msgId: 'x', sessionId: 's2' }))).ok, false)
      assert.equal((await app.inject({ method: 'POST', url: '/api/sessions/s1/finish' })).statusCode, 200)
      assert.equal((await phone.send(start({ msgId: 'y', sessionId: 's2' }))).ok, true)
    })
  })
}

test('messages the server does not understand are refused', async () => {
  const { connect } = await setup(memoryStore())
  const phone = await connect()
  await phone.send(start())
  for (const bad of [confirm('a', 1, { x: '0' as never }), confirm('a', 1, { colour: 'red' as never }), start({ at: 'now' }), { type: 'hack', msgId: 'z' }, null]) {
    assert.equal((await phone.send(bad)).ok, false, JSON.stringify(bad))
  }
})

test('with a team token, REST and WebSocket need it; the dashboard signs in with a cookie', async () => {
  const { app, connect } = await setup(memoryStore(), { teamToken: 'secret' })
  const list = (headers = {}) => app.inject({ url: '/api/tracks', headers })
  assert.equal((await list()).statusCode, 401)
  assert.equal((await list({ authorization: 'Bearer wrong' })).statusCode, 401)
  assert.equal((await list({ authorization: 'Bearer secret' })).statusCode, 200)
  await assert.rejects(connect())
  await (await connect({ authorization: 'Bearer secret' })).next('snapshot')

  const login = (token: string) => app.inject({ method: 'POST', url: '/api/login', payload: { token } })
  assert.equal((await login('wrong')).statusCode, 401)
  const cookie = String((await login('secret')).headers['set-cookie']).split(';')[0]!
  assert.ok(!cookie.includes('secret'))
  assert.equal((await list({ cookie })).statusCode, 200)
})

test('a refused WebSocket is answered and closed, not left open', { timeout: 5000 }, async () => {
  const { app } = await setup(memoryStore(), { teamToken: 'secret' })
  await app.listen({ port: 0, host: '127.0.0.1' })
  const socket = dial((app.server.address() as AddressInfo).port, '127.0.0.1')
  let answer = ''
  socket.on('data', (d) => (answer += d))
  socket.write(
    'GET /api/tracks/x/live HTTP/1.1\r\nHost: h\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n' +
      'Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n',
  )
  await once(socket, 'close')
  assert.match(answer, /^HTTP\/1.1 401 /)
  await app.close()
})

test('a page from another website cannot open the WebSocket', async () => {
  const { connect } = await setup(memoryStore())
  await assert.rejects(connect({ host: 'trackseed.local', origin: 'https://evil.example' }))
  await (await connect({ host: 'trackseed.local', origin: 'https://trackseed.local' })).next('snapshot')
})

test('a track can be renamed', async () => {
  const { app, get, id } = await setup(memoryStore())
  const rename = (name: string, track = id) => app.inject({ method: 'PATCH', url: `/api/tracks/${track}`, payload: { name } })
  assert.equal((await rename(' New name ')).statusCode, 200)
  assert.equal((await get<Track>(`/api/tracks/${id}`)).name, 'New name')
  assert.equal((await rename('  ')).statusCode, 400)
  assert.equal((await rename('x', 'nope')).statusCode, 404)
})

test('markers: default places, moved from the dashboard, but not during a session', async () => {
  for (const [name, make] of stores) {
    const { app, id, get, connect } = await setup(await make())
    const move = (markers: unknown) => app.inject({ method: 'PATCH', url: `/api/tracks/${id}`, payload: { markers } })
    const markers = async () => (await get<Track>(`/api/tracks/${id}`)).markers
    const far = { a: { x: 1, y: 2 }, b: { x: 11, y: 2 } }

    assert.deepEqual(await markers(), { a: { x: 0, y: 0 }, b: { x: 3, y: 0 } }, name)
    assert.equal((await move(far)).statusCode, 200)
    assert.deepEqual(await markers(), far)
    assert.equal((await move({ a: far.a, b: { x: 2, y: 2 } })).statusCode, 400) // too close together
    assert.equal((await move({ a: far.a })).statusCode, 400)
    assert.equal((await app.inject({ method: 'PATCH', url: `/api/tracks/${id}`, payload: {} })).statusCode, 400)
    await app.inject({ method: 'PATCH', url: `/api/tracks/${id}`, payload: { name: 'Renamed' } })
    assert.deepEqual(await markers(), far)

    const phone = await connect()
    await phone.send(start())
    assert.equal((await move({ a: far.a, b: { x: 20, y: 2 } })).statusCode, 409)
    await phone.send(finish())
    phone.socket.close()

    const upload = await app.inject({ method: 'POST', url: '/api/tracks', payload: { ...plan, markers: far } })
    assert.deepEqual((await get<Track>(`/api/tracks/${upload.json<TrackSummary>().id}`)).markers, far)
    assert.equal('markers' in (await get<TrackSummary[]>('/api/tracks'))[0]!, false)
    assert.equal((await app.inject({ method: 'POST', url: '/api/tracks', payload: { ...plan, markers: { a: far.a, b: far.a } } })).statusCode, 400)
  }
})

test('track length: a straight, a loop in any cone order, and no length for a skidpad', () => {
  const line = [40, 0, 20, 75].flatMap((x) => [{ x, y: 1.5, colour: 'blue' as const }, { x, y: -1.5, colour: 'yellow' as const }])
  assert.equal(trackLength({ type: 'acceleration', cones: line }), 75)
  // Centre line of radius 30 m: 188 m. Every 7th of 60 cones, so neighbours are far apart in the list.
  const loop = Array.from({ length: 60 }, (_, i) => ((i * 7) % 60) * (Math.PI / 30)).flatMap((a) => [
    { x: 31.5 * Math.cos(a), y: 31.5 * Math.sin(a), colour: 'blue' as const },
    { x: 28.5 * Math.cos(a), y: 28.5 * Math.sin(a), colour: 'yellow' as const },
  ])
  assert.equal(trackLength({ type: 'trackdrive', cones: loop }), 188)
  assert.equal(trackLength({ type: 'skidpad', cones: line }), undefined)
  assert.equal(trackLength({ type: 'autocross', cones: [] }), undefined)
})

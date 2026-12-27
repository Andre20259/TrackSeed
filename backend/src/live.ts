import type {
  ClientMessage, Cone, ConeConfirmed, Markers, ServerMessage, Session, SessionFinish, SessionReport, SessionStart, Track, TrackSummary,
} from '../../shared/messages.ts'
import { planned, type SavedCone, type StoredSession, type TrackStore } from './store.ts'

/** A request the server understood and turned down. Fastify uses `statusCode` for the HTTP answer. */
export class Refused extends Error {
  readonly statusCode: number
  constructor(statusCode: number, message: string) {
    super(message)
    this.statusCode = statusCode
  }
}

const notFound = (what: string, id: string) => new Refused(404, `${what} "${id}" not found`)
const round1 = (v: number) => Math.round(v * 10) / 10

function withFigures({ info, cones }: StoredSession): Session {
  const count = (state: Cone['state']) => cones.filter((c) => c.state === state).length
  const offsets = cones.flatMap((c) => c.offsetCm ?? []).sort((a, b) => a - b)
  const mid = offsets.length / 2
  return {
    ...info,
    setupMin: info.endedAt ? Math.max(0, Math.round((Date.parse(info.endedAt) - Date.parse(info.startedAt)) / 60_000)) : null,
    coneCount: cones.length,
    conesPlaced: cones.filter((c) => c.attempts).length,
    conesVerified: count('verified'),
    conesCorrected: cones.filter((c) => (c.attempts ?? 0) > 1).length,
    wrongColour: count('wrong_colour'),
    missing: count('missing'),
    medianOffsetCm: offsets.length ? round1((offsets[Math.ceil(mid) - 1]! + offsets[Math.floor(mid)]!) / 2) : null,
    maxOffsetCm: offsets.at(-1) ?? null,
  }
}

/**
 * The authoritative side of the twin: every change to a track or a session goes through here, is decided here, stored,
 * and then sent to everyone following the track.
 */
export function createLive(store: TrackStore) {
  const followers = new Map<string, Set<(m: ServerMessage) => void>>()
  const broadcast = (trackId: string, m: ServerMessage) => followers.get(trackId)?.forEach((send) => send(m))

  // One change at a time, in order of arrival, so two messages never decide from the same old state.
  // shortcut: the queue is in this process; running several servers would need row locks in PostgreSQL.
  let queue: Promise<unknown> = Promise.resolve()
  function inOrder<A extends unknown[], R>(change: (...args: A) => Promise<R>) {
    return (...args: A): Promise<R> => {
      const result = queue.then(() => change(...args))
      queue = result.catch(() => {})
      return result
    }
  }

  async function track(id: string): Promise<Track> {
    const plan = await store.get(id)
    if (!plan) throw notFound('Track', id)
    const active = await store.activeSession(id)
    return active ? { ...plan, cones: active.cones, activeSessionId: active.info.id } : plan
  }

  async function session(id: string): Promise<StoredSession> {
    const s = await store.session(id)
    if (!s) throw notFound('Session', id)
    return s
  }

  const report = async (id: string): Promise<SessionReport> => {
    const s = await session(id)
    return { ...withFigures(s), cones: s.cones }
  }

  async function sendSnapshot(trackId: string | null) {
    if (trackId && followers.has(trackId)) broadcast(trackId, { type: 'snapshot', track: await track(trackId) })
  }

  async function start(trackId: string, m: Omit<SessionStart, 'type' | 'msgId'>) {
    if (await store.session(m.sessionId)) return // resent
    const plan = await store.get(trackId)
    if (!plan) throw notFound('Track', trackId)
    if (await store.activeSession(trackId)) {
      throw new Refused(409, 'Another session is active on this track. End it in the dashboard first.')
    }
    const info = {
      id: m.sessionId, trackId, trackName: plan.name, trackType: plan.type, placer: m.placer, car: '', notes: '',
      toleranceCm: m.toleranceCm, startedAt: m.at, endedAt: null,
    }
    await store.addSession({ info, cones: plan.cones })
    await sendSnapshot(trackId)
  }

  async function confirm(m: ConeConfirmed) {
    if (await store.hasConfirmation(m.msgId)) return // resent
    const { info, cones } = await session(m.sessionId)
    // Cones confirmed offline before the session ended still count.
    if (info.endedAt && Date.parse(m.at) > Date.parse(info.endedAt)) throw new Refused(409, 'This session has ended.')
    const plan = cones.find((c) => c.id === m.coneId)
    if (!plan) throw new Refused(404, `Cone ${m.coneId} is no longer part of this track.`)
    const offsetCm = round1(Math.hypot(m.x - plan.x, m.y - plan.y) * 100)
    const wrong = m.colour !== plan.colour
    const cone: Cone = {
      ...planned(plan),
      state: wrong ? 'wrong_colour' : offsetCm <= info.toleranceCm ? 'verified' : 'placed',
      measuredX: m.x,
      measuredY: m.y,
      offsetCm,
      ...(wrong && { foundColour: m.colour }),
      source: m.source,
      ...(m.confidence != null && { confidence: m.confidence }),
      confirmedAt: m.at,
      attempts: (plan.attempts ?? 0) + 1,
    }
    await store.addConfirmation(m, cone)
    if (info.trackId && !info.endedAt) broadcast(info.trackId, { type: 'cone_upserted', trackId: info.trackId, cone })
  }

  async function finish(sessionId: string, { at, car }: Partial<Pick<SessionFinish, 'at' | 'car'>> = {}) {
    const { info, cones } = await session(sessionId)
    if (info.endedAt) {
      // Already ended (a resend, or from the dashboard): only the car is new.
      if (car) await store.patchSession(sessionId, { car })
      return
    }
    const missing = cones.filter((c) => c.state === 'planned').map((c): Cone => ({ ...c, state: 'missing' }))
    await store.putSessionCones(sessionId, missing)
    await store.patchSession(sessionId, { endedAt: at ?? new Date().toISOString(), ...(car && { car }) })
    await sendSnapshot(info.trackId)
  }

  async function saveCones(trackId: string, next: SavedCone[]): Promise<Track> {
    const before = await track(trackId)
    if (!(await store.saveCones(trackId, next))) throw notFound('Track', trackId)
    const old = new Map(before.cones.map((c) => [c.id, c]))
    // A moved, recoloured or new cone has new guidance, so it starts again as planned; the others keep their state.
    const changed = next
      .filter((c) => {
        const o = old.get(c.id)
        return !o || o.x !== c.x || o.y !== c.y || o.colour !== c.colour
      })
      .map(planned)
    const kept = new Set(next.map((c) => c.id))
    const removed = before.cones.map((c) => c.id).filter((id) => !kept.has(id))
    if (before.activeSessionId) await store.putSessionCones(before.activeSessionId, changed, removed)
    for (const cone of changed) broadcast(trackId, { type: 'cone_upserted', trackId, cone })
    for (const coneId of removed) broadcast(trackId, { type: 'cone_removed', trackId, coneId })
    return track(trackId)
  }

  return {
    track,
    report,
    async tracks(): Promise<TrackSummary[]> {
      const active = new Map((await store.sessions()).filter((s) => !s.info.endedAt).map((s) => [s.info.trackId, s.info.id]))
      return (await store.list()).map((t) => {
        const activeSessionId = active.get(t.id)
        return activeSessionId ? { ...t, activeSessionId } : t
      })
    },
    sessions: async () => (await store.sessions()).map(withFigures),
    saveCones: inOrder(saveCones),
    start: inOrder(start),
    finish: inOrder(finish),
    patchTrack: inOrder(async (trackId: string, change: { name?: string; markers?: Markers }) => {
      if (change.markers && (await store.activeSession(trackId))) {
        throw new Refused(409, 'A session is active on this track, so its markers already lie on the ground. End it before moving them.')
      }
      if (!(await store.patchTrack(trackId, change))) throw notFound('Track', trackId)
      await sendSnapshot(trackId)
      return track(trackId)
    }),
    removeTrack: inOrder(async (trackId: string) => {
      if (await store.activeSession(trackId)) throw new Refused(409, 'A session is active on this track. End it before deleting the track.')
      if (!(await store.remove(trackId))) throw notFound('Track', trackId)
    }),
    patchSession: inOrder(async (id: string, change: { car?: string; notes?: string }) => {
      await session(id)
      await store.patchSession(id, change)
      return report(id)
    }),
    removeSession: inOrder(async (id: string) => {
      if (!(await session(id)).info.endedAt) throw new Refused(409, 'This session is still active. End it before deleting it.')
      await store.removeSession(id)
    }),

    /** Sends the track now and every later change to `send`; returns the function that stops it. */
    follow: inOrder(async (trackId: string, send: (m: ServerMessage) => void) => {
      send({ type: 'snapshot', track: await track(trackId) })
      const all = followers.get(trackId) ?? new Set()
      followers.set(trackId, all.add(send))
      return () => {
        all.delete(send)
        if (!all.size && followers.get(trackId) === all) followers.delete(trackId)
      }
    }),

    /** Applies one message from the phone and says whether it was accepted. Throws only if the server itself failed. */
    receive: inOrder(async (trackId: string, m: ClientMessage): Promise<ServerMessage> => {
      try {
        if (m.type === 'session_start') await start(trackId, m)
        else if (m.type === 'cone_confirmed') await confirm(m)
        else await finish(m.sessionId, m)
        return { type: 'ack', msgId: m.msgId, ok: true }
      } catch (e) {
        if (!(e instanceof Refused)) throw e
        return { type: 'ack', msgId: m.msgId, ok: false, reason: e.message }
      }
    }),
  }
}

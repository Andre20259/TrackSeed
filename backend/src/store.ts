import {
  DEFAULT_MARKERS, type Cone, type ConeColour, type ConeConfirmed, type Markers, type SessionInfo, type Track, type TrackPlan, type TrackSummary,
} from '../../shared/messages.ts'
import { trackLength } from '../../shared/trackLength.ts'

export type SavedCone = { id: number; x: number; y: number; colour: ConeColour }

/** A session with its own copy of the cones, so its report survives later edits to the track. */
export interface StoredSession {
  info: SessionInfo
  cones: Cone[]
}

/** Where tracks are kept. The routes only see this, so tests can use either version. */
export interface TrackStore {
  list(): Promise<TrackSummary[]>
  get(id: string): Promise<Track | null>
  insert(id: string, plan: TrackPlan): Promise<TrackSummary>
  /** Makes the track's cones exactly `cones` (edited, added and removed at once); null if the track does not exist. */
  saveCones(trackId: string, cones: SavedCone[]): Promise<Track | null>
  /** Deletes the track and all its cones; false if it does not exist. */
  remove(trackId: string): Promise<boolean>
  /** false if the track does not exist. */
  patchTrack(trackId: string, change: { name?: string; markers?: Markers }): Promise<boolean>

  /** Newest first. */
  sessions(): Promise<StoredSession[]>
  session(id: string): Promise<StoredSession | null>
  /** The session being set out on this track now, if any. */
  activeSession(trackId: string): Promise<StoredSession | null>
  addSession(session: StoredSession): Promise<void>
  patchSession(id: string, change: Partial<Pick<SessionInfo, 'car' | 'notes' | 'endedAt'>>): Promise<void>
  /** Adds or replaces these cones of the session and removes the ones in `removed`. */
  putSessionCones(id: string, cones: Cone[], removed?: number[]): Promise<void>
  /** Stores one confirmation and the cone it results in, together. */
  addConfirmation(message: ConeConfirmed, cone: Cone): Promise<void>
  hasConfirmation(msgId: string): Promise<boolean>
  removeSession(id: string): Promise<boolean>
}

// A track's own cones are its plan; states belong to sessions.
export const planned = (c: SavedCone): Cone => ({ id: c.id, x: c.x, y: c.y, colour: c.colour, state: 'planned' })

/** shortcut: tracks live only while the server runs; for development without PostgreSQL and for tests. */
export function memoryStore(): TrackStore {
  const tracks = new Map<string, Track>()
  const sessions = new Map<string, StoredSession>()
  const confirmations = new Map<string, string>() // message id -> session id
  const summary = ({ cones, markers: _m, ...t }: Track): TrackSummary => ({ ...t, coneCount: cones.length })
  const setLength = (t: Track) => {
    const m = trackLength(t)
    if (m == null) delete t.lengthM
    else t.lengthM = m
  }
  return {
    async list() {
      return [...tracks.values()].reverse().map(summary)
    },
    async get(id) {
      const t = tracks.get(id)
      return t ? structuredClone(t) : null
    },
    async insert(id, plan) {
      const cones = plan.cones.map((c, i) => planned({ ...c, id: i + 1 }))
      const track: Track = {
        id, name: plan.name, type: plan.type, coneCount: cones.length, uploadedAt: new Date().toISOString(), cones,
        markers: plan.markers ?? DEFAULT_MARKERS,
      }
      setLength(track)
      tracks.set(id, track)
      return summary(track)
    },
    async saveCones(trackId, cones) {
      const t = tracks.get(trackId)
      if (!t) return null
      t.cones = [...cones].sort((a, b) => a.id - b.id).map(planned)
      t.coneCount = t.cones.length
      setLength(t)
      return structuredClone(t)
    },
    async remove(trackId) {
      for (const { info } of sessions.values()) if (info.trackId === trackId) info.trackId = null
      return tracks.delete(trackId)
    },
    async patchTrack(trackId, { name, markers }) {
      const t = tracks.get(trackId)
      if (t && name != null) t.name = name
      if (t && markers) t.markers = markers
      return !!t
    },
    async sessions() {
      return structuredClone([...sessions.values()].sort((a, b) => b.info.startedAt.localeCompare(a.info.startedAt)))
    },
    async session(id) {
      return structuredClone(sessions.get(id) ?? null)
    },
    async activeSession(trackId) {
      return structuredClone([...sessions.values()].find((s) => s.info.trackId === trackId && !s.info.endedAt) ?? null)
    },
    async addSession(session) {
      sessions.set(session.info.id, structuredClone(session))
    },
    async patchSession(id, change) {
      Object.assign(sessions.get(id)?.info ?? {}, change)
    },
    async putSessionCones(id, cones, removed = []) {
      const s = sessions.get(id)
      if (!s) return
      const ids = new Set([...removed, ...cones.map((c) => c.id)])
      s.cones = [...s.cones.filter((c) => !ids.has(c.id)), ...structuredClone(cones)].sort((a, b) => a.id - b.id)
    },
    async addConfirmation(message, cone) {
      confirmations.set(message.msgId, message.sessionId)
      await this.putSessionCones(message.sessionId, [cone])
    },
    async hasConfirmation(msgId) {
      return confirmations.has(msgId)
    },
    async removeSession(id) {
      for (const [msgId, session] of confirmations) if (session === id) confirmations.delete(msgId)
      return sessions.delete(id)
    },
  }
}

/** The one call the store needs from a database client; `pg.Pool` and PGlite (tests) both provide it. */
export type Query = <R>(text: string, params?: unknown[]) => Promise<{ rows: R[] }>

interface TrackRow {
  id: string
  name: string
  type: TrackSummary['type']
  cone_count: number
  length_m: number | null
  markers: Markers | null
  uploaded_at: Date
}

type SessionRow = Omit<SessionInfo, 'startedAt' | 'endedAt'> & { startedAt: Date; endedAt: Date | null }
type SessionConeRow = { [K in keyof Cone]: Cone[K] | null } & { sessionId: string }

const SESSION_COLUMNS = `id, track_id as "trackId", track_name as "trackName", track_type as "trackType", placer, car, notes,
  tolerance_cm as "toleranceCm", started_at as "startedAt", ended_at as "endedAt"`
// The same names as in Cone, so cones go to and from PostgreSQL as JSON without renaming fields one by one.
const CONE_COLUMNS = `id, x, y, colour, state, "measuredX", "measuredY", "offsetCm", "foundColour", source, confidence, "confirmedAt", attempts`
const CONE_RECORD = `id int, x float8, y float8, colour text, state text, "measuredX" float8, "measuredY" float8, "offsetCm" float8,
  "foundColour" text, source text, confidence float8, "confirmedAt" text, attempts int`

const UPSERT_SESSION_CONES = `insert into session_cones (session_id, ${CONE_COLUMNS}) select $1, r.*`
const REPLACE_SESSION_CONE = `on conflict (session_id, id) do update set ${CONE_COLUMNS.split(',')
  .map((c) => c.trim())
  .filter((c) => c !== 'id')
  .map((c) => `${c} = excluded.${c}`)
  .join(', ')}`

const toSession = (r: SessionRow): SessionInfo => ({
  ...r,
  startedAt: r.startedAt.toISOString(),
  endedAt: r.endedAt?.toISOString() ?? null,
})
/** Absent fields come back from PostgreSQL as null: drop them, so a cone looks the same as when it was stored. */
const toCone = ({ sessionId: _s, ...r }: SessionConeRow) =>
  Object.fromEntries(Object.entries(r).filter(([, v]) => v !== null)) as unknown as Cone

const toSummary = (r: TrackRow): TrackSummary => ({
  id: r.id,
  name: r.name,
  type: r.type,
  coneCount: r.cone_count,
  ...(r.length_m != null && { lengthM: r.length_m }),
  uploadedAt: r.uploaded_at.toISOString(),
})

export async function pgStore(query: Query): Promise<TrackStore> {
  // shortcut: tables created on start-up; move to a migration tool when the schema first changes with real data in it.
  await query(`
    create table if not exists tracks (
      id text primary key,
      name text not null,
      type text not null,
      uploaded_at timestamptz not null default now()
    )`)
  await query(`
    create table if not exists cones (
      track_id text not null references tracks (id) on delete cascade,
      id integer not null,
      x double precision not null,
      y double precision not null,
      colour text not null,
      primary key (track_id, id)
    )`)
  // Databases from the first version kept cones as a jsonb column on tracks: move them to the cones table.
  await query(`
    do $$ begin
      if exists (select 1 from information_schema.columns where table_name = 'tracks' and column_name = 'cones') then
        insert into cones (track_id, id, x, y, colour)
        select t.id, r.ord, r.x, r.y, r.colour
        from tracks t,
          rows from (jsonb_to_recordset(t.cones) as (x float8, y float8, colour text)) with ordinality as r (x, y, colour, ord)
        on conflict do nothing;
        alter table tracks drop column cones;
      end if;
    end $$`)

  await query(`alter table tracks add column if not exists length_m double precision`)
  await query(`alter table tracks add column if not exists markers jsonb`) // null: the default places
  await query(`
    create table if not exists sessions (
      id text primary key,
      track_id text references tracks (id) on delete set null,
      track_name text not null,
      track_type text not null,
      placer text not null,
      car text not null default '',
      notes text not null default '',
      tolerance_cm double precision not null,
      started_at timestamptz not null,
      ended_at timestamptz
    )`)
  await query(`create unique index if not exists one_active_session on sessions (track_id) where ended_at is null`)
  await query(`
    create table if not exists session_cones (
      session_id text not null references sessions (id) on delete cascade,
      id integer not null,
      x double precision not null,
      y double precision not null,
      colour text not null,
      state text not null,
      "measuredX" double precision,
      "measuredY" double precision,
      "offsetCm" double precision,
      "foundColour" text,
      source text,
      confidence double precision,
      "confirmedAt" text,
      attempts integer,
      primary key (session_id, id)
    )`)
  // Every confirmation as received: recognises resent ones, and keeps the raw measurements for the validation.
  await query(`
    create table if not exists confirmations (
      msg_id text primary key,
      session_id text not null references sessions (id) on delete cascade,
      cone_id integer not null,
      message jsonb not null,
      received_at timestamptz not null default now()
    )`)

  const setLength = async (id: string, track: Pick<TrackPlan, 'type' | 'cones'>) => {
    await query(`update tracks set length_m = $2 where id = $1`, [id, trackLength(track) ?? null])
  }

  const summaries = `
    select t.id, t.name, t.type, t.uploaded_at, t.length_m, t.markers, count(c.id)::int as cone_count
    from tracks t left join cones c on c.track_id = t.id`
  const cone = 'id, x, y, colour'

  const store: TrackStore = {
    async list() {
      const { rows } = await query<TrackRow>(`${summaries} group by t.id order by t.uploaded_at desc`)
      return rows.map(toSummary)
    },

    async get(id) {
      const { rows } = await query<TrackRow>(`${summaries} where t.id = $1 group by t.id`, [id])
      if (!rows[0]) return null
      const cones = await query<Cone>(`select ${cone} from cones where track_id = $1 order by id`, [id])
      return { ...toSummary(rows[0]), cones: cones.rows.map(planned), markers: rows[0].markers ?? DEFAULT_MARKERS }
    },

    async insert(id, plan) {
      // One statement, so a track is never stored without its cones.
      const numbered = plan.cones.map((c, i) => ({ ...c, id: i + 1 }))
      const { rows } = await query<TrackRow>(
        `with t as (
           insert into tracks (id, name, type, markers) values ($1, $2, $3, $6::jsonb) returning id, name, type, uploaded_at, length_m
         ), c as (
           insert into cones (track_id, id, x, y, colour)
           select t.id, r.id, r.x, r.y, r.colour
           from t, jsonb_to_recordset($4::jsonb) as r(id int, x float8, y float8, colour text)
         )
         select t.*, $5::int as cone_count from t`,
        [id, plan.name, plan.type, JSON.stringify(numbered), numbered.length, plan.markers ? JSON.stringify(plan.markers) : null],
      )
      await setLength(id, plan)
      const lengthM = trackLength(plan)
      return { ...toSummary(rows[0]!), ...(lengthM != null && { lengthM }) }
    },

    async saveCones(trackId, cones) {
      // One statement, so a save is applied completely or not at all. No row comes back if the track does not exist.
      const { rows } = await query(
        `with t as (
           select id from tracks where id = $1
         ), incoming as (
           select r.* from t, jsonb_to_recordset($2::jsonb) as r(id int, x float8, y float8, colour text)
         ), removed as (
           delete from cones c using t
           where c.track_id = t.id and not exists (select 1 from incoming i where i.id = c.id)
         ), kept as (
           insert into cones (track_id, id, x, y, colour)
           select t.id, i.id, i.x, i.y, i.colour from t, incoming i
           on conflict (track_id, id) do update set x = excluded.x, y = excluded.y, colour = excluded.colour
         )
         select id from t`,
        [trackId, JSON.stringify(cones)],
      )
      const track = rows.length ? await store.get(trackId) : null
      if (!track) return null
      await setLength(trackId, track)
      return store.get(trackId)
    },

    async remove(trackId) {
      // The cones go with it: cones.track_id is "on delete cascade".
      const { rows } = await query(`delete from tracks where id = $1 returning id`, [trackId])
      return rows.length > 0
    },

    async patchTrack(trackId, { name, markers }) {
      const { rows } = await query(
        `update tracks set name = coalesce($2, name), markers = coalesce($3::jsonb, markers) where id = $1 returning id`,
        [trackId, name ?? null, markers ? JSON.stringify(markers) : null],
      )
      return rows.length > 0
    },

    // shortcut: reads every cone of every session for the list's figures; compute them in SQL past a few hundred sessions.
    sessions: () => readSessions('true', []),
    session: async (id) => (await readSessions('id = $1', [id]))[0] ?? null,
    activeSession: async (trackId) => (await readSessions('track_id = $1 and ended_at is null', [trackId]))[0] ?? null,

    async addSession({ info, cones }) {
      await query(
        `with s as (
           insert into sessions (id, track_id, track_name, track_type, placer, car, notes, tolerance_cm, started_at, ended_at)
           values ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) returning id
         )
         insert into session_cones (session_id, ${CONE_COLUMNS})
         select s.id, r.* from s, jsonb_to_recordset($11::jsonb) as r(${CONE_RECORD})`,
        [info.id, info.trackId, info.trackName, info.trackType, info.placer, info.car, info.notes, info.toleranceCm,
          info.startedAt, info.endedAt, JSON.stringify(cones)],
      )
    },

    async patchSession(id, { car, notes, endedAt }) {
      await query(
        `update sessions set car = coalesce($2, car), notes = coalesce($3, notes), ended_at = coalesce($4, ended_at) where id = $1`,
        [id, car ?? null, notes ?? null, endedAt ?? null],
      )
    },

    async putSessionCones(id, cones, removed = []) {
      await query(
        `with gone as (
           delete from session_cones where session_id = $1 and id = any ($3::int[])
         )
         ${UPSERT_SESSION_CONES} from jsonb_to_recordset($2::jsonb) as r(${CONE_RECORD}) ${REPLACE_SESSION_CONE}`,
        [id, JSON.stringify(cones), removed],
      )
    },

    async addConfirmation(message, cone) {
      await query(
        `with m as (
           insert into confirmations (msg_id, session_id, cone_id, message) values ($3, $1, $4, $5::jsonb)
         )
         ${UPSERT_SESSION_CONES} from jsonb_to_recordset($2::jsonb) as r(${CONE_RECORD}) ${REPLACE_SESSION_CONE}`,
        [message.sessionId, JSON.stringify([cone]), message.msgId, message.coneId, JSON.stringify(message)],
      )
    },

    async hasConfirmation(msgId) {
      return (await query(`select 1 from confirmations where msg_id = $1`, [msgId])).rows.length > 0
    },

    async removeSession(id) {
      return (await query(`delete from sessions where id = $1 returning id`, [id])).rows.length > 0
    },
  }

  async function readSessions(where: string, params: unknown[]): Promise<StoredSession[]> {
    const { rows } = await query<SessionRow>(`select ${SESSION_COLUMNS} from sessions where ${where} order by started_at desc`, params)
    if (!rows.length) return []
    const cones = await query<SessionConeRow>(
      `select session_id as "sessionId", ${CONE_COLUMNS} from session_cones where session_id = any ($1::text[]) order by id`,
      [rows.map((r) => r.id)],
    )
    const bySession = Map.groupBy(cones.rows, (c) => c.sessionId)
    return rows.map((r) => ({ info: toSession(r), cones: (bySession.get(r.id) ?? []).map(toCone) }))
  }

  // Tracks stored before lengths existed.
  for (const { id, type } of (await query<TrackRow>(`select id, type from tracks where length_m is null and type <> 'skidpad'`)).rows) {
    const track = await store.get(id)
    if (track) await setLength(id, { type, cones: track.cones })
  }
  return store
}

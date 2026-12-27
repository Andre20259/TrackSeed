import { ref } from 'vue'
import type { ConeColour, Markers, ServerMessage, Session, SessionReport, Track, TrackPlan, TrackSummary } from '@shared/messages'

// Everything comes from the backend; Vite forwards /api to it in development.
const UNREACHABLE = 'Cannot reach the backend. Is it running (npm run dev in TrackSeed/backend)?'

/** The server wants the team token: App.vue then asks for it. */
export const needsToken = ref(false)

async function backend<T>(path: string, init?: RequestInit): Promise<T> {
  let res: Response
  try {
    res = await fetch(`/api${path}`, init)
  } catch {
    throw new Error(UNREACHABLE)
  }
  const body = await res.json().catch(() => null)
  // The dev proxy answers 502–504 itself when the backend is down.
  if (!body && res.status >= 502 && res.status <= 504) throw new Error(UNREACHABLE)
  if (res.status === 401 && path !== '/login') needsToken.value = true
  if (!res.ok) throw new Error(body?.message ?? `The server answered ${res.status} ${res.statusText}`)
  return body as T
}

export const listTracks = () => backend<TrackSummary[]>('/tracks')

export const getTrack = (id: string) => backend<Track>(`/tracks/${encodeURIComponent(id)}`)

export const uploadTrack = (plan: TrackPlan) => backend<TrackSummary>('/tracks', json('POST', plan))

/** Deletes the track and all its cones. */
export const deleteTrack = (id: string) => backend<null>(`/tracks/${encodeURIComponent(id)}`, { method: 'DELETE' })

/** The server answers with a cookie, which the browser then sends with every request and WebSocket. */
export const login = (token: string) => backend<null>('/login', json('POST', { token }))

export const renameTrack = (id: string, name: string) =>
  backend<Track>(`/tracks/${encodeURIComponent(id)}`, json('PATCH', { name }))

export const saveMarkers = (id: string, markers: Markers) =>
  backend<Track>(`/tracks/${encodeURIComponent(id)}`, json('PATCH', { markers }))

/**
 * Follows a track live; returns the function that stops. Reconnects by itself: the server starts every
 * connection with a snapshot, so nothing that happened meanwhile is missed.
 */
export function connectTrack(
  trackId: string,
  onMessage: (m: ServerMessage) => void,
  onConnected: (connected: boolean) => void,
  onGone: () => void,
): () => void {
  const url = `${location.origin.replace(/^http/, 'ws')}/api/tracks/${encodeURIComponent(trackId)}/live`
  let socket: WebSocket
  let retry: ReturnType<typeof setTimeout>
  let wait = 500
  function open() {
    socket = new WebSocket(url)
    socket.onopen = () => {
      wait = 500
      onConnected(true)
    }
    socket.onmessage = (e) => onMessage(JSON.parse(e.data))
    socket.onclose = (e) => {
      onConnected(false)
      if (e.code === 4404) return onGone() // the track does not exist (any more): trying again cannot help
      retry = setTimeout(open, wait)
      wait = Math.min(wait * 2, 10_000)
    }
  }
  open()
  return () => {
    clearTimeout(retry)
    socket.onclose = socket.onmessage = socket.onopen = null
    socket.close()
  }
}

const json = (method: string, body: unknown): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
})
const conesOf = (trackId: string) => `/tracks/${encodeURIComponent(trackId)}/cones`

/** Saves an edited track in one request: the backend makes its cones exactly these. */
export const saveCones = (trackId: string, cones: { id: number; x: number; y: number; colour: ConeColour }[]) =>
  backend<Track>(conesOf(trackId), json('PUT', cones))

export const listSessions = () => backend<Session[]>('/sessions')

const sessionPath = (id: string) => `/sessions/${encodeURIComponent(id)}`
export const getSession = (id: string) => backend<SessionReport>(sessionPath(id))
export const finishSession = (id: string) => backend<SessionReport>(`${sessionPath(id)}/finish`, { method: 'POST' })
export const saveNotes = (id: string, notes: string) => backend<SessionReport>(sessionPath(id), json('PATCH', { notes }))

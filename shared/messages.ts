// Types shared by the dashboard and the backend (and mirrored by the Android app).
// Positions are in metres in the track's local frame: x east, y north. Marker A is at the origin unless `markers` says otherwise.

// 'orange' is the small orange cone; 'big_orange' the large one used at start, finish and timing lines.
export type ConeColour = 'blue' | 'yellow' | 'orange' | 'big_orange'

/**
 * planned: not put down yet. After a confirmation the server decides: verified (right colour, within tolerance),
 * placed (right colour, outside tolerance: move it) or wrong_colour. missing: never confirmed when the session ended.
 */
export type ConeState = 'planned' | 'placed' | 'verified' | 'wrong_colour' | 'missing'

/** Who said what cone is there: the placer, or (later) the on-device model. */
export type CheckSource = 'manual' | 'model'

export type TrackType = 'skidpad' | 'acceleration' | 'autocross' | 'trackdrive'

export interface Cone {
  id: number
  x: number
  y: number
  colour: ConeColour
  state: ConeState
  /** Where the phone measured the cone, in the track's frame, and the distance from the plan (set by the server). */
  measuredX?: number
  measuredY?: number
  offsetCm?: number
  /** Colour found, when it differs from `colour`. */
  foundColour?: ConeColour
  source?: CheckSource
  /** 0–1, only from a model. */
  confidence?: number
  /** When the placer confirmed it (phone clock). */
  confirmedAt?: string
  /** Confirmations so far; more than one means the cone was corrected. */
  attempts?: number
}

/** Where the printed markers A and B lie, in the track's frame. The phone finds the track from them. */
export interface Markers {
  a: { x: number; y: number }
  b: { x: number; y: number }
}

export const DEFAULT_MARKERS: Markers = { a: { x: 0, y: 0 }, b: { x: 3, y: 0 } }

export const markerDistance = ({ a, b }: Markers) => Math.hypot(b.x - a.x, b.y - a.y)

/** Closer together, the few centimetres of error in each marker would turn the whole track. */
export const MIN_MARKER_DISTANCE_M = 2

/** The open track format teams upload (track.schema.json describes the same shape). */
export interface TrackPlan {
  name: string
  type: TrackType
  cones: { x: number; y: number; colour: ConeColour }[]
  /** DEFAULT_MARKERS when absent. */
  markers?: Markers
}

export interface TrackSummary {
  id: string
  name: string
  type: TrackType
  coneCount: number
  /** Estimated from the cones (trackLength.ts); absent when it cannot be, e.g. a skidpad. */
  lengthM?: number
  uploadedAt: string
  /** Set while a placer is setting this track out. */
  activeSessionId?: string
}

export interface Track extends TrackSummary {
  cones: Cone[]
  /** Can't change while a session is active: the printed markers already lie on the ground. */
  markers: Markers
}

/** One setting-out of a track by one placer. At most one session per track is active. */
export interface SessionInfo {
  /** Made by the phone, so a session can start without a connection. */
  id: string
  /** null once the track has been deleted; the report keeps its own copy of the cones. */
  trackId: string | null
  trackName: string
  trackType: TrackType
  placer: string
  car: string
  notes: string
  toleranceCm: number
  startedAt: string
  /** null while the session is active. */
  endedAt: string | null
}

export interface Session extends SessionInfo {
  setupMin: number | null
  coneCount: number
  /** Cones confirmed at least once. */
  conesPlaced: number
  conesVerified: number
  conesCorrected: number
  wrongColour: number
  missing: number
  /** Over the confirmed cones, as measured by the phone's AR (not by tape). null before the first one. */
  medianOffsetCm: number | null
  maxOffsetCm: number | null
}

export interface SessionReport extends Session {
  cones: Cone[]
}

/** Default tolerance: requirement R1 of the paper. */
export const DEFAULT_TOLERANCE_CM = 25

// --- WebSocket: /api/tracks/:id/live. A track has at most one active session, so this is also the session's channel.

/** Server → dashboard / phone. The server is the only writer of the twin. */
export type ServerMessage =
  /** Sent on connecting and when a session starts or ends. */
  | { type: 'snapshot'; track: Track }
  | { type: 'cone_upserted'; trackId: string; cone: Cone }
  | { type: 'cone_removed'; trackId: string; coneId: number }
  /**
   * Answer to one client message. A refused message is dropped by the phone, except `session_start`, which it keeps
   * and sends again later (another session may have to end first).
   */
  | { type: 'ack'; msgId: string; ok: true }
  | { type: 'ack'; msgId: string; ok: false; reason: string }

/**
 * Phone → server. `msgId` names the message in its `ack` and lets the server ignore one resent from the offline
 * queue. `at` is when it happened on the phone (ISO 8601), which may be long before it arrives.
 */
export type ClientMessage = SessionStart | ConeConfirmed | SessionFinish

export interface SessionStart {
  type: 'session_start'
  msgId: string
  at: string
  sessionId: string
  placer: string
  toleranceCm: number
}

export interface ConeConfirmed {
  type: 'cone_confirmed'
  msgId: string
  at: string
  sessionId: string
  coneId: number
  /** Colour of the cone that is really there. */
  colour: ConeColour
  /** Measured position in the track's frame, metres. */
  x: number
  y: number
  source: CheckSource
  confidence?: number
}

export interface SessionFinish {
  type: 'session_finish'
  msgId: string
  at: string
  sessionId: string
  car: string
}

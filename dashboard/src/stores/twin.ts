import { computed, ref, toRaw } from 'vue'
import { defineStore } from 'pinia'
import type { Cone, ConeColour, ConeState, Markers, ServerMessage, Track } from '@shared/messages'
import * as api from '@/api'

const edited = (a: Cone, b: Cone) => a.x !== b.x || a.y !== b.y || a.colour !== b.colour
/** How many of the two markers differ. */
const markersMoved = (a?: Markers, b?: Markers) =>
  a && b ? (['a', 'b'] as const).filter((m) => a[m].x !== b[m].x || a[m].y !== b[m].y).length : 0

/**
 * The open track's digital twin. `track` is what the map shows: the saved track plus any edits not
 * saved yet. Edits stay local until `save()` sends them all at once; `revert()` drops them.
 */
export const useTwinStore = defineStore('twin', () => {
  const track = ref<Track | null>(null)
  const saved = ref<Track | null>(null)
  const selectedId = ref<number | null>(null)
  const lastUpdate = ref<Date | null>(null)
  const error = ref<string | null>(null)
  const saving = ref(false)
  const connected = ref(false)
  /** Delay from the placer's tap to this page, per live confirmation, in ms (H3 of the paper: median ≤ 1 s). */
  const delays = ref<number[]>([])
  let disconnect: (() => void) | null = null

  function show(t: Track) {
    // toRaw: structuredClone cannot copy Vue's reactive proxies (revert passes the saved track).
    const plain = toRaw(t)
    track.value = structuredClone(plain)
    saved.value = structuredClone(plain)
    if (!t.cones.some((c) => c.id === selectedId.value)) selectedId.value = null
  }

  /** Takes a new saved version and puts the edits not saved yet on top of it. */
  function rebase(next: Track) {
    const before = new Map((saved.value?.cones ?? []).map((c) => [c.id, c]))
    const draft = new Map((track.value?.cones ?? []).map((c) => [c.id, c]))
    const cones = next.cones.flatMap((c) => {
      const was = before.get(c.id)
      const mine = draft.get(c.id)
      if (was && !mine) return [] // removed here
      return was && mine && edited(was, mine) ? [mine] : [c]
    })
    // Cones added here; someone else may have saved a new cone with the same id meanwhile.
    let free = Math.max(0, ...next.cones.map((c) => c.id), ...draft.keys())
    const taken = new Set(next.cones.map((c) => c.id))
    for (const c of draft.values()) {
      if (!before.has(c.id)) cones.push(taken.has(c.id) ? { ...c, id: ++free } : c)
    }
    const plain = structuredClone(toRaw(next))
    // A session fixes the markers, so a move not saved before it started is dropped.
    const moved = !next.activeSessionId && markersMoved(saved.value?.markers, track.value?.markers)
    const markers = structuredClone(toRaw(moved ? track.value!.markers : plain.markers))
    track.value = { ...plain, markers, cones: structuredClone(cones.map((c) => toRaw(c))), coneCount: cones.length }
    saved.value = plain
    if (!cones.some((c) => c.id === selectedId.value)) selectedId.value = null
  }

  function apply(msg: ServerMessage) {
    if (msg.type === 'ack') return
    lastUpdate.value = new Date()
    if (msg.type === 'snapshot') return rebase(msg.track)
    const now = saved.value
    if (!now || now.id !== msg.trackId) return
    const id = msg.type === 'cone_upserted' ? msg.cone.id : msg.coneId
    const cones = now.cones.filter((c) => c.id !== id)
    if (msg.type === 'cone_upserted') {
      cones.push(msg.cone)
      cones.sort((a, b) => a.id - b.id)
      if (msg.cone.confirmedAt) delays.value.push(Date.now() - Date.parse(msg.cone.confirmedAt))
    }
    rebase({ ...toRaw(now), cones: cones.map((c) => toRaw(c)), coneCount: cones.length })
  }

  let opening = 0
  async function open(trackId: string) {
    close()
    error.value = null
    const ticket = ++opening
    try {
      const t = await api.getTrack(trackId)
      if (ticket !== opening) return // another track was opened meanwhile
      show(t)
      lastUpdate.value = new Date()
      disconnect = api.connectTrack(trackId, apply, (on) => (connected.value = on), () => {
        if (ticket === opening) error.value = 'This track no longer exists on the server.'
      })
    } catch (e) {
      if (ticket === opening) error.value = e instanceof Error ? e.message : String(e)
    }
  }

  function close() {
    opening++
    disconnect?.()
    disconnect = null
    track.value = null
    saved.value = null
    selectedId.value = null
    lastUpdate.value = null
    connected.value = false
    delays.value = []
  }

  const live = computed(() => track.value?.activeSessionId != null)
  const selected = computed(() => track.value?.cones.find((c) => c.id === selectedId.value) ?? null)

  const counts = computed(() => {
    const n: Record<ConeState, number> = { planned: 0, placed: 0, verified: 0, wrong_colour: 0, missing: 0 }
    for (const c of track.value?.cones ?? []) n[c.state]++
    return n
  })
  const total = computed(() => track.value?.cones.length ?? 0)
  const done = computed(() => counts.value.placed + counts.value.verified + counts.value.wrong_colour)
  const alerts = computed(() =>
    (track.value?.cones ?? []).filter((c) => ['wrong_colour', 'missing', 'placed'].includes(c.state)),
  )

  /** Cones added, removed, moved or recoloured, and markers moved, since the last save. */
  const changes = computed(() => {
    const before = new Map((saved.value?.cones ?? []).map((c) => [c.id, c]))
    const now = track.value?.cones ?? []
    let n = [...before.keys()].filter((id) => !now.some((c) => c.id === id)).length
    for (const c of now) {
      const b = before.get(c.id)
      if (!b || edited(b, c)) n++
    }
    return n + markersMoved(saved.value?.markers, track.value?.markers)
  })

  // An edited cone gets new guidance, so it goes back to planned.
  function edit(coneId: number, change: Partial<Pick<Cone, 'x' | 'y' | 'colour'>>) {
    const cones = track.value?.cones
    const i = cones?.findIndex((c) => c.id === coneId) ?? -1
    if (!cones || i < 0) return
    const { id, x, y, colour } = cones[i]!
    cones[i] = { id, x, y, colour, ...change, state: 'planned' }
  }

  function addCone(x: number, y: number, colour: ConeColour) {
    if (!track.value) return
    // Above every id ever saved too, so a new cone never takes the id of one removed in this edit.
    const ids = [...track.value.cones, ...(saved.value?.cones ?? [])].map((c) => c.id)
    const id = Math.max(0, ...ids) + 1
    track.value.cones.push({ id, x, y, colour, state: 'planned' })
    selectedId.value = id
  }

  function removeCone(coneId: number) {
    if (!track.value) return
    track.value.cones = track.value.cones.filter((c) => c.id !== coneId)
    if (selectedId.value === coneId) selectedId.value = null
  }

  function moveMarker(marker: keyof Markers, x: number, y: number) {
    if (track.value) track.value.markers[marker] = { x, y }
  }

  async function save() {
    const t = track.value
    if (!t || saving.value) return
    saving.value = true
    error.value = null
    try {
      // First, because the server may refuse them; the cones' edits then stay here.
      if (markersMoved(saved.value?.markers, t.markers)) {
        const moved = await api.saveMarkers(t.id, t.markers)
        if (track.value?.id !== moved.id) return
        rebase(moved)
      }
      const cones = track.value?.cones ?? []
      const sent = await api.saveCones(t.id, cones.map(({ id, x, y, colour }) => ({ id, x, y, colour })))
      if (track.value?.id === sent.id) show(sent)
    } catch (e) {
      error.value = e instanceof Error ? e.message : String(e)
    } finally {
      saving.value = false
    }
  }

  function revert() {
    if (saved.value) show(saved.value)
  }

  const medianDelayMs = computed(() => {
    const d = [...delays.value].sort((a, b) => a - b)
    return d.length ? Math.round(d[Math.floor((d.length - 1) / 2)]!) : null
  })

  async function endSession() {
    const id = track.value?.activeSessionId
    if (!id) return
    try {
      await api.finishSession(id) // the server then sends a snapshot without the session
    } catch (e) {
      error.value = e instanceof Error ? e.message : String(e)
    }
  }

  async function rename(name: string) {
    if (track.value) rebase(await api.renameTrack(track.value.id, name))
  }

  return {
    track, selectedId, selected, lastUpdate, error, saving, live, connected, delays, medianDelayMs, endSession, rename, counts, total, done, alerts, changes,
    apply, open, close, save, revert, addCone, removeCone, moveMarker,
    moveCone: (coneId: number, x: number, y: number) => edit(coneId, { x, y }),
    setColour: (coneId: number, colour: ConeColour) => edit(coneId, { colour }),
  }
})

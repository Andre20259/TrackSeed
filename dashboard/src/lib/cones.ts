import type { Cone, ConeColour, ConeState, TrackType } from '@shared/messages'

export const CONE_HEX: Record<ConeColour, string> = {
  blue: '#2563EB',
  yellow: '#EAB308',
  orange: '#F97316',
  big_orange: '#F97316',
}

export const CONE_COLOURS: ConeColour[] = ['blue', 'yellow', 'orange', 'big_orange']

export const COLOUR_LABEL: Record<ConeColour, string> = {
  blue: 'Blue',
  yellow: 'Yellow',
  orange: 'Small orange',
  big_orange: 'Big orange',
}

/** Size on the map relative to a blue or yellow cone: big orange cones are drawn larger. */
export const CONE_SCALE: Record<ConeColour, number> = { blue: 1, yellow: 1, orange: 1, big_orange: 1.6 }

export const STATE_LABEL: Record<ConeState, string> = {
  planned: 'Planned',
  placed: 'Out of tolerance',
  verified: 'Verified',
  wrong_colour: 'Wrong colour',
  missing: 'Missing',
}

export const TRACK_TYPE_LABEL: Record<TrackType, string> = {
  skidpad: 'Skidpad',
  acceleration: 'Acceleration',
  autocross: 'Autocross',
  trackdrive: 'Trackdrive',
}

export const TRACK_TYPES = Object.keys(TRACK_TYPE_LABEL) as TrackType[]

export const formatLength = (m?: number) =>
  m == null ? '—' : m >= 1000 ? `≈ ${(m / 1000).toFixed(1)} km` : `≈ ${m} m`

export const formatDate = (iso: string) =>
  new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })

/** What is wrong with a cone, for the alerts list. */
export const coneProblem = (c: Cone) =>
  c.state === 'wrong_colour'
    ? `${COLOUR_LABEL[c.foundColour ?? c.colour]} found, ${COLOUR_LABEL[c.colour].toLowerCase()} expected`
    : c.state === 'placed'
      ? `${c.offsetCm} cm from its planned position`
      : 'Never confirmed by the placer'

export function downloadFile(name: string, type: string, text: string) {
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob([text], { type }))
  a.download = name
  a.click()
  URL.revokeObjectURL(a.href)
}

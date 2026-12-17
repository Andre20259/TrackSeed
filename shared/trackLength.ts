import type { TrackPlan } from './messages.ts'

/**
 * Estimated track length in metres: the mean length of the blue and the yellow boundary, which is close to the
 * centre line. Cones come in no particular order, so each boundary is joined by its shortest spanning tree.
 * shortcut: where two stretches run closer together than the cone spacing the estimate is low; use an ordered
 * centre line if the length is ever used for more than display. A skidpad's crossing circles give no length.
 */
export function trackLength({ type, cones }: Pick<TrackPlan, 'type' | 'cones'>): number | undefined {
  if (type === 'skidpad') return undefined
  const closed = type === 'trackdrive'
  const sides = (['blue', 'yellow'] as const)
    .map((colour) => boundary(cones.filter((c) => c.colour === colour), closed))
    .filter((m) => m > 0)
  return sides.length ? Math.round(sides.reduce((a, b) => a + b, 0) / sides.length) : undefined
}

function boundary(points: { x: number; y: number }[], closed: boolean): number {
  // Prim's algorithm: grow the tree from the first cone, always adding the nearest one outside it.
  const gap = points.map(() => Infinity)
  const left = new Set(points.keys())
  let last = 0
  let total = 0
  let longest = 0
  left.delete(0)
  while (left.size) {
    let next = -1
    for (const i of left) {
      gap[i] = Math.min(gap[i]!, Math.hypot(points[i]!.x - points[last]!.x, points[i]!.y - points[last]!.y))
      if (next < 0 || gap[i]! < gap[next]!) next = i
    }
    total += gap[next]!
    longest = Math.max(longest, gap[next]!)
    left.delete(next)
    last = next
  }
  // The tree leaves one gap of a loop open; it is about as long as the longest one it did join.
  return closed ? total + longest : total
}

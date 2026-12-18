import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import type { Cone } from '@shared/messages'
import TwinMap from '@/components/TwinMap.vue'

const cones: Cone[] = [
  { id: 1, x: 0, y: 0, colour: 'blue', state: 'planned' },
  { id: 2, x: 100, y: 50, colour: 'yellow', state: 'planned' },
]
const viewBox = (w: ReturnType<typeof mount>) => w.get('svg.map-svg').attributes('viewBox')!.split(' ').map(Number)

describe('TwinMap zoom', () => {
  it('zooms in about the middle and back to the whole track', async () => {
    const w = mount(TwinMap, { props: { cones }, global: { plugins: [createVuetify({ components })] } })
    const [x, y, width, height] = viewBox(w)
    await w.get('[aria-label="Zoom in"]').trigger('click')
    const [x2, y2, w2, h2] = viewBox(w)
    expect(w2).toBeCloseTo(width! / 1.5)
    expect(x2! + w2! / 2).toBeCloseTo(x! + width! / 2) // same middle
    expect(y2! + h2! / 2).toBeCloseTo(y! + height! / 2)
    await w.get('[aria-label="Show the whole track"]').trigger('click')
    expect(viewBox(w)).toEqual([x, y, width, height])
  })
})

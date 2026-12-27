<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { markerDistance, MIN_MARKER_DISTANCE_M, type ConeColour, type Markers, type TrackPlan } from '@shared/messages'
import TwinMap from '@/components/TwinMap.vue'
import { useTwinStore } from '@/stores/twin'
import {
  COLOUR_LABEL, coneProblem, CONE_COLOURS, CONE_HEX, CONE_SCALE, downloadFile, formatDate, formatLength, STATE_LABEL, TRACK_TYPE_LABEL,
} from '@/lib/cones'

const props = defineProps<{ id: string }>()
const twin = useTwinStore()

const editing = ref(false)
const adding = ref(false)
const newColour = ref<ConeColour>('blue')

// Ticks once a second so "updated Xs ago" stays current.
const now = ref(Date.now())
const clock = setInterval(() => (now.value = Date.now()), 1000)
onBeforeUnmount(() => {
  clearInterval(clock)
  twin.close()
})

watch(() => props.id, (id) => twin.open(id), { immediate: true })

// Unsaved edits are only in this page: ask before leaving it, or closing or reloading the tab.
const mayLeave = () =>
  !twin.changes || window.confirm(`Leave without saving? ${twin.changes} unsaved change(s) will be lost.`)
onBeforeRouteLeave(mayLeave)
onBeforeRouteUpdate(mayLeave)
const warnOnUnload = (e: BeforeUnloadEvent) => {
  if (twin.changes) e.preventDefault()
}
window.addEventListener('beforeunload', warnOnUnload)
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnOnUnload))
watch(editing, (on) => {
  if (!on) adding.value = false
})

const ago = computed(() => {
  if (!twin.lastUpdate) return ''
  const s = Math.max(0, Math.round((now.value - twin.lastUpdate.getTime()) / 1000))
  return s < 2 ? 'just now' : s < 60 ? `${s} s ago` : `${Math.round(s / 60)} min ago`
})
const progress = computed(() => (twin.total ? Math.round((100 * twin.done) / twin.total) : 0))

const legend = [
  { state: 'planned', label: 'Planned' },
  { state: 'placed', label: 'Placed, out of tolerance' },
  { state: 'verified', label: 'Verified' },
  { state: 'wrong_colour', label: 'Wrong colour' },
  { state: 'missing', label: 'Missing' },
] as const

const naming = ref(false)
const newName = ref('')
const nameError = ref<string | null>(null)
function askName() {
  newName.value = twin.track?.name ?? ''
  nameError.value = null
  naming.value = true
}
async function saveName() {
  try {
    await twin.rename(newName.value.trim())
    naming.value = false
  } catch (e) {
    nameError.value = e instanceof Error ? e.message : String(e)
  }
}

const ending = ref(false)
async function endSession() {
  await twin.endSession()
  ending.value = false
}

/** The open track format: the same file can be uploaded again here or in another team's TrackSeed. */
function downloadJson() {
  const t = twin.track
  if (!t) return
  const plan: TrackPlan = { name: t.name, type: t.type, cones: t.cones.map(({ x, y, colour }) => ({ x, y, colour })), markers: t.markers }
  downloadFile(`${t.name.replace(/[^\p{L}\p{N}]+/gu, '_')}.json`, 'application/json', JSON.stringify(plan, null, 2))
}

function onAdd(x: number, y: number) {
  twin.addCone(x, y, newColour.value)
}

const canMoveMarkers = computed(() => editing.value && !twin.live)
const markersApart = computed(() => (twin.track ? markerDistance(twin.track.markers) : 0))
const markersTooClose = computed(() => markersApart.value < MIN_MARKER_DISTANCE_M)
/** Where 2 cm of error in marker B would put the farthest cone, in cm: it grows with the distance from A. */
const farError = computed(() => {
  const t = twin.track
  if (!t || !markersApart.value) return 0
  return (2 * Math.max(0, ...t.cones.map((c) => Math.hypot(c.x - t.markers.a.x, c.y - t.markers.a.y)))) / markersApart.value
})
function commitMarker(key: keyof Markers, axis: 'x' | 'y', field: HTMLInputElement) {
  const m = twin.track?.markers[key]
  const v = Number(field.value)
  if (!m) return
  if (field.value === '' || !Number.isFinite(v) || Math.abs(v) > 5000) field.value = String(m[axis])
  else twin.moveMarker(key, axis === 'x' ? v : m.x, axis === 'y' ? v : m.y)
}

function commitPosition(axis: 'x' | 'y', value: string) {
  const c = twin.selected
  const v = Number(value)
  if (!c || !Number.isFinite(v) || v === c[axis]) return
  twin.moveCone(c.id, axis === 'x' ? v : c.x, axis === 'y' ? v : c.y)
}
</script>

<template>
  <v-container class="twin-page py-6" max-width="1400">
    <v-alert v-if="twin.error" type="error" variant="tonal" class="mb-4" closable :text="twin.error" />

    <template v-if="twin.track">
      <div class="d-flex flex-wrap align-center ga-3 mb-4">
        <v-btn icon="mdi-arrow-left" variant="text" to="/tracks" aria-label="Back to tracks" />
        <div class="flex-grow-1">
          <h1 class="page-title">{{ twin.track.name }}</h1>
          <p class="page-subtitle">
            {{ TRACK_TYPE_LABEL[twin.track.type] }} · {{ twin.total }} cones · {{ formatLength(twin.track.lengthM) }} ·
            uploaded {{ formatDate(twin.track.uploadedAt) }}
          </p>
        </div>
        <v-btn icon="mdi-rename-outline" variant="text" aria-label="Rename track" title="Rename track" @click="askName" />
        <v-btn icon="mdi-download-outline" variant="text" aria-label="Download as JSON" title="Download as JSON" @click="downloadJson" />
        <v-chip v-if="!twin.connected && !twin.error" color="warning" variant="tonal" prepend-icon="mdi-connection">Reconnecting…</v-chip>
        <template v-else-if="twin.live">
          <v-chip color="success" variant="tonal" prepend-icon="mdi-access-point">Live · updated {{ ago }}</v-chip>
          <v-btn variant="outlined" prepend-icon="mdi-flag-checkered" text="End session" @click="ending = true" />
        </template>
        <v-chip v-else variant="outlined" prepend-icon="mdi-access-point-off">No placer on this track</v-chip>
      </div>

      <v-sheet
        v-if="twin.changes"
        class="unsaved-bar d-flex flex-wrap align-center ga-2 mb-4 px-4 py-2"
        rounded="lg"
        border
        role="status"
      >
        <v-icon icon="mdi-pencil-circle-outline" color="primary" />
        <span class="flex-grow-1 text-body-medium">
          {{ twin.changes }} unsaved {{ twin.changes === 1 ? 'change' : 'changes' }}
        </span>
        <v-btn variant="text" prepend-icon="mdi-undo" text="Revert" :disabled="twin.saving" @click="twin.revert" />
        <v-btn color="primary" prepend-icon="mdi-content-save-outline" text="Save" :loading="twin.saving" :disabled="markersTooClose" @click="twin.save" />
      </v-sheet>

      <v-row class="twin-body">
        <v-col cols="12" lg="8">
          <v-card class="map-card">
            <v-toolbar density="comfortable" color="transparent">
              <v-switch v-model="editing" label="Edit track" color="primary" hide-details inset class="ml-4" />
              <template v-if="editing">
                <v-btn-toggle v-model="newColour" mandatory density="compact" class="ml-4" variant="outlined" divided>
                  <v-btn v-for="c in CONE_COLOURS" :key="c" :value="c" :aria-label="`${COLOUR_LABEL[c]} cone`" :title="COLOUR_LABEL[c]">
                    <v-icon icon="mdi-circle" :color="CONE_HEX[c]" :size="16 * CONE_SCALE[c]" />
                  </v-btn>
                </v-btn-toggle>
                <v-btn
                  class="ml-2"
                  :variant="adding ? 'flat' : 'tonal'"
                  color="primary"
                  prepend-icon="mdi-plus"
                  :text="adding ? 'Click the map…' : 'Add cone'"
                  @click="adding = !adding"
                />
              </template>
            </v-toolbar>
            <v-divider />
            <div class="map-area">
              <TwinMap
                :cones="twin.track.cones"
                :markers="twin.track.markers"
                :markers-editable="canMoveMarkers"
                :selected-id="twin.selectedId"
                :editable="editing"
                :adding="adding"
                height="100%"
                @select="twin.selectedId = $event"
                @move="twin.moveCone"
                @move-marker="twin.moveMarker"
                @add="onAdd"
              />
            </div>
            <v-divider />
            <v-card-text class="map-legend d-flex flex-wrap ga-4 text-body-small">
              <span v-for="l in legend" :key="l.state" class="d-flex align-center ga-1">
                <svg width="14" height="14" viewBox="-7 -7 14 14" aria-hidden="true">
                  <circle v-if="l.state === 'planned'" r="5" fill="none" :stroke="CONE_HEX.blue" stroke-width="2" />
                  <circle v-else-if="l.state === 'placed'" r="5" :fill="CONE_HEX.blue" fill-opacity="0.45" :stroke="CONE_HEX.blue" stroke-width="2" />
                  <circle v-else-if="l.state === 'missing'" r="5" fill="none" stroke="#9E9E9E" stroke-width="2" stroke-dasharray="3 2" />
                  <circle v-else r="5" :fill="CONE_HEX.blue" />
                  <circle v-if="l.state === 'wrong_colour' || l.state === 'missing' || l.state === 'placed'" r="6.5" fill="none" class="legend-alert" stroke-width="1.2" />
                </svg>
                {{ l.label }}
              </span>
              <span class="d-flex align-center ga-1">
                <v-icon icon="mdi-alpha-a-box" size="16" />
                Alignment markers
              </span>
            </v-card-text>
          </v-card>
        </v-col>

        <v-col cols="12" lg="4" class="side-col d-flex flex-column ga-4">
          <v-card v-if="twin.live" title="Progress">
            <v-card-text>
              <div class="d-flex align-baseline ga-2 mb-2">
                <span class="stat-value">{{ progress }}%</span>
                <span class="text-body-medium text-medium-emphasis">{{ twin.done }} of {{ twin.total }} cones down</span>
              </div>
              <v-progress-linear :model-value="progress" color="primary" height="8" rounded />
              <v-row density="compact" class="mt-3">
                <v-col v-for="s in ['verified', 'placed', 'planned', 'wrong_colour', 'missing'] as const" :key="s" cols="6">
                  <div class="text-title-medium">{{ twin.counts[s] }}</div>
                  <div class="text-body-small text-medium-emphasis">{{ STATE_LABEL[s] }}</div>
                </v-col>
              </v-row>
              <p v-if="twin.medianDelayMs != null" class="text-body-small text-medium-emphasis mt-3">
                Median delay from the placer's tap to this page: {{ twin.medianDelayMs }} ms ({{ twin.delays.length }} cones).
                It compares two clocks, so keep the phone and this computer on automatic time.
              </p>
            </v-card-text>
          </v-card>

          <v-card v-if="twin.live" title="Alerts">
            <v-list v-if="twin.alerts.length" density="compact">
              <v-list-item
                v-for="c in twin.alerts"
                :key="c.id"
                prepend-icon="mdi-alert-circle"
                base-color="error"
                :title="`Cone ${c.id}: ${STATE_LABEL[c.state].toLowerCase()}`"
                :subtitle="coneProblem(c)"
                @click="twin.selectedId = c.id"
              />
            </v-list>
            <v-card-text v-else class="text-medium-emphasis">No wrong, missing or misplaced cones.</v-card-text>
          </v-card>

          <v-card v-if="twin.selected" :title="`Cone ${twin.selected.id}`">
            <template #append>
              <v-chip size="small" variant="tonal">{{ STATE_LABEL[twin.selected.state] }}</v-chip>
            </template>
            <v-card-text>
              <p v-if="twin.selected.offsetCm != null" class="text-body-medium mb-3">
                Measured offset: <strong>{{ twin.selected.offsetCm }} cm</strong>
              </p>
              <div class="text-label-large mb-1">Colour</div>
              <v-chip-group
                :model-value="twin.selected.colour"
                mandatory
                column
                selected-class="text-primary"
                :disabled="!editing"
                class="mb-4"
                @update:model-value="(c: ConeColour) => twin.setColour(twin.selected!.id, c)"
              >
                <v-chip v-for="c in CONE_COLOURS" :key="c" :value="c" :text="COLOUR_LABEL[c]" variant="outlined">
                  <template #prepend>
                    <v-icon icon="mdi-circle" :color="CONE_HEX[c]" :size="11 * CONE_SCALE[c]" class="mr-1" />
                  </template>
                </v-chip>
              </v-chip-group>
              <v-row density="compact">
                <v-col cols="6">
                  <v-text-field
                    :model-value="twin.selected.x"
                    label="x (m)"
                    type="number"
                    step="0.1"
                    density="compact"
                    variant="outlined"
                    :disabled="!editing"
                    @change="commitPosition('x', ($event.target as HTMLInputElement).value)"
                  />
                </v-col>
                <v-col cols="6">
                  <v-text-field
                    :model-value="twin.selected.y"
                    label="y (m)"
                    type="number"
                    step="0.1"
                    density="compact"
                    variant="outlined"
                    :disabled="!editing"
                    @change="commitPosition('y', ($event.target as HTMLInputElement).value)"
                  />
                </v-col>
              </v-row>
              <p class="text-body-small text-medium-emphasis">
                {{ editing
                  ? 'Changes stay here until you press Save. Saving sends new guidance to the phone; the placer then moves the cone.'
                  : 'Turn on "Edit track" to change this cone. You can also drag cones on the map.' }}
              </p>
            </v-card-text>
            <v-card-actions v-if="editing">
              <v-spacer />
              <v-btn color="error" prepend-icon="mdi-delete-outline" text="Remove cone" @click="twin.removeCone(twin.selected.id)" />
            </v-card-actions>
          </v-card>
          <v-card v-else class="empty-hint">
            <v-card-text class="text-medium-emphasis">Select a cone on the map to see its details.</v-card-text>
          </v-card>

          <v-card title="Alignment markers">
            <v-card-text>
              <p class="text-body-medium mb-3">
                Lay marker B <strong>{{ markersApart.toFixed(2) }} m</strong> from marker A, measured with a tape.
              </p>
              <v-row v-for="key in ['a', 'b'] as const" :key="key" density="compact">
                <v-col v-for="axis in ['x', 'y'] as const" :key="axis" cols="6">
                  <v-text-field
                    :model-value="twin.track.markers[key][axis]"
                    :label="`${key.toUpperCase()}: ${axis} (m)`"
                    type="number"
                    step="0.5"
                    density="compact"
                    variant="outlined"
                    hide-details
                    class="mb-2"
                    :disabled="!canMoveMarkers"
                    @change="commitMarker(key, axis, $event.target as HTMLInputElement)"
                  />
                </v-col>
              </v-row>
              <v-alert v-if="markersTooClose" type="error" variant="tonal" density="compact" class="my-2">
                The markers must be at least {{ MIN_MARKER_DISTANCE_M }} m apart.
              </v-alert>
              <v-alert v-else-if="farError > 15" type="warning" variant="tonal" density="compact" class="my-2">
                Too close for this track: 2 cm of error in marker B moves the farthest cone by about {{ Math.round(farError) }} cm.
                Put the markers farther apart.
              </v-alert>
              <p class="text-body-small text-medium-emphasis mt-2">
                {{ twin.live
                  ? 'The markers already lie on the ground, so they stay fixed until the session ends.'
                  : editing
                    ? 'Drag A and B on the map (in steps of 0.5 m) or type their place. The phone gets it when it opens the track.'
                    : 'Turn on "Edit track" to move them.' }}
              </p>
            </v-card-text>
          </v-card>
        </v-col>
      </v-row>
    </template>

    <v-dialog v-model="naming" max-width="460">
      <v-card title="Rename track">
        <v-form @submit.prevent="saveName">
          <v-card-text>
            <v-text-field v-model="newName" label="Name" maxlength="120" autofocus :error-messages="nameError ?? []" />
          </v-card-text>
          <v-card-actions>
            <v-spacer />
            <v-btn text="Cancel" @click="naming = false" />
            <v-btn color="primary" variant="flat" text="Rename" type="submit" :disabled="!newName.trim()" />
          </v-card-actions>
        </v-form>
      </v-card>
    </v-dialog>

    <v-dialog v-model="ending" max-width="460">
      <v-card title="End this session?">
        <v-card-text>
          The {{ twin.counts.planned }} cones not confirmed yet are recorded as missing, and the placer can no longer
          add to this session. Cones confirmed without a connection before now still count when they arrive.
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn text="Cancel" @click="ending = false" />
          <v-btn color="primary" variant="flat" text="End session" @click="endSession" />
        </v-card-actions>
      </v-card>
    </v-dialog>

    <div v-if="!twin.track && !twin.error" class="d-flex justify-center pa-16">
      <v-progress-circular indeterminate color="primary" />
    </div>
  </v-container>
</template>

<style scoped>
.unsaved-bar {
  position: sticky;
  top: 64px;
  z-index: 5;
  background: rgb(var(--v-theme-surface));
}
.legend-alert {
  stroke: rgb(var(--v-theme-error));
}
.map-area {
  height: min(68vh, 640px);
}
/* Side by side (Vuetify's lg): the page fits the window, the map takes the height left, the side column scrolls. */
@media (min-width: 1145px) {
  .twin-page {
    height: calc(100dvh - var(--v-layout-top, 56px));
    display: flex;
    flex-direction: column;
  }
  .twin-body {
    flex: 1 1 0;
    min-height: 0;
  }
  .twin-body > .v-col {
    max-height: 100%;
  }
  .map-card {
    height: 100%;
    display: flex;
    flex-direction: column;
  }
  .map-area {
    flex: 1 1 0;
    min-height: 0;
    height: auto;
    position: relative;
  }
  /* A percentage height would not resolve inside the flex item: pin the map to its edges instead. */
  .map-area > .twin-map {
    position: absolute;
    inset: 0;
  }
  /* Vuetify lets card text grow; the map gets the spare height instead. */
  .map-legend {
    flex: none;
  }
  .side-col {
    overflow-y: auto;
  }
  /* Cards keep their height; the column scrolls instead of squashing them. */
  .side-col > * {
    flex-shrink: 0;
  }
}
</style>

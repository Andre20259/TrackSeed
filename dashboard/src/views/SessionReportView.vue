<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { SessionReport } from '@shared/messages'
import { getSession, saveNotes } from '@/api'
import TwinMap from '@/components/TwinMap.vue'
import { downloadFile, formatDate, TRACK_TYPE_LABEL } from '@/lib/cones'

const props = defineProps<{ id: string }>()
const session = ref<SessionReport | null>(null)
const error = ref<string | null>(null)
const notes = ref('')
const savingNotes = ref(false)
// The browser's print dialog can also save the report as PDF.
const print = () => window.print()

watch(
  () => props.id,
  async (id) => {
    error.value = null
    session.value = null
    try {
      session.value = await getSession(id)
      notes.value = session.value.notes
    } catch (e) {
      error.value = e instanceof Error ? e.message : String(e)
    }
  },
  { immediate: true },
)

async function save() {
  savingNotes.value = true
  error.value = null
  try {
    session.value = await saveNotes(props.id, notes.value)
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    savingNotes.value = false
  }
}

/** One line per cone, with an empty column for the tape measurement of the field validation. */
function downloadCsv() {
  const s = session.value
  if (!s) return
  const columns = ['id', 'colour', 'x', 'y', 'state', 'foundColour', 'measuredX', 'measuredY', 'offsetCm', 'source', 'attempts', 'confirmedAt'] as const
  const lines = s.cones.map((c) => [...columns.map((k) => c[k] ?? ''), ''].join(','))
  const day = s.startedAt.slice(0, 10)
  downloadFile(`session_${day}_${s.trackName.replace(/[^\p{L}\p{N}]+/gu, '_')}.csv`, 'text/csv', [[...columns, 'tapeErrorCm'].join(','), ...lines].join('\n'))
}

const stats = computed(() => {
  const s = session.value
  if (!s) return []
  const cm = (v: number | null) => (v == null ? '—' : `${v} cm`)
  return [
    { label: 'Setup time', value: s.setupMin == null ? 'In progress' : `${s.setupMin} min`, note: s.setupMin == null ? '' : `${s.setupMin} person-minutes · 1 placer` },
    { label: 'Cones placed', value: `${s.conesPlaced}/${s.coneCount}`, note: `${s.conesCorrected} corrected · ${s.missing} missing` },
    { label: 'Median offset', value: cm(s.medianOffsetCm), note: `max ${cm(s.maxOffsetCm)} · measured by the phone` },
    { label: 'Verified', value: `${s.conesVerified}`, note: `within ${s.toleranceCm} cm · ${s.wrongColour} wrong colour` },
  ]
})
</script>

<template>
  <v-container class="py-6" max-width="1200">
    <v-alert v-if="error" type="error" variant="tonal" class="mb-4" :text="error" />

    <template v-if="session">
      <div class="d-flex flex-wrap align-center ga-3 mb-4">
        <v-btn icon="mdi-arrow-left" variant="text" to="/sessions" aria-label="Back to sessions" />
        <div class="flex-grow-1">
          <h1 class="page-title">Session report</h1>
          <p class="page-subtitle">{{ formatDate(session.startedAt) }} · placed by {{ session.placer }}</p>
        </div>
        <v-btn variant="outlined" prepend-icon="mdi-table-arrow-down" text="CSV" @click="downloadCsv" />
        <v-btn variant="outlined" prepend-icon="mdi-printer-outline" text="Print" @click="print" />
      </div>

      <v-card color="surface-variant" variant="flat" class="mb-4">
        <v-card-text class="d-flex flex-wrap align-center ga-6">
          <div>
            <div class="text-label-medium text-medium-emphasis">TRACK</div>
            <router-link v-if="session.trackId" :to="`/tracks/${session.trackId}`" class="text-title-large track-link">
              {{ session.trackName }}
            </router-link>
            <div v-else class="text-title-large">{{ session.trackName }} (deleted)</div>
            <div class="text-body-small">{{ TRACK_TYPE_LABEL[session.trackType] }}</div>
          </div>
          <div v-if="session.car">
            <div class="text-label-medium text-medium-emphasis">CAR</div>
            <v-chip color="primary" variant="flat" prepend-icon="mdi-car-sports">{{ session.car }}</v-chip>
          </div>
        </v-card-text>
      </v-card>

      <v-row>
        <v-col v-for="s in stats" :key="s.label" cols="12" sm="6" md="3">
          <v-card height="100%">
            <v-card-text>
              <div class="text-body-medium text-medium-emphasis">{{ s.label }}</div>
              <div class="stat-value">{{ s.value }}</div>
              <div class="text-label-large text-primary">{{ s.note }}</div>
            </v-card-text>
          </v-card>
        </v-col>
      </v-row>

      <v-row class="mt-2">
        <v-col cols="12" md="7">
          <v-card title="Track as set out">
            <TwinMap :cones="session.cones" height="360px" />
          </v-card>
        </v-col>
        <v-col cols="12" md="5">
          <v-card title="Notes" height="100%">
            <v-card-text>
              <v-textarea v-model="notes" placeholder="Add notes about this session" variant="outlined" rows="6" auto-grow hide-details />
            </v-card-text>
            <v-card-actions>
              <v-spacer />
              <v-btn color="primary" text="Save notes" :loading="savingNotes" :disabled="notes === session.notes" @click="save" />
            </v-card-actions>
          </v-card>
        </v-col>
      </v-row>
    </template>

    <div v-else-if="!error" class="d-flex justify-center pa-16">
      <v-progress-circular indeterminate color="primary" />
    </div>
  </v-container>
</template>

<style scoped>
.track-link {
  color: inherit;
  text-decoration: none;
  display: block;
}
.track-link:hover {
  text-decoration: underline;
}
</style>

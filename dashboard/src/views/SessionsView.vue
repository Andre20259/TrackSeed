<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { Session } from '@shared/messages'
import { listSessions } from '@/api'
import { formatDate } from '@/lib/cones'

const router = useRouter()
const sessions = ref<Session[]>([])
const loading = ref(true)
const error = ref<string | null>(null)
const car = ref<string | null>(null)

const cars = computed(() => [...new Set(sessions.value.map((s) => s.car).filter(Boolean))].sort().reverse())
const shown = computed(() => sessions.value.filter((s) => car.value == null || s.car === car.value))

const headers = [
  { title: 'Date', key: 'startedAt' },
  { title: 'Track', key: 'trackName' },
  { title: 'Car', key: 'car' },
  { title: 'Placer', key: 'placer' },
  { title: 'Setup', key: 'setupMin', align: 'end' as const },
  { title: 'Cones', key: 'conesPlaced', align: 'end' as const },
  { title: 'Median offset', key: 'medianOffsetCm', align: 'end' as const },
]

function openSession(_e: unknown, row: { item: Session }) {
  router.push(`/sessions/${row.item.id}`)
}

onMounted(async () => {
  try {
    sessions.value = await listSessions()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <v-container class="py-6" max-width="1200">
    <h1 class="page-title">Sessions</h1>
    <p class="page-subtitle mb-4">
      {{ sessions.length }} sessions · each links the track, the car and the setup results
    </p>

    <v-alert v-if="error" type="error" variant="tonal" class="mb-4" :text="error" />

    <v-card>
      <v-card-text v-if="cars.length">
        <v-chip-group v-model="car" selected-class="text-primary" filter>
          <v-chip v-for="c in cars" :key="c" :value="c" :text="c" variant="outlined" prepend-icon="mdi-car-sports" />
        </v-chip-group>
      </v-card-text>
      <v-data-table
        :headers="headers"
        :items="shown"
        :loading="loading"
        :sort-by="[{ key: 'startedAt', order: 'desc' }]"
        item-value="id"
        hover
        class="clickable-rows"
        @click:row="openSession"
      >
        <template #[`item.startedAt`]="{ item }">{{ formatDate(item.startedAt) }}</template>
        <template #[`item.car`]="{ item }">
          <v-chip v-if="item.car" size="small" color="secondary" variant="tonal">{{ item.car }}</v-chip>
        </template>
        <template #[`item.setupMin`]="{ item }"><v-chip v-if="item.setupMin == null" size="x-small" color="success" variant="tonal">Live</v-chip>
          <template v-else>{{ item.setupMin }} min</template>
        </template>
        <template #[`item.conesPlaced`]="{ item }">{{ item.conesPlaced }}/{{ item.coneCount }}</template>
        <template #[`item.medianOffsetCm`]="{ item }">{{ item.medianOffsetCm == null ? '—' : `${item.medianOffsetCm} cm` }}</template>
        <template #no-data>No sessions yet. A session is recorded when a track is set out with the phone app.</template>
      </v-data-table>
    </v-card>
  </v-container>
</template>

<style scoped>
.clickable-rows :deep(tbody tr) {
  cursor: pointer;
}
</style>

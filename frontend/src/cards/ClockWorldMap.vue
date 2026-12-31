<script setup lang="ts">
defineProps<{ cities: { id: string; longitude: number; latitude: number }[]; nightPath: string }>()
</script>
<template>
<svg class="city-map" viewBox="0 0 360 164" aria-hidden="true">
      <path fill="currentColor" d="M12 25l28-7 27 2 12-5 23 8 15 15-10 6-16 2-9 8-9 3-8 11-7-8-7 4 11 12-7-1-17-18-7-21-10-4-12 4z
        M72 77l13-1 8 5 6 6 14 4 6 11-11 11-5 13-13 15-2-9 2-17-9-12-9-11z M115 9l25-3 17 7-10 12-18 6z
        M168 55l13-3 14 5 18 1 12 16 8 6-12 15-7 19-13 12-9-14-1-19-8-8-14 1-8-12z
        M170 50l9-12 6-7 7-9 14-2 9 4 24-6 28-2 7-5 12 2 8 7 28-1 21 6 13-2-10 14-12 3-7 11-8-7-10 6 2 8-14 13-3 9-11-5-5-12-10 8-8 13-8-18-7-5-12 10-12-11-9-8-15-3-9-6-6 9z
        M292 105l12 2 12-6 8 9 8 14-10 9-8-5-12 1-11 3-5-14z M344 130l6 5-10 10z M282 88l10 6 17 3-2 5-18-4z M314 59l8-9-3 9-6 3z M173 39l4-12 3 9z M226 105l5-5-4 13z"/>
      <path class="night-region" :d="nightPath"/><g fill="#ff7346" stroke="white" stroke-width="1.5"><circle v-for="city in cities" :key="city.id" :cx="city.longitude + 180" :cy="90 - city.latitude" r="3"/></g></svg>
</template>

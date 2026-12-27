<script setup lang="ts">
const paths = {
  book: 'M4 5a2 2 0 0 1 2-2h13v18H6a2 2 0 0 1-2-2Zm0 14a2 2 0 0 1 2-2h13M8 3v14',
  plus: 'M5 12h14M12 5v14',
  print: 'M6 8V3h12v5M6 17H3V8h18v9h-3M6 14h12v7H6zM17 11h1',
  edit: 'm4 16-1 5 5-1L21 7l-4-4ZM14 6l4 4',
  camera: 'M3 7h4l2-3h6l2 3h4v13H3zM16 13a4 4 0 1 1-8 0 4 4 0 0 1 8 0',
  upload: 'M12 16V3m-5 5 5-5 5 5M4 15v5h16v-5',
  eye: 'M2 12Q12-3 22 12 12 27 2 12ZM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  hidden: 'M3 3l18 18M9 5.5Q16 3 22 12l-3 3.5M5 8l-3 4q6 9 14 6',
  user: 'M16 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21q0-6 8-6t8 6',
  search: 'M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0Zm-2 5 6 6',
  close: 'M5 5l14 14M5 19 19 5',
  transfer: 'M4 8h15m-4-4 4 4-4 4M20 16H5m4 4-4-4 4-4',
}
defineProps<{ name: keyof typeof paths }>()
</script>
<template>
  <svg
    class="icon"
    width="18"
    height="18"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.7"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path :d="paths[name]" />
  </svg>
</template>

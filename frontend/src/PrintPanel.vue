<script setup lang="ts">
import Icon from './Icon.vue'
import { computed, ref, onMounted } from 'vue'
import { api, formsOf, type Book, type Entry, type Page } from './api'
import { MODES, planPrint, type PrintMode } from './printPlan'
const props = defineProps<{ collection: Book[]; samples: Entry[]; selected?: number }>()
const emit = defineEmits<{ error: [error: unknown]; close: [] }>()
const loading = ref(false)
const picked = ref(
  props.collection.filter((b) => props.selected == null || b.ID === props.selected).map((b) => b.ID),
)
const modes = ref<PrintMode[]>(['zh'])
const printRows = ref<Partial<Record<number, Entry[]>>>({})
const MODE_LABEL = Object.fromEntries(MODES.map((m) => [m.key, m.label]))
const pickedLists = computed(() => props.collection.filter((b) => picked.value.includes(b.ID)))

const plan = computed(() => planPrint(pickedLists.value, modes.value, printRows.value))
const sheets = computed(() => plan.value.sheets)
const ready = computed(() => !loading.value && plan.value.ready)
const previewSheet = computed(() => sheets.value.find((s) => s.mode === modes.value.at(-1)))
const summary = computed(() => {
  if (!ready.value) return '正在读取词表…'
  if (!pickedLists.value.length || !modes.value.length) return '先选词表和打印内容'
  if (!sheets.value.length) return '所选词表均为空，请选择有单词的词表'
  const skipped = plan.value.skipped
  const note = skipped ? '（已跳过 ' + skipped + ' 个空词表）' : ''
  return (
    'A4 纵向 · 共 ' +
    sheets.value.length +
    ' 份 · ' +
    (pickedLists.value.length - skipped) +
    ' 个词表 × ' +
    modes.value.length +
    ' 种内容' +
    note
  )
})
async function entriesFor(b: Book) {
  const seen = printRows.value[b.ID]
  if (seen) return seen
  const list = b.ID ? (await api<Page>('lists/' + b.ID + '?size=0')).items : props.samples
  printRows.value[b.ID] = list
  return list
}
async function loadSelected() {
  loading.value = true
  try {
    for (const book of pickedLists.value) await entriesFor(book)
  } catch (error) {
    picked.value = picked.value.filter((id) => printRows.value[id] !== undefined)
    emit('error', error)
  } finally {
    loading.value = false
  }
}
onMounted(loadSelected)
function print() {
  if (!ready.value || !sheets.value.length) return
  window.print()
  emit('close')
}
async function toggleList(b: Book) {
  const on = picked.value.includes(b.ID)
  picked.value = on ? picked.value.filter((x) => x !== b.ID) : [...picked.value, b.ID]
  if (!on) await loadSelected()
}
function toggleMode(key: PrintMode) {
  const on = modes.value.includes(key)
  modes.value = on ? modes.value.filter((x) => x !== key) : [...modes.value, key]
}
</script>
<template>
  <p class="pickshead">
    词表<span class="count">{{ picked.length }}/{{ collection.length }}</span>
  </p>
  <div class="picks">
    <label class="pick" v-for="b in collection" :key="b.ID">
      <input
        type="checkbox"
        :disabled="loading"
        :checked="picked.includes(b.ID)"
        @change="toggleList(b)"
      />
      <span
        >{{ b.NAME }}<small>{{ b.TOTAL }} 个词</small></span
      >
    </label>
  </div>
  <p class="pickshead">
    打印内容<span class="count">{{ modes.length }}/{{ MODES.length }}</span>
  </p>
  <div class="picks print-modes">
    <label class="pick" v-for="m in MODES" :key="m.key">
      <input type="checkbox" :checked="modes.includes(m.key)" @change="toggleMode(m.key)" />
      <span
        >{{ m.label }}<small>{{ m.hint }}</small></span
      >
    </label>
  </div>
  <figure class="sheet" :class="previewSheet?.mode" v-if="previewSheet">
    <div class="sheet-head">
      <b>{{ previewSheet.name }}</b
      ><span>{{ MODE_LABEL[previewSheet.mode] }}</span>
    </div>
    <div class="sheet-cols">
      <p class="sheet-q" v-for="(e, i) in previewSheet.items.slice(0, 10)" :key="i">
        {{ i + 1 }}.
        <template v-if="previewSheet.mode === 'pair' || previewSheet.mode === 'all'">
          <b>{{ e.WORD }}</b>
          <template v-if="previewSheet.mode === 'all'">{{ e.IPA }}</template>
          {{ e.MEANING || '〔待补全〕' }}
          <template v-if="previewSheet.mode === 'all'">{{ formsOf(e.EXCHANGE) }}</template>
        </template>
        <template v-else>
          {{ previewSheet.mode === 'zh' ? e.MEANING || '〔待补全〕' : e.WORD }}
          <i></i>
        </template>
      </p>
    </div>
  </figure>
  <div class="sheetfoot">
    <p class="caption">{{ summary }}</p>
    <button class="primary" :disabled="!ready || !sheets.length" @click="print">
      <Icon name="print" />打印 / 另存为 PDF
    </button>
  </div>
  <Teleport to="body">
    <section id="paper">
      <section class="paper-page" v-for="s in sheets" :key="s.key">
        <h1>{{ s.name }} · {{ MODE_LABEL[s.mode] }}</h1>
        <div class="columns" :class="s.mode">
          <div class="question" :class="s.mode" v-for="(e, i) in s.items" :key="i">
            <template v-if="s.mode === 'pair' || s.mode === 'all'">
              <span class="pn">{{ i + 1 }}.</span><b class="pw">{{ e.WORD }}</b>
              <span class="pi" v-if="s.mode === 'all' && e.IPA">{{ e.IPA }}</span>
              <span class="pz">{{ e.MEANING || '〔待补全〕' }}</span>
              <span class="pf" v-if="s.mode === 'all' && formsOf(e.EXCHANGE)">{{ formsOf(e.EXCHANGE) }}</span>
            </template>
            <template v-else>
              {{ i + 1 }}. {{ s.mode === 'zh' ? e.MEANING || '〔待补全〕' : e.WORD }}
              <span class="rule"></span>
            </template>
          </div>
        </div>
      </section>
    </section>
  </Teleport>
</template>

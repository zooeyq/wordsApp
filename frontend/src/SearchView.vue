<script setup lang="ts">
import Icon from './Icon.vue'
import { watch, ref } from 'vue'
import { api, type Entry, type Search } from './api'
import EntryTable from './EntryTable.vue'
const props = defineProps<{
  loggedIn: boolean
  samples: Entry[]
  pendingSimple?: string[]
  refreshToken?: number
}>()
const query = defineModel<string>({ required: true })
const emit = defineEmits<{ error: [error: unknown]; toggleSimple: [entry: Entry] }>()
const loading = ref(false)
const results = ref<Entry[]>([]),
  findTotal = ref(0)
watch(
  [query, () => props.loggedIn, () => props.samples, () => props.refreshToken],
  async ([text, loggedIn, samples], prev, onCleanup) => {
    let stale = false
    onCleanup(() => {
      stale = true
    })
    const queryChanged = !prev || prev[0] !== text || prev[1] !== loggedIn
    if (queryChanged) loading.value = loggedIn
    if (!loggedIn) {
      const needle = text.toLowerCase()
      results.value = samples.filter((entry) => entry.WORD.toLowerCase().includes(needle))
      findTotal.value = results.value.length
      return
    }
    try {
      const response = await api<Search>('search?q=' + encodeURIComponent(text))
      if (stale) return
      results.value = response.items
      findTotal.value = response.total
    } catch (error) {
      if (!stale) {
        if (queryChanged) {
          results.value = []
          findTotal.value = 0
        }
        emit('error', error)
      }
    } finally {
      if (!stale) loading.value = false
    }
  },
  { immediate: true },
)
</script>
<template>
  <div class="pagehead">
    <div><h1>查找单词</h1></div>
  </div>
  <div class="search">
    <Icon name="search" />
    <input
      v-model="query"
      type="search"
      placeholder="输入英文单词或其中几个字母"
      aria-label="查找单词"
      autofocus
    />
  </div>
  <p v-if="loading" class="findmeta" role="status">查找中…</p>
  <p v-else class="findmeta" role="status">
    {{ findTotal }} 个匹配<template v-if="findTotal > results.length"
      >，只显示前 {{ results.length }} 条，再输入几个字母缩小范围</template
    >
  </p>
  <EntryTable
    v-if="!loading || results.length"
    search
    :markable="loggedIn"
    :pending-simple="pendingSimple"
    :listing="results"
    @toggle-simple="emit('toggleSimple', $event)"
    >{{ query.trim() ? '没有找到「' + query + '」。' : '暂时没有单词。'
    }}<br />换一个拼写，或到词表里导入它。</EntryTable
  >
</template>

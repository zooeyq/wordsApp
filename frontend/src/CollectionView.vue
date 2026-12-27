<script setup lang="ts">
import Icon from './Icon.vue'
import type { Book } from './api'
const props = defineProps<{
  collection: Book[]
  activeId?: number
  busy: boolean
  loggedIn?: boolean
}>()
const emit = defineEmits<{ open: [book: Book]; create: []; print: []; transfer: [] }>()
function choose(event: Event) {
  const id = Number((event.target as HTMLSelectElement).value)
  const book = props.collection.find((b) => b.ID === id)
  if (book) emit('open', book)
}
</script>
<template>
  <aside v-if="collection.length" class="directory" aria-label="词表目录">
    <div class="directory-title">
      <h2>我的词表</h2>
      <button class="icon-btn" title="新建词表" aria-label="新建词表" @click="emit('create')">
        <Icon name="plus" />
      </button>
    </div>
    <select
      v-if="collection.length"
      aria-label="切换词表"
      :value="activeId"
      :disabled="busy"
      @change="choose"
    >
      <option v-for="b in collection" :key="b.ID" :value="b.ID">{{ b.NAME }}（{{ b.TOTAL }}）</option>
    </select>
    <div class="directory-list">
      <button
        v-for="b in collection"
        :key="b.ID"
        class="book"
        :disabled="busy"
        :aria-current="activeId === b.ID ? 'page' : undefined"
        @click="emit('open', b)"
      >
        <Icon name="book" /><span>{{ b.NAME }}</span
        ><small>{{ b.TOTAL }}</small>
      </button>
    </div>
    <button class="all-print" v-if="collection.length > 1" @click="emit('print')">
      <Icon name="print" />批量打印
    </button>
    <button
      v-if="loggedIn"
      class="all-print transfer-open"
      title="导入 / 导出词表"
      aria-label="导入或导出词表"
      @click="emit('transfer')"
    >
      <Icon name="transfer" /><span class="transfer-label">导入 / 导出</span>
    </button>
  </aside>
</template>

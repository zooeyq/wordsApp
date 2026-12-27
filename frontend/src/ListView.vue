<script setup lang="ts">
import { computed } from 'vue'
import type { Book, Entry } from './api'
import { PAGE_SIZE } from './useWordList'
import Icon from './Icon.vue'
import EntryTable from './EntryTable.vue'
const props = defineProps<{
  active: Book
  rows: Entry[]
  listTotal: number
  pageNo: number
  pagePages: number
  busy: boolean
  pendingSimple?: string[]
}>()
const emit = defineEmits<{
  importWords: []
  manage: []
  print: []
  edit: [entry: Entry]
  toggleSimple: [entry: Entry]
  paginate: [page: number]
}>()
const simpleCount = computed(() => props.rows.filter((r) => r.SIMPLE).length)
</script>

<template>
  <div class="pagehead">
    <div>
      <h1>{{ active.NAME }}</h1>
      <p class="lede">
        {{ listTotal }} 个单词<span v-if="!active.ID">示例词表</span
        ><span v-else-if="simpleCount">{{ pagePages > 1 ? '本页' : '已标' }} {{ simpleCount }} 个简单词</span>
      </p>
    </div>
    <div class="actions">
      <button v-if="active.ID" class="manage" @click="emit('manage')">管理词表</button>
      <button @click="emit('print')"><Icon name="print" />打印</button>
      <button class="primary" @click="emit('importWords')"><Icon name="upload" />导入单词</button>
    </div>
  </div>
  <EntryTable
    :listing="rows"
    :editable="!!active.ID"
    :markable="!!active.ID"
    :list-id="active.ID"
    :pending-simple="pendingSimple"
    :offset="(pageNo - 1) * PAGE_SIZE"
    @edit="emit('edit', $event)"
    @toggle-simple="emit('toggleSimple', $event)"
  >
    <template v-if="busy">正在读取单词…</template>
    <template v-else
      >词表里还没有单词。<button class="link" @click="emit('importWords')">导入单词</button></template
    >
  </EntryTable>
  <div class="pager" v-if="pagePages > 1">
    <button :disabled="pageNo <= 1 || busy" @click="emit('paginate', pageNo - 1)">上一页</button>
    <p>
      第 <b>{{ pageNo }}</b> / {{ pagePages }} 页<span class="count">共 {{ listTotal }} 个词</span>
    </p>
    <button :disabled="pageNo >= pagePages || busy" @click="emit('paginate', pageNo + 1)">下一页</button>
  </div>
</template>

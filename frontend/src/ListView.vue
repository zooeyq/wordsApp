<script setup lang="ts">
import type { Book, Entry } from './api'
import { PAGE_SIZE } from './useWordList'
import Icon from './Icon.vue'
import EntryTable from './EntryTable.vue'
defineProps<{
  active: Book
  rows: Entry[]
  listTotal: number
  pageNo: number
  pagePages: number
  busy: boolean
}>()
const emit = defineEmits<{
  importWords: []
  manage: []
  print: []
  edit: [entry: Entry]
  paginate: [page: number]
}>()
</script>

<template>
  <div class="pagehead">
    <div>
      <h1>{{ active.NAME }}</h1>
      <p class="lede">{{ listTotal }} 个单词<span v-if="!active.ID">示例词表</span></p>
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
    :offset="(pageNo - 1) * PAGE_SIZE"
    @edit="emit('edit', $event)"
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

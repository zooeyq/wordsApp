<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { entrySimpleKey, formsOf, type Entry } from './api'
import Icon from './Icon.vue'
const props = defineProps<{
  listing: Entry[]
  editable?: boolean
  markable?: boolean
  offset?: number
  search?: boolean
  listId?: number
  pendingSimple?: string[]
}>()
const emit = defineEmits<{ edit: [entry: Entry]; toggleSimple: [entry: Entry] }>()
type Column = 'word' | 'meaning'
const covered = ref<Column | null>(null)
const visible = ref(new Set<number>())
const hasActions = computed(() => !!(props.editable || props.markable))
watch(
  () => props.listing,
  () => visible.value.clear(),
)
function toggle(column: Column) {
  covered.value = covered.value === column ? null : column
  visible.value.clear()
}
function isPending(entry: Entry) {
  return !!props.pendingSimple?.includes(entrySimpleKey(entry, props.listId))
}
function canMark(entry: Entry) {
  return !!(props.markable && (entry.LID ?? props.listId))
}
</script>
<template>
  <div class="table" :class="{ 'has-actions': hasActions, 'is-search': search }">
    <div class="tablehead">
      <span>序号</span>
      <button
        v-for="col in ['word', 'meaning'] as const"
        :key="col"
        :aria-label="
          search
            ? undefined
            : (covered === col ? '显示' : '遮住') + (col === 'word' ? '英文' : '中文释义')
        "
        :aria-pressed="covered === col"
        :disabled="search || !listing.length"
        :title="
          search ? undefined : (covered === col ? '显示' : '遮住') + (col === 'word' ? '英文' : '释义')
        "
        @click="toggle(col)"
      >
        {{ col === 'word' ? '英文' : '中文释义'
        }}<Icon v-if="!search" :name="covered === col ? 'hidden' : 'eye'" />
      </button>
      <span v-if="search" class="col-origin">词表</span>
      <span v-if="hasActions" class="col-actions">操作</span>
    </div>
    <div class="entry" :class="{ 'is-simple': !!e.SIMPLE }" v-for="(e, i) in listing" :key="e.ID || e.WORD">
      <span class="number">{{ String((offset || 0) + i + 1).padStart(2, '0') }}</span>
      <div class="english">
        <button class="reveal" v-if="covered === 'word' && !visible.has(i)" @click="visible.add(i)">
          查看英文
        </button>
        <template v-else
          ><b class="word" lang="en">{{ e.WORD }}</b
          ><small v-if="e.IPA" class="ipa">{{ e.IPA }}</small></template
        >
        <span v-if="e.SIMPLE" class="simple-badge">简单词 · 不打印</span>
      </div>
      <div class="gloss">
        <button class="reveal" v-if="covered === 'meaning' && !visible.has(i)" @click="visible.add(i)">
          查看释义
        </button>
        <template v-else
          ><div class="meaning" :class="{ missing: !e.MEANING }">{{ e.MEANING || '待补全' }}</div>
          <p v-if="covered !== 'word' && formsOf(e.EXCHANGE)" class="forms">{{ formsOf(e.EXCHANGE) }}</p>
          <small v-if="editable && e.SOURCE" class="src">{{ e.SOURCE }}</small></template
        >
      </div>
      <small v-if="search" class="origin">{{ e.NAME || '日常英语' }}</small>
      <div v-if="hasActions" class="entry-actions">
        <button
          v-if="canMark(e)"
          type="button"
          class="simple-toggle"
          :class="{ active: !!e.SIMPLE }"
          :aria-pressed="!!e.SIMPLE"
          :aria-label="(e.SIMPLE ? '取消简单词标记：' : '标记为简单词：') + e.WORD"
          :title="e.SIMPLE ? '取消简单词标记，恢复打印' : '标记为简单词，打印时排除'"
          :disabled="isPending(e)"
          @click="emit('toggleSimple', e)"
        >
          {{ isPending(e) ? '保存中…' : e.SIMPLE ? '取消简单' : '标为简单' }}
        </button>
        <button
          v-if="editable"
          type="button"
          class="entry-edit icon-btn"
          :aria-label="'编辑第' + ((offset || 0) + i + 1) + '个单词'"
          title="编辑单词"
          @click="emit('edit', e)"
        >
          <Icon name="edit" />
        </button>
      </div>
    </div>
    <p class="empty" v-if="!listing.length"><slot /></p>
  </div>
</template>

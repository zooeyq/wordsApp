<script setup lang="ts">
import { ref, watch } from 'vue'
import { formsOf, type Entry } from './api'
import Icon from './Icon.vue'
const props = defineProps<{ listing: Entry[]; editable?: boolean; offset?: number; search?: boolean }>()
const emit = defineEmits<{ edit: [entry: Entry] }>()
type Column = 'word' | 'meaning'
const covered = ref<Column | null>(null)
const visible = ref(new Set<number>())
watch(
  () => props.listing,
  () => visible.value.clear(),
)
function toggle(column: Column) {
  covered.value = covered.value === column ? null : column
  visible.value.clear()
}
</script>
<template>
  <div class="table">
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
      <span v-if="search">词表</span><span v-else-if="editable">操作</span>
    </div>
    <div class="entry" v-for="(e, i) in listing" :key="e.ID || e.WORD">
      <span class="number">{{ String((offset || 0) + i + 1).padStart(2, '0') }}</span>
      <div class="english">
        <button class="reveal" v-if="covered === 'word' && !visible.has(i)" @click="visible.add(i)">
          查看英文
        </button>
        <template v-else
          ><b class="word" lang="en">{{ e.WORD }}</b
          ><small v-if="e.IPA" class="ipa">{{ e.IPA }}</small></template
        >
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
      <button
        v-if="editable"
        class="entry-edit icon-btn"
        :aria-label="'编辑第' + ((offset || 0) + i + 1) + '个单词'"
        title="编辑单词"
        @click="emit('edit', e)"
      >
        <Icon name="edit" />
      </button>
    </div>
    <p class="empty" v-if="!listing.length"><slot /></p>
  </div>
</template>

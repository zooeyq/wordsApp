<script setup lang="ts">
import Icon from './Icon.vue'
import { computed, onMounted, ref } from 'vue'
import { api, formsOf, type Book, type Draft } from './api'
import { looksLikeWord, parseWords } from './wordParser'
const props = defineProps<{ books: Book[]; selected: number | null }>(),
  emit = defineEmits<{ saved: [id: number, summary: string, last?: boolean] }>()
const target = ref(props.selected ?? 0),
  name = ref(''),
  raw = ref(''),
  items = ref<Draft[] | null>(null),
  busy = ref(false),
  error = ref(''),
  progress = ref('')
const ocr = ref<{ engine: string; english: boolean } | null>(null)
/** 核对清单里还没释义的词数，显示在总数后面 */
const onlyPending = ref(false)
const editing = ref<Draft | null>(null)
// 等点击完成后再隐藏刚补好的行，避免下方按钮在按下和松开之间移位。
function finishEditing(entry: Draft) {
  setTimeout(() => {
    if (editing.value === entry) editing.value = null
  }, 200)
}
const pending = computed(() => (items.value ?? []).filter((e) => !e.meaning.trim()).length)
/** 识别到的每一行：勾选的行才会写进下面的文本区，界面上的杂行可以一眼剔掉 */
const lines = ref<{ text: string; keep: boolean }[]>([])
onMounted(async () => {
  try {
    ocr.value = await api<{ engine: string; english: boolean }>('ocr/languages')
  } catch {
    ocr.value = null
  }
})
async function run(f: () => Promise<void>) {
  busy.value = true
  error.value = ''
  try {
    await f()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
    progress.value = ''
  }
}

/** 可一次选多张照片：逐张识别，再把文本接在已输入的内容后面 */
async function photo(ev: Event) {
  const input = ev.target as HTMLInputElement,
    files = Array.from(input.files ?? [])
  if (!files.length) return
  await run(async () => {
    const texts: string[] = []
    for (let i = 0; i < files.length; i++) {
      progress.value = files.length > 1 ? `识别中 ${i + 1}/${files.length}…` : '识别中…'
      const fd = new FormData()
      fd.append('image', files[i])
      const { text } = await api<{ text: string }>('ocr', fd)
      if (text.trim()) texts.push(text.trim())
    }
    if (!texts.length) throw Error('未识别到文字，请重拍或手动输入')
    absorb(texts)
  })
  input.value = ''
}
/** 识别结果按行收进清单：没有小写英文的行默认不勾（多半是界面文字、数字、标题），单词行默认勾上 */
function absorb(texts: string[]) {
  const known = new Set(lines.value.map((l) => l.text))
  if (!lines.value.length && raw.value.trim()) {
    for (const t of raw.value.split('\n')) {
      const s = t.trim()
      if (s && !known.has(s)) {
        known.add(s)
        lines.value.push({ text: s, keep: true })
      }
    }
  }
  for (const t of texts)
    for (const line of t.split('\n')) {
      const s = line.trim()
      if (!s || known.has(s)) continue
      known.add(s)
      lines.value.push({ text: s, keep: looksLikeWord(s) })
    }
  sync()
}
/** 文本区永远等于「勾选的行」，手动改文本区则清单让位（以手输为准） */
function sync() {
  raw.value = lines.value
    .filter((l) => l.keep)
    .map((l) => l.text)
    .join('\n')
}

const LOOKUP_BATCH_SIZE = 1000
async function lookup() {
  const parsed = parseWords(raw.value)
  if (!parsed.length) throw Error('请输入单词')
  if (!target.value && !name.value.trim()) throw Error('请填写词表名称')
  onlyPending.value = false
  editing.value = null
  const found: Draft[] = []
  for (let i = 0; i < parsed.length; i += LOOKUP_BATCH_SIZE) {
    found.push(
      ...(await api<Draft[]>(
        'lookup',
        parsed.slice(i, i + LOOKUP_BATCH_SIZE).map((p) => p.word),
      )),
    )
  }
  items.value = found.map((d, i) =>
    d.meaning
      ? d
      : { ...d, meaning: parsed[i].meaning, source: parsed[i].meaning ? '照片识别' : '待补全' },
  )
}
/** 猜错了就把一条拆回成多个词，不用重新输入 */
function split(i: number) {
  const e = items.value![i],
    words = e.word.split(/\s+/).filter(Boolean)
  if (words.length < 2) return
  items.value!.splice(i, 1, ...words.map((w) => ({ word: w, ipa: '', meaning: '', source: '手动录入' })))
}
/** 一次提交最多 500 条（后端硬上限 1000），超出就分批串行提交，免得粘一整本词表直接报错 */
async function save() {
  const all = (items.value ?? []).filter((e) => e.word.trim())
  if (!all.length) throw Error('没有可保存的词')
  const CHUNK = 500
  let id = target.value,
    added = 0,
    duplicates = 0,
    pending = 0,
    skipped = 0
  for (let i = 0; i < all.length; i += CHUNK) {
    const batch = all.slice(i, i + CHUNK)
    progress.value = all.length > CHUNK ? `保存中 ${i + batch.length}/${all.length}…` : ''
    const v = await api<{
      id: number
      added: number
      duplicates: number
      pending: number
      skipped: number
    }>('import', { listId: id || null, name: id ? '' : name.value, items: batch })
    id = v.id
    added += v.added
    duplicates += v.duplicates
    pending += v.pending
    skipped += v.skipped
  }
  const parts = [`新增 ${added}`]
  if (duplicates) parts.push(`重复 ${duplicates}`)
  if (pending) parts.push(`待补全 ${pending}`)
  if (skipped) parts.push(`跳过空行 ${skipped}`)
  emit('saved', id, parts.join('，'), true)
}
</script>
<template>
  <fieldset :disabled="busy">
    <template v-if="!items"
      ><label class="drop"
        ><Icon name="camera" />拍照或选择照片<small>可多选，每张不超过 12 MB</small
        ><input type="file" accept="image/*" multiple @change="photo"
      /></label>
      <p class="ocr-hint" v-if="ocr && !ocr.english">
        这台电脑只装了中文识别引擎（{{ ocr.engine }}），英文容易认错、漏字。用管理员 PowerShell
        装一次英文语言包即可解决：<code
          >Add-WindowsCapability -Online -Name "Language.OCR~~~en-US~0.0.1.0"</code
        >，装完重启服务。
      </p>
      <div class="ocr-lines" v-if="lines.length">
        <p class="inline-note">
          识别到 {{ lines.length }} 行，勾选的 {{ lines.filter((l) => l.keep).length }} 行会导入
        </p>
        <label class="ocr-line" :class="{ off: !l.keep }" v-for="(l, i) in lines" :key="'l' + i"
          ><input type="checkbox" v-model="l.keep" @change="sync" /><span>{{ l.text }}</span></label
        >
      </div>
      <label
        >粘贴或输入单词<textarea
          v-model="raw"
          @input="lines = []"
          placeholder="每行一个词，短语写在同一行：&#10;according to&#10;as well as&#10;bank, record, harbor"
        ></textarea></label
      ><label
        >目标词表<select v-model="target">
          <option :value="0">＋ 新建词表</option>
          <option v-for="b in books" :key="b.ID" :value="b.ID">{{ b.NAME }}</option>
        </select></label
      ><label v-if="!target">新词表名称<input v-model="name" /></label
      ><button class="primary" @click="run(lookup)">查询并核对</button></template
    ><template v-else>
      <div class="review-count">
        <span
          >共 {{ items.length }} 个词<template v-if="pending"
            >，其中 {{ pending }} 个待补全释义</template
          ></span
        >
        <button
          v-if="pending || onlyPending"
          type="button"
          class="link"
          @click="onlyPending = !onlyPending"
        >
          {{ onlyPending ? '显示全部' : '仅显示待补全' }}
        </button>
      </div>
      <p v-if="onlyPending && !pending && !editing" role="status">释义已全部补齐，可以保存整个词表。</p>
      <div
        class="review"
        v-for="(e, i) in items"
        :key="i"
        v-show="!onlyPending || !e.meaning.trim() || editing === e"
        @input="e.source = '手动录入'"
      >
        <span class="review-no">{{ i + 1 }}</span>
        <div class="review-fields">
          <input aria-label="英文" v-model="e.word" /><input
            aria-label="音标"
            v-model="e.ipa"
            placeholder="音标"
          /><textarea
            aria-label="释义"
            v-model="e.meaning"
            @focus="editing = e"
            @blur="finishEditing(e)"
            placeholder="待补全释义"
          ></textarea>
          <p class="forms" v-if="formsOf(e.exchange)">{{ formsOf(e.exchange) }}</p>
          <div class="review-foot">
            <small>{{ e.source }}</small
            ><span class="review-acts"
              ><button type="button" class="link" v-if="e.word.includes(' ')" @click="split(i)">
                拆成 {{ e.word.split(/\s+/).length }} 个词</button
              ><button type="button" class="link" @click="items!.splice(i, 1)">移除</button></span
            >
          </div>
        </div>
      </div>
      <div class="actions review-actions">
        <button @click="items = null">返回</button
        ><button
          type="button"
          @click="items!.push({ word: '', ipa: '', meaning: '', source: '手动录入' })"
        >
          ＋ 再加一个词</button
        ><button class="primary" @click="run(save)">
          {{ onlyPending ? '保存全部到词表' : '保存到词表' }}
        </button>
      </div></template
    >
  </fieldset>
  <p :role="error ? 'alert' : 'status'">{{ busy ? progress || '处理中…' : error }}</p>
</template>

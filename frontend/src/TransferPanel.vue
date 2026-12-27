<script setup lang="ts">
import { computed, ref } from 'vue'
import Icon from './Icon.vue'
import {
  importNotebookFile,
  previewNotebookFile,
  saveExport,
  type Book,
  type TransferPreview,
  type TransferResult,
} from './api'
import {
  MAX_EXPORT_LISTS,
  buildTargets,
  defaultDecisions,
  duplicateEstimate,
  duplicateForMode,
  exportNotice,
  firstTouchedListId,
  sanitizeExportFile,
  summarizeImport,
  type TransferDecision,
} from './transfer'
const props = defineProps<{ books: Book[]; initialTab?: 'export' | 'import' }>()
const emit = defineEmits<{
  done: [summary: string, listId?: number]
  login: []
  imported: [listId?: number]
}>()
const MAX_FILE = 5 * 1024 * 1024
// 新账号（还没有词表）默认直接进入导入页；调用方也可指定入口页
const tab = ref<'export' | 'import'>(
  props.initialTab ?? (props.books.length ? 'export' : 'import'),
)
const selected = ref<number[]>(props.books.map((b) => b.ID))
const busy = ref(false)
const progress = ref('')
const error = ref('')
const errorStatus = ref(0)
const notice = ref('')
const allChecked = computed(
  () => props.books.length > 0 && props.books.every((b) => selected.value.includes(b.ID)),
)
const selectedWords = computed(() =>
  props.books.filter((b) => selected.value.includes(b.ID)).reduce((n, b) => n + (b.TOTAL || 0), 0),
)
const overExportLimit = computed(() => props.books.length > MAX_EXPORT_LISTS)
const selectionOverLimit = computed(() => selected.value.length > MAX_EXPORT_LISTS)
const fileInput = ref<HTMLInputElement>()
const pickedName = ref('')
const parsedFile = ref<unknown>(null)
const preview = ref<TransferPreview | null>(null)
const result = ref<TransferResult | null>(null)
const decisions = ref<Record<number, TransferDecision>>({})
function clearMessages() {
  error.value = ''
  errorStatus.value = 0
  notice.value = ''
}
function fail(e: unknown) {
  const status = (e as { status?: number }).status ?? 0
  errorStatus.value = status
  if (status === 401) {
    error.value = '登录已失效，请重新登录'
    emit('login')
    return
  }
  error.value = (e as Error).message || '操作失败'
}
function switchTab(next: 'export' | 'import') {
  tab.value = next
  clearMessages()
}
function toggleAll() {
  selected.value = allChecked.value ? [] : props.books.map((b) => b.ID)
}
async function exportTo(ids?: number[]) {
  if (busy.value) return
  clearMessages()
  if (!ids && !props.books.length) {
    error.value = '还没有可导出的词表'
    return
  }
  if (ids && !ids.length) {
    error.value = '请先勾选要导出的词表'
    return
  }
  if (ids && ids.length > MAX_EXPORT_LISTS) {
    error.value = `一次最多导出 ${MAX_EXPORT_LISTS} 个词表，请分批勾选`
    return
  }
  busy.value = true
  progress.value = '正在准备导出文件…'
  try {
    const books = ids ? props.books.filter((b) => ids.includes(b.ID)) : props.books
    const filename = await saveExport(ids)
    notice.value = exportNotice(books, filename)
  } catch (e) {
    fail(e)
  } finally {
    busy.value = false
    progress.value = ''
  }
}
function resetImport() {
  if (fileInput.value) fileInput.value.value = ''
  pickedName.value = ''
  parsedFile.value = null
  preview.value = null
  result.value = null
  decisions.value = {}
  clearMessages()
}
async function pickFile(ev: Event) {
  const input = ev.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  clearMessages()
  preview.value = null
  result.value = null
  parsedFile.value = null
  pickedName.value = file.name
  if (!/\.json$/i.test(file.name)) {
    error.value = '请选择 .json 格式的单词本文件'
    input.value = ''
    return
  }
  if (file.size === 0) {
    error.value = '文件是空的，请选择导出的 .json 文件'
    input.value = ''
    return
  }
  if (file.size > MAX_FILE) {
    error.value = '文件不能超过 5 MB'
    input.value = ''
    return
  }
  busy.value = true
  progress.value = '正在读取并校验文件…'
  try {
    const text = await file.text()
    let data: unknown
    try {
      data = JSON.parse(text)
    } catch {
      throw Object.assign(new Error('文件不是有效的 JSON'), { status: 400 })
    }
    const safe = sanitizeExportFile(data)
    const pv = await previewNotebookFile(safe)
    parsedFile.value = safe
    preview.value = pv
    decisions.value = defaultDecisions(pv)
  } catch (e) {
    fail(e)
    pickedName.value = ''
  } finally {
    busy.value = false
    progress.value = ''
    input.value = ''
  }
}
function setMode(i: number, mode: 'merge' | 'new') {
  decisions.value = { ...decisions.value, [i]: { ...decisions.value[i], mode } }
}
function onNameInput(i: number, ev: Event) {
  const name = (ev.target as HTMLInputElement).value
  decisions.value = { ...decisions.value, [i]: { ...decisions.value[i], name } }
}
function duplicateEstimateFor(l: Parameters<typeof duplicateEstimate>[0], i: number) {
  return duplicateEstimate(l, decisions.value[i])
}
async function confirmImport() {
  if (!preview.value || parsedFile.value == null || busy.value) return
  clearMessages()
  const { targets, error: invalid } = buildTargets(preview.value, decisions.value)
  if (invalid) {
    error.value = invalid
    return
  }
  busy.value = true
  progress.value = '正在导入词表…'
  try {
    result.value = await importNotebookFile(parsedFile.value, targets)
    preview.value = null
    emit('imported', firstTouchedListId(result.value))
  } catch (e) {
    fail(e)
  } finally {
    busy.value = false
    progress.value = ''
  }
}
function finish() {
  const r = result.value
  if (!r) return
  emit('done', summarizeImport(r), firstTouchedListId(r))
}
</script>
<template>
  <div class="transfer">
    <div class="tabs transfer-tabs" role="tablist" aria-label="词表导入导出">
      <button
        type="button"
        role="tab"
        :aria-selected="tab === 'export'"
        :aria-current="tab === 'export' ? 'true' : undefined"
        @click="switchTab('export')"
      >
        导出词表
      </button>
      <button
        type="button"
        role="tab"
        :aria-selected="tab === 'import'"
        :aria-current="tab === 'import' ? 'true' : undefined"
        @click="switchTab('import')"
      >
        导入词表文件
      </button>
    </div>
    <fieldset :disabled="busy">
      <template v-if="tab === 'export'">
        <template v-if="books.length">
          <div class="transfer-head">
            <label class="transfer-all"
              ><input type="checkbox" :checked="allChecked" @change="toggleAll" />全选</label
            >
            <span class="count"
              >已选 {{ selected.length }} / {{ books.length }} 个词表，共 {{ selectedWords }} 个单词</span
            >
          </div>
          <div class="transfer-books">
            <div class="transfer-book" v-for="b in books" :key="b.ID">
              <label
                ><input type="checkbox" :value="b.ID" v-model="selected" /><span>{{ b.NAME }}</span></label
              ><small>{{ b.TOTAL }} 个词</small>
              <button type="button" class="link" @click="exportTo([b.ID])">导出</button>
            </div>
          </div>
          <p v-if="overExportLimit" class="inline-note over-limit" role="status">
            当前有 {{ books.length }} 个词表，单次最多导出 {{ MAX_EXPORT_LISTS }} 个，请分批勾选导出。
          </p>
          <p v-else-if="selectionOverLimit" class="inline-note over-limit" role="status">
            已勾选 {{ selected.length }} 个词表，单次最多导出 {{ MAX_EXPORT_LISTS }} 个，请减少勾选或分批导出。
          </p>
          <div class="actions transfer-actions">
            <button
              type="button"
              :disabled="!selected.length || selectionOverLimit"
              @click="exportTo(selected)"
            >
              导出所选（{{ selected.length }}）
            </button>
            <button type="button" class="primary" :disabled="overExportLimit" @click="exportTo()">
              导出全部（{{ books.length }}）
            </button>
          </div>
          <p class="inline-note">
            导出文件为 .json，只包含词表名和单词学习内容，不含账号、邮箱或密码；可在另一个账号里导入。
          </p>
        </template>
        <div v-else class="transfer-empty">
          <p>还没有可导出的词表。</p>
          <button type="button" @click="switchTab('import')">去导入词表文件</button>
        </div>
      </template>
      <template v-else>
        <template v-if="!preview && !result">
          <label class="drop"
            ><Icon name="upload" />选择单词本文件<small>仅支持本应用导出的 .json 文件，不超过 5 MB</small
            ><input
              ref="fileInput"
              type="file"
              accept=".json,application/json"
              aria-label="选择单词本文件"
              @change="pickFile"
          /></label>
          <p class="inline-note">
            导入前会先校验文件并展示词表数量和内容预览；同名词表可以合并或另存，重复单词默认跳过。
          </p>
        </template>
        <template v-else-if="preview">
          <div class="transfer-head">
            <span>文件：<b>{{ pickedName }}</b></span>
            <span class="count"
              >共 {{ preview.totals.lists }} 个词表，{{ preview.totals.entries }} 个单词<template
                v-if="preview.totals.failed"
              >
                ，其中 {{ preview.totals.failed }} 条格式不完整</template
              ></span
            >
          </div>
          <div class="transfer-preview" v-for="(l, i) in preview.lists" :key="'p' + i">
            <div class="transfer-preview-head">
              <b>{{ l.name }}</b>
              <span class="count"
                >{{ l.entries }} 个词<template v-if="l.simple"> · 简单词 {{ l.simple }}</template
                ><template v-if="l.failed"> · 格式错误 {{ l.failed }} 条将跳过</template
                ><template v-if="duplicateEstimateFor(l, i)"
                  > · 预计重复 {{ duplicateEstimateFor(l, i) }} 个</template
                ></span
              >
            </div>
            <div v-if="l.samples?.length" class="transfer-sample-wrap">
              <span class="transfer-sample-title"
                >单词预览<template v-if="l.valid > l.samples.length"
                  >（前 {{ l.samples.length }} 个，共 {{ l.valid }} 个有效单词）</template
                ><template v-else>（{{ l.samples.length }} 个有效单词）</template></span
              >
              <ul class="transfer-samples" aria-label="单词预览">
                <li v-for="(s, si) in l.samples" :key="'s' + i + '-' + si">
                  <b>{{ s.word }}</b
                  ><span>{{ s.meaning || '（暂无释义）' }}</span>
                </li>
              </ul>
            </div>
            <div v-if="l.exists" class="transfer-choice">
              <label class="pick transfer-pick"
                ><input
                  type="radio"
                  :name="'transfer-mode-' + i"
                  value="merge"
                  :checked="decisions[i]?.mode === 'merge'"
                  @change="setMode(i, 'merge')"
                /><span
                  >合并到同名《{{ l.name }}》<small
                    >当前词表有 {{ l.existingCount }} 个词，预计重复
                    {{ duplicateForMode(l, 'merge') }} 个会跳过<template v-if="l.fileDuplicate"
                      >（其中与现有词表重复 {{ l.sameNameDuplicate }} 个、文件内重复
                      {{ l.fileDuplicate }} 个）</template
                    >，已有释义不被覆盖</small
                  ></span
                ></label
              >
              <label class="pick transfer-pick"
                ><input
                  type="radio"
                  :name="'transfer-mode-' + i"
                  value="new"
                  :checked="decisions[i]?.mode === 'new'"
                  @change="setMode(i, 'new')"
                /><span
                  >另存为新词表<small
                    >不修改现有词表<template v-if="l.fileDuplicate"
                      >，文件内重复 {{ l.fileDuplicate }} 个会跳过</template
                    ></small
                  ></span
                ></label
              >
              <label v-if="decisions[i]?.mode === 'new'"
                >新词表名称<input
                  :value="decisions[i]?.name"
                  maxlength="100"
                  @input="onNameInput(i, $event)" /></label>
            </div>
            <p v-else class="inline-note">
              当前账号没有同名词表，将新建词表「{{ l.name }}」。<template
                v-if="duplicateEstimateFor(l, i)"
              >
                文件内重复 {{ duplicateEstimateFor(l, i) }} 个词会跳过。</template
              >
            </p>
            <p v-if="l.entries && !l.valid" class="inline-note">
              这个词表的 {{ l.entries }} 条词条格式均无效，导入时会全部跳过。
            </p>
            <p v-if="l.entries === 0" class="inline-note">这个词表没有单词，导入后会创建一个空词表。</p>
          </div>
          <div class="actions transfer-actions">
            <button type="button" @click="resetImport">重新选择文件</button>
            <button type="button" class="primary" @click="confirmImport">确认导入</button>
          </div>
        </template>
        <template v-else-if="result">
          <div class="transfer-result">
            <p class="transfer-summary">
              导入完成：新增 <b>{{ result.totals.added }}</b> 个单词，重复跳过
              <b>{{ result.totals.duplicates }}</b
              >，失败 <b>{{ result.totals.failed }}</b>
            </p>
            <div class="transfer-result-row" v-for="(r, i) in result.lists" :key="'r' + i">
              <b>{{ r.name }}</b>
              <span class="count"
                >{{
                  r.action === 'created'
                    ? '新建词表'
                    : r.action === 'merged'
                      ? '合并到已有词表'
                      : '已跳过'
                }}
                · 新增 {{ r.added }} · 重复 {{ r.duplicates }} · 失败 {{ r.failed
                }}<template v-if="r.simple"> · 简单词 {{ r.simple }}</template></span
              >
            </div>
          </div>
          <div class="actions transfer-actions">
            <button type="button" @click="resetImport">继续导入</button>
            <button type="button" class="primary" @click="finish">完成</button>
          </div>
        </template>
      </template>
    </fieldset>
    <p v-if="error" class="flash bad" role="alert">
      {{ error }}
      <button v-if="errorStatus === 401" type="button" class="link" @click="emit('login')">
        去登录
      </button>
    </p>
    <p v-else-if="notice" class="flash" role="status">{{ notice }}</p>
    <p v-if="busy" role="status">{{ progress || '处理中…' }}</p>
  </div>
</template>

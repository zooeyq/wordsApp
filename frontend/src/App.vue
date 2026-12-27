<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import Icon from './Icon.vue'
import AccountPanel from './AccountPanel.vue'
import ImportPanel from './ImportPanel.vue'
import TransferPanel from './TransferPanel.vue'
import { api, entrySimpleKey, saveExport, setEntrySimple, type Book, type Entry, type User } from './api'
import CollectionView from './CollectionView.vue'
import ListView from './ListView.vue'
import SearchView from './SearchView.vue'
import PrintPanel from './PrintPanel.vue'
import { invalidatePrintCache } from './printPlan'
import { useWordList } from './useWordList'
const user = ref<User | null>(null),
  books = ref<Book[]>([]),
  samples = ref<Entry[]>([])

const {
  active,
  page,
  rows,
  listTotal,
  pageNo,
  pagePages,
  home,
  open,
  goPage,
  reload,
  patchSimple,
  lastPage,
} = useWordList(samples)
const printCache = reactive<Partial<Record<number, Entry[]>>>({})
const pendingSimple = ref<string[]>([])
const searchVersion = ref(0)
const transferTab = ref<'export' | 'import'>('export')
const dialog = ref<HTMLDialogElement>(),
  panel = ref(''),
  notice = ref(''),
  name = ref(''),
  query = ref(''),
  edited = ref<Entry>(),
  busy = ref(false),
  bad = ref(false)
const demo = computed(() => ({ ID: 0, NAME: '日常英语', TOTAL: samples.value.length }))
const collection = computed(() => (user.value ? books.value : [demo.value]))
const initial = computed(() => (user.value ? user.value.EMAIL.slice(0, 1).toUpperCase() : ''))
/** 统一的登录失效处理：清理登录态并切到账号面板引导重新登录 */
function authExpired() {
  user.value = null
  books.value = []
  home()
  invalidatePrintCache(printCache)
  show('账号')
  bad.value = true
  notice.value = '登录已失效，请重新登录'
}
function report(e: unknown) {
  if ((e as { status?: number }).status === 401) {
    authExpired()
    return
  }
  bad.value = true
  notice.value = (e as Error).message || '操作失败'
}
async function run(fn: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  notice.value = ''
  bad.value = false
  try {
    await fn()
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
  }
}
async function refresh() {
  books.value = user.value ? await api<Book[]>('lists') : []
}
function toTop() {
  window.scrollTo?.({ top: 0 })
}
async function selectBook(book: Book) {
  await open(book)
  toTop()
}
async function paginate(n: number) {
  await goPage(n)
  toTop()
}
function findWords() {
  page.value = 'find'
  toTop()
}
async function firstBook() {
  home()
  const first = collection.value[0]
  if (first) await selectBook(first)
}
function library() {
  toTop()
  if (active.value) page.value = 'list'
  else page.value = 'home'
}
async function init() {
  home()
  books.value = []
  invalidatePrintCache(printCache)
  try {
    user.value = await api<User>('me')
  } catch (e) {
    if ((e as { status?: number }).status !== 401) throw e
    user.value = null
  }
  samples.value = await api('sample')
  await refresh()
  await firstBook()
}
onMounted(() => run(init))
const printId = ref<number>()
function openPrint(id?: number) {
  printId.value = id
  show('打印')
}
function manageList() {
  if (active.value) {
    name.value = active.value.NAME
    show('管理词表')
  }
}
function editEntry(entry: Entry) {
  edited.value = { ...entry }
  show('编辑单词')
}
function show(which: string) {
  notice.value = ''
  bad.value = false
  panel.value = which
  if (!dialog.value?.open) dialog.value?.showModal()
  dialog.value?.focus()
}
function close() {
  dialog.value?.close()
  panel.value = ''
}
function privatePanel(which: string) {
  name.value = ''
  show(user.value ? which : '账号')
}
/** 打开导入 / 导出面板；新账号或从「导入词表文件」入口进入时直接定位到导入页 */
function openTransfer(tab: 'export' | 'import') {
  transferTab.value = tab
  privatePanel('导入 / 导出词表')
}
async function changed() {
  query.value = ''
  close()
  await run(init)
}
/** 保存后回到这张词表：编辑留在原页，导入跳到末页（新词按 id 升序排在最后） */
async function saved(id: number, message: string, last = false) {
  const was = page.value === 'list' && active.value?.ID === id ? pageNo.value : 1
  invalidatePrintCache(printCache, id)
  close()
  await refresh()
  const book = books.value.find((x) => x.ID === id)
  if (!book) {
    home()
    throw Error('词表不存在')
  }
  await open(book, last ? lastPage(book) : was)
  if (last) toTop()
  bad.value = false
  notice.value = message
}
async function saveName() {
  if (!name.value.trim()) return
  if (panel.value === '新建词表') {
    const v = await api<{ id: number }>('import', { name: name.value, items: [] })
    return saved(v.id, '词表已保存')
  }
  if (!active.value) return
  const id = active.value.ID
  await api('lists/' + id + '/rename', { name: name.value })
  await saved(id, '词表已重命名')
}
async function exportCurrent() {
  if (!active.value) return
  const book = active.value
  const filename = await saveExport([book.ID])
  bad.value = false
  notice.value = `已导出词表「${book.NAME}」：${filename}`
}
async function transferImported(listId?: number) {
  invalidatePrintCache(printCache)
  try {
    await refresh()
    // 导入成功即打开首个导入词表，避免关闭弹窗后仍停留在空白欢迎页
    const target = listId != null ? books.value.find((b) => b.ID === listId) : undefined
    if (target) await open(target)
    else if (active.value) {
      const current = books.value.find((b) => b.ID === active.value!.ID)
      if (current) await open(current, pageNo.value)
      else await firstBook()
    } else await firstBook()
  } catch (e) {
    report(e)
  }
}
async function finishedTransfer(summary: string, listId?: number) {
  invalidatePrintCache(printCache)
  close()
  await refresh()
  const target = listId != null ? books.value.find((b) => b.ID === listId) : undefined
  if (target) await open(target)
  else if (active.value) {
    const current = books.value.find((b) => b.ID === active.value!.ID)
    if (current) await open(current)
    else await firstBook()
  } else await firstBook()
  bad.value = false
  notice.value = summary
}
async function removeBook() {
  if (!active.value || !confirm('删除整张词表及其中的单词？')) return
  const id = active.value.ID
  await api('lists/' + id, undefined, 'DELETE')
  invalidatePrintCache(printCache, id)
  close()
  await refresh()
  await firstBook()
}
async function editWord(remove = false) {
  if (!edited.value || !active.value) return
  const e = edited.value,
    id = active.value.ID
  if (remove && !confirm('从当前词表移除这个词？')) return
  await api(
    'lists/' + id + '/entries/' + e.ID,
    remove ? undefined : { word: e.WORD, ipa: e.IPA, meaning: e.MEANING, exchange: e.EXCHANGE },
    remove ? 'DELETE' : 'PUT',
  )
  await saved(id, remove ? '已移除' : '已保存')
}
async function toggleSimple(entry: Entry, fallbackListId?: number): Promise<boolean> {
  const listId = entry.LID ?? fallbackListId
  if (!user.value || !listId) return false
  const key = entrySimpleKey(entry, listId)
  if (pendingSimple.value.includes(key)) return false
  const nextSimple = !entry.SIMPLE
  pendingSimple.value = [...pendingSimple.value, key]
  notice.value = ''
  bad.value = false
  try {
    await setEntrySimple(listId, entry.ID, nextSimple)
    invalidatePrintCache(printCache, listId)
    patchSimple(listId, entry.ID, nextSimple)
    bad.value = false
    notice.value = nextSimple
      ? `已将「${entry.WORD}」标记为简单词，打印时将排除`
      : `已取消「${entry.WORD}」的简单词标记`
    if (active.value?.ID === listId) {
      try {
        await reload(listId)
      } catch (refreshError) {
        report(refreshError)
      }
    }
    return true
  } catch (e) {
    report(e)
    return false
  } finally {
    pendingSimple.value = pendingSimple.value.filter((k) => k !== key)
  }
}
async function handleSearchToggleSimple(entry: Entry) {
  const ok = await toggleSimple(entry, entry.LID)
  if (ok) searchVersion.value++
}
</script>
<template>
  <header class="mast">
    <div class="bar">
      <button class="brand" aria-label="回到我的词表" @click="library">
        <svg width="37" height="34" viewBox="0 0 40 36" aria-hidden="true">
          <path fill="currentColor" d="M1 6l16 5v23L1 29zM39 6l-16 5v23l16-5z" />
          <path fill="var(--accent)" d="M9 1l11 4 11-4v5l-11 4L9 6zM18 12l2 1 2-1v22h-4z" /></svg
        >词笺
      </button>
      <nav aria-label="主要功能">
        <button :aria-current="page !== 'find' ? 'page' : undefined" @click="library">我的词表</button>
        <button :aria-current="page === 'find' ? 'page' : undefined" @click="findWords">
          <Icon name="search" />查找单词
        </button>
      </nav>
      <button class="account" @click="show('账号')">
        <span v-if="user" class="avatar">{{ initial }}</span
        ><Icon v-else name="user" />{{ user ? '我的账号' : '登录 / 注册' }}
      </button>
    </div>
  </header>
  <main class="stage" :class="{ finding: page === 'find' || !collection.length }">
    <CollectionView
      v-if="page !== 'find'"
      :collection="collection"
      :active-id="active?.ID"
      :busy="busy"
      :logged-in="!!user"
      @open="(book) => run(() => selectBook(book))"
      @create="privatePanel('新建词表')"
      @print="openPrint()"
      @transfer="openTransfer(books.length ? 'export' : 'import')"
    />
    <div class="workspace">
      <p v-if="notice && !panel" class="flash" :class="{ bad }" :role="bad ? 'alert' : 'status'">
        {{ notice }}
      </p>
      <SearchView
        v-if="page === 'find'"
        v-model="query"
        :logged-in="!!user"
        :samples="samples"
        :pending-simple="pendingSimple"
        :refresh-token="searchVersion"
        @error="report"
        @toggle-simple="handleSearchToggleSimple"
      />
      <ListView
        v-else-if="active"
        :key="active.ID"
        :active="active"
        :rows="rows"
        :list-total="listTotal"
        :page-no="pageNo"
        :page-pages="pagePages"
        :busy="busy"
        :pending-simple="pendingSimple"
        @manage="manageList"
        @import-words="privatePanel('导入单词')"
        @print="openPrint(active?.ID)"
        @edit="editEntry"
        @toggle-simple="(entry) => toggleSimple(entry, active?.ID)"
        @paginate="(n) => run(() => paginate(n))"
      />
      <p v-else-if="busy" class="empty" role="status">正在读取词表…</p>
      <section v-else-if="!notice" class="welcome">
        <h1>建立第一张词表</h1>
        <p>拍下书上的单词，或直接粘贴英文。核对释义后就能打印。</p>
        <div class="actions">
          <button class="primary" @click="privatePanel('导入单词')">
            <Icon name="upload" />导入单词</button
          ><button @click="openTransfer('import')">
            <Icon name="transfer" />导入词表文件</button
          ><button @click="privatePanel('新建词表')">新建词表</button>
        </div>
      </section>
    </div>
  </main>
  <dialog
    :data-panel="panel"
    aria-labelledby="dialog-title"
    ref="dialog"
    tabindex="-1"
    @close="panel = ''"
  >
    <div class="dialoghead">
      <h2 id="dialog-title">{{ panel }}</h2>
      <button class="icon-btn" aria-label="关闭" @click="close">
        <Icon name="close" />
      </button>
    </div>
    <div class="dialogbody">
      <p class="flash" :class="{ bad }" v-if="notice" :role="bad ? 'alert' : 'status'">{{ notice }}</p>
      <AccountPanel v-if="panel === '账号'" :user="user" @changed="changed" />
      <ImportPanel
        v-if="panel === '导入单词'"
        :books="books"
        :selected="active?.ID || null"
        @saved="(id, msg, last) => run(() => saved(id, msg, last))"
      />
      <TransferPanel
        v-if="panel === '导入 / 导出词表'"
        :books="books"
        :initial-tab="transferTab"
        @login="authExpired"
        @imported="(id) => transferImported(id)"
        @done="(summary, id) => run(() => finishedTransfer(summary, id))"
      />
      <form v-if="['管理词表', '新建词表'].includes(panel)" @submit.prevent="run(saveName)">
        <label>词表名称<input required maxlength="100" v-model="name" /></label>
        <div class="saved-actions">
          <button class="primary">保存</button
          ><button type="button" v-if="panel === '管理词表'" @click="run(exportCurrent)">
            导出此词表</button
          ><button type="button" class="danger" v-if="panel === '管理词表'" @click="run(removeBook)">
            删除词表
          </button>
        </div>
      </form>
      <form v-if="panel === '编辑单词' && edited" @submit.prevent="run(() => editWord())">
        <label>英文<input required v-model="edited.WORD" /></label>
        <label>音标<input v-model="edited.IPA" /></label>
        <label>中文释义<textarea v-model="edited.MEANING"></textarea></label>
        <div class="saved-actions">
          <button class="primary">保存</button
          ><button type="button" class="danger" @click="run(() => editWord(true))">移出词表</button>
        </div>
      </form>
      <PrintPanel
        v-if="panel === '打印'"
        :collection="collection"
        :samples="samples"
        :selected="printId"
        :cache="printCache"
        @error="report"
        @close="close"
      />
    </div>
  </dialog>
</template>

import { ref, type Ref } from 'vue'
import { api, type Book, type Page, type Entry } from './api'
export const PAGE_SIZE = 100
export function useWordList(samples: Ref<Entry[]>) {
  const rows = ref<Entry[]>([]),
    active = ref<Book | null>(null),
    page = ref<'home' | 'list' | 'find'>('home')
  const listTotal = ref(0),
    pageNo = ref(1),
    pagePages = ref(1)
  let loadSeq = 0

  function home() {
    loadSeq++
    page.value = 'home'
    active.value = null
    resetPage()
  }
  function resetPage() {
    rows.value = []
    listTotal.value = 0
    pageNo.value = 1
    pagePages.value = 1
  }
  async function loadPage(b: Book, n = 1) {
    const seq = ++loadSeq
    if (!b.ID) {
      const total = samples.value.length,
        pages = Math.max(1, Math.ceil(total / PAGE_SIZE)),
        cur = Math.min(Math.max(1, n), pages)
      rows.value = samples.value.slice((cur - 1) * PAGE_SIZE, cur * PAGE_SIZE)
      listTotal.value = total
      pageNo.value = cur
      pagePages.value = pages
      return
    }
    const r = await api<Page>('lists/' + b.ID + '?page=' + n + '&size=' + PAGE_SIZE)
    if (seq !== loadSeq || active.value?.ID !== b.ID) return
    rows.value = r.items
    listTotal.value = r.total
    pageNo.value = r.page
    pagePages.value = r.pages
  }
  async function open(b: Book, n = 1) {
    active.value = b
    page.value = 'list'
    resetPage()
    listTotal.value = b.TOTAL
    await loadPage(b, n)
  }
  async function goPage(n: number) {
    if (!active.value || n < 1 || n > pagePages.value) return
    await loadPage(active.value, n)
  }
  async function reload(listId?: number) {
    if (!active.value || !active.value.ID) return
    if (listId != null && active.value.ID !== listId) return
    await loadPage(active.value, pageNo.value)
  }
  function patchSimple(listId: number, entryId: number, simple: boolean) {
    if (active.value?.ID !== listId) return
    rows.value = rows.value.map((row) => (row.ID === entryId ? { ...row, SIMPLE: simple } : row))
  }

  function lastPage(book: Book) {
    return Math.max(1, Math.ceil(book.TOTAL / PAGE_SIZE))
  }
  return {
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
  }
}

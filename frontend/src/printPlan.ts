import type { Book, Entry } from './api'
export const MODES = [
  { key: 'zh', label: '中译英', hint: '只印中文释义' },
  { key: 'en', label: '英译中', hint: '只印英文单词' },
  { key: 'pair', label: '单词 + 释义', hint: '仅印英文单词和中文释义' },
  { key: 'all', label: '完整词表', hint: '单词 + 音标 + 释义 + 变形' },
] as const
export type PrintMode = (typeof MODES)[number]['key']

// 一份内容可能跨好几页，实际分页由浏览器按纸张和字体决定。
export function planPrint(books: Book[], modes: PrintMode[], rows: Partial<Record<number, Entry[]>>) {
  const sheets: { key: string; name: string; mode: PrintMode; items: Entry[] }[] = []
  let skipped = 0
  let ready = true
  for (const book of books) {
    const items = rows[book.ID]
    if (!items) {
      ready = false
      continue
    }
    if (!items.length) {
      skipped++
      continue
    }
    for (const { key } of MODES) {
      if (modes.includes(key))
        sheets.push({ key: book.ID + '-' + key, name: book.NAME, mode: key, items })
    }
  }
  return { sheets, skipped, ready }
}

export function invalidatePrintCache(cache: Partial<Record<number, Entry[]>>, listId?: number) {
  if (listId != null) {
    delete cache[listId]
    return
  }
  for (const key of Object.keys(cache)) delete cache[Number(key)]
}

export function bookPrintHint(book: Book, cachedItems?: Entry[]) {
  if (!cachedItems) return `${book.TOTAL} 个词`
  if (!cachedItems.length && book.TOTAL > 0) return `0 / ${book.TOTAL} 可打印（全为简单词）`
  if (cachedItems.length < book.TOTAL) return `可打印 ${cachedItems.length} / ${book.TOTAL} 个词`
  return `${book.TOTAL} 个词`
}

export function summarizePrint(
  pickedLists: Book[],
  modes: PrintMode[],
  rows: Partial<Record<number, Entry[]>>,
  plan: ReturnType<typeof planPrint>,
  loading: boolean,
) {
  if (loading || !plan.ready) {
    return { summary: '正在读取词表…', emptyReason: '', printableCount: 0, excludedCount: 0 }
  }
  if (!pickedLists.length || !modes.length) {
    return { summary: '先选词表和打印内容', emptyReason: '', printableCount: 0, excludedCount: 0 }
  }
  let printableCount = 0
  let excludedCount = 0
  let hasNonEmptySource = false
  for (const book of pickedLists) {
    const items = rows[book.ID] ?? []
    const total = book.TOTAL ?? items.length
    printableCount += items.length
    if (total > 0) hasNonEmptySource = true
    if (total > items.length) excludedCount += total - items.length
  }
  if (!plan.sheets.length) {
    if (hasNonEmptySource) {
      return {
        summary: '无可打印词条（所选词表均已标记为简单词），请取消部分标记或选择其他词表',
        emptyReason: '所选词表的单词均已标记为简单词，打印时已全部排除。可取消部分简单词标记或选择其他词表。',
        printableCount: 0,
        excludedCount,
      }
    }
    return {
      summary: '所选词表均为空，请选择有单词的词表',
      emptyReason: '所选词表暂无单词，请先导入单词或选择其他词表。',
      printableCount: 0,
      excludedCount: 0,
    }
  }
  const skipped = plan.skipped
  const skippedNote = skipped ? '（已跳过 ' + skipped + ' 个无可打印词条的词表）' : ''
  const excludedNote = excludedCount > 0 ? ' · 已排除 ' + excludedCount + ' 个简单词' : ''
  const summary =
    'A4 纵向 · 共 ' +
    plan.sheets.length +
    ' 份 · ' +
    (pickedLists.length - skipped) +
    ' 个词表 × ' +
    modes.length +
    ' 种内容' +
    excludedNote +
    skippedNote
  return { summary, emptyReason: '', printableCount, excludedCount }
}

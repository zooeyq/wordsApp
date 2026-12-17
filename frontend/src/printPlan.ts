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

export interface User {
  ID: number
  EMAIL: string
  ADMIN: boolean
}
export interface Book {
  ID: number
  NAME: string
  TOTAL: number
}
export interface Entry {
  ID: number
  LID?: number
  WORD: string
  IPA: string
  MEANING: string
  SOURCE: string
  EXCHANGE?: string
  NAME?: string
  SIMPLE?: boolean
}
export function entrySimpleKey(entry: Pick<Entry, 'ID' | 'LID'>, fallbackListId?: number) {
  return `${entry.LID ?? fallbackListId ?? 0}:${entry.ID}`
}
export function setEntrySimple(listId: number, entryId: number, simple: boolean) {
  return api<void>(`lists/${listId}/entries/${entryId}/simple`, { simple }, 'PUT')
}
export interface Draft {
  word: string
  ipa: string
  meaning: string
  source: string
  exchange?: string
}
/** GET /api/lists/{id} 的分页结果；size=0 表示「整本一次拉完」（打印用） */
export interface Page {
  total: number
  page: number
  size: number
  pages: number
  items: Entry[]
}
/** GET /api/search 的结果：total 是全部命中数，items 最多 300 条（shown = items.length） */
export interface Search {
  total: number
  shown: number
  items: Entry[]
}
/** 导入预览中的单词样例：有效单词及中文释义 */
export interface TransferSample {
  word: string
  meaning: string
}
/** 导出的单词本文件（v1）：只包含词表名和词条学习内容，不含账号身份或内部 ID */
export interface TransferListPreview {
  name: string
  entries: number
  valid: number
  failed: number
  simple: number
  exists: boolean
  existingCount: number
  sameNameDuplicate: number
  fileDuplicate: number
  suggestedNewName: string
  samples: TransferSample[]
}
export interface TransferPreview {
  format: string
  version: number
  lists: TransferListPreview[]
  totals: { lists: number; entries: number; valid: number; failed: number; simple: number }
}
export interface TransferTarget {
  index: number
  mode: 'merge' | 'new'
  name?: string
}
export interface TransferListResult {
  name: string
  action: 'created' | 'merged' | 'skipped'
  listId: number | null
  added: number
  duplicates: number
  failed: number
  simple: number
}
export interface TransferResult {
  lists: TransferListResult[]
  totals: { lists: number; added: number; duplicates: number; failed: number }
}
/** 下载导出文件；失败时尽量解析后端的中文 message */
export async function saveExport(ids?: number[]): Promise<string> {
  const query = ids && ids.length ? '?ids=' + ids.map((id) => encodeURIComponent(String(id))).join(',') : ''
  const response = await fetch('/api/lists/export' + query, { credentials: 'same-origin' })
  if (!response.ok) {
    const text = await response.text()
    let message = '导出失败（' + response.status + '）'
    try {
      message = JSON.parse(text).message || message
    } catch {}
    throw Object.assign(new Error(message), { status: response.status })
  }
  const blob = await response.blob()
  const disposition = response.headers.get('Content-Disposition') || ''
  const match = /filename="?([^";]+)"?/i.exec(disposition)
  const filename = match ? match[1] : 'wordsapp-notebooks.json'
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  return filename
}
export function previewNotebookFile(file: unknown) {
  return api<TransferPreview>('lists/import/preview', file, 'POST')
}
export function importNotebookFile(file: unknown, targets: TransferTarget[]) {
  return api<TransferResult>('lists/import', { file, targets }, 'POST')
}
export async function api<T = void>(
  path: string,
  data?: unknown,
  method = data === undefined ? 'GET' : 'POST',
): Promise<T> {
  const form = data instanceof FormData
  const response = await fetch('/api/' + path, {
    method,
    credentials: 'same-origin',
    headers: form ? {} : { 'Content-Type': 'application/json' },
    body: data === undefined ? undefined : form ? data : JSON.stringify(data),
  })
  const text = await response.text()
  if (!response.ok) {
    let message = '服务请求失败（' + response.status + '）'
    try {
      message = JSON.parse(text).message || message
    } catch {}
    throw Object.assign(new Error(message), { status: response.status })
  }
  return (text ? JSON.parse(text) : undefined) as T
}
/** ECDICT 的词形变化：p 过去式 / d 过去分词 / i 现在分词 / 3 三单 / s 复数 / r 比较级 / t 最高级 */
const FORM_ORDER: [string, string][] = [
  ['p', '过去式'],
  ['d', '过去分词'],
  ['i', '现在分词'],
  ['3', '三单'],
  ['s', '复数'],
  ['r', '比较级'],
  ['t', '最高级'],
]
/** "i:going/p:went/d:gone/3:goes" → "过去式 went · 过去分词 gone · 现在分词 going · 三单 goes"；规则动词的过去式与过去分词相同，合并成一条 */
export function formsOf(exchange?: string | null): string {
  if (!exchange) return ''
  const seen: Record<string, string> = {}
  for (const part of exchange.split('/')) {
    const at = part.indexOf(':')
    if (at < 1) continue
    const key = part.slice(0, at),
      value = part
        .slice(at + 1)
        .replace(/,/g, ' / ')
        .trim()
    if (value && !seen[key] && FORM_ORDER.some(([k]) => k === key)) seen[key] = value
  }
  const out: string[] = []
  for (const [key, label] of FORM_ORDER) {
    if (!seen[key]) continue
    if (key === 'd' && seen.p === seen.d) continue
    out.push(`${key === 'p' && seen.p === seen.d ? '过去式 / 过去分词' : label} ${seen[key]}`)
  }
  return out.join(' · ')
}

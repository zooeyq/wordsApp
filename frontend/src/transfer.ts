import type { TransferListPreview, TransferPreview, TransferResult, TransferTarget } from './api'
export interface TransferDecision {
  mode: 'merge' | 'new'
  name: string
}
export const MAX_EXPORT_LISTS = 100
const ENTRY_FIELDS = ['word', 'ipa', 'meaning', 'exchange', 'source', 'simple'] as const
/** 前端只按白名单提取字段再发给服务端，不把原始对象整体透传（服务端仍会再次完整校验） */
export function sanitizeExportFile(data: unknown): unknown {
  if (!data || typeof data !== 'object' || Array.isArray(data)) return data
  const raw = data as Record<string, unknown>
  const out: Record<string, unknown> = {}
  if ('format' in raw) out.format = raw.format
  if ('version' in raw) out.version = raw.version
  if (Array.isArray(raw.lists)) {
    out.lists = raw.lists.map((item) => {
      if (!item || typeof item !== 'object' || Array.isArray(item)) return item
      const listRaw = item as Record<string, unknown>
      const list: Record<string, unknown> = {}
      if ('name' in listRaw) list.name = listRaw.name
      if (Array.isArray(listRaw.entries)) {
        list.entries = listRaw.entries.map((item) => {
          if (!item || typeof item !== 'object' || Array.isArray(item)) return item
          const entryRaw = item as Record<string, unknown>
          const entry: Record<string, unknown> = {}
          for (const key of ENTRY_FIELDS) if (key in entryRaw) entry[key] = entryRaw[key]
          return entry
        })
      } else if ('entries' in listRaw) {
        list.entries = listRaw.entries
      }
      return list
    })
  } else if ('lists' in raw) {
    out.lists = raw.lists
  }
  return out
}
/** 预览后的默认方案：同名默认合并，不同名默认新建（名称用服务端建议的唯一名称） */
export function defaultDecisions(preview: TransferPreview): Record<number, TransferDecision> {
  const out: Record<number, TransferDecision> = {}
  preview.lists.forEach((l, i) => {
    out[i] = l.exists
      ? { mode: 'merge', name: l.suggestedNewName }
      : { mode: 'new', name: l.suggestedNewName || l.name }
  })
  return out
}
/**
 * 按处理方式计算预计因重复被跳过的词数，与服务端实际导入口径一致：
 * 合并 = 与同名现有词表重复的词 + 文件内重复的词；另存只跳文件内重复的词。
 */
export function duplicateForMode(list: TransferListPreview, mode: 'merge' | 'new'): number {
  return mode === 'merge' ? list.sameNameDuplicate + list.fileDuplicate : list.fileDuplicate
}
/** 预计会因重复被跳过的词数：合并时包含与同名现有词表重复的词，另存时只算文件内重复 */
export function duplicateEstimate(
  list: TransferListPreview,
  decision?: TransferDecision,
): number {
  return duplicateForMode(list, decision?.mode === 'merge' ? 'merge' : 'new')
}
export function buildTargets(
  preview: TransferPreview,
  decisions: Record<number, TransferDecision>,
): { targets: TransferTarget[]; error: string } {
  const targets: TransferTarget[] = []
  for (let i = 0; i < preview.lists.length; i++) {
    const decision = decisions[i]
    if (!decision) return { targets: [], error: '导入方案不完整，请重新选择文件' }
    if (decision.mode === 'merge') {
      targets.push({ index: i, mode: 'merge' })
      continue
    }
    const name = decision.name.trim()
    if (!name) return { targets: [], error: '请填写新词表名称' }
    if (name.length > 100) return { targets: [], error: '新词表名称不能超过 100 个字' }
    targets.push({ index: i, mode: 'new', name })
  }
  return { targets, error: '' }
}
export function summarizeImport(result: TransferResult): string {
  return [
    `导入完成：新增 ${result.totals.added} 个单词`,
    `重复跳过 ${result.totals.duplicates}`,
    `失败 ${result.totals.failed}`,
  ].join('，')
}
export function firstTouchedListId(result: TransferResult): number | undefined {
  return result.lists.find((l) => l.listId != null)?.listId ?? undefined
}
export function exportNotice(books: { TOTAL?: number }[], filename: string): string {
  const words = books.reduce((n, b) => n + (b.TOTAL || 0), 0)
  return `已导出 ${books.length} 个词表、${words} 个单词：${filename}`
}

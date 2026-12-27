import test from 'node:test'
import assert from 'node:assert/strict'
import { bookPrintHint, invalidatePrintCache, planPrint, summarizePrint } from '../src/printPlan.ts'
const books = [
  { ID: 1, NAME: 'A', TOTAL: 2 },
  { ID: 2, NAME: 'B', TOTAL: 3 },
]
const entries = [{ WORD: 'harbour', MEANING: '港口' }]
test('同一空词表只统计一次，按固定模式顺序输出', () => {
  const result = planPrint(books, ['en', 'zh'], { 1: [], 2: entries })
  assert.equal(result.skipped, 1)
  assert.deepEqual(
    result.sheets.map((s) => s.key),
    ['2-zh', '2-en'],
  )
  assert.equal(result.ready, true)
})
test('尚未读取的词表不能视作空词表', () => {
  const result = planPrint(books, ['all'], { 1: entries })
  assert.equal(result.skipped, 0)
  assert.equal(result.ready, false)
})
test('单词和释义可以单独打印，也可以和练习、完整词表分份批量打印', () => {
  const rows = { 1: entries, 2: [{ WORD: 'apple', MEANING: '苹果' }] }
  const single = planPrint([books[0]], ['pair'], rows)
  assert.deepEqual(single.sheets, [{ key: '1-pair', name: 'A', mode: 'pair', items: entries }])
  const batch = planPrint(books, ['all', 'pair', 'zh'], rows)
  assert.deepEqual(
    batch.sheets.map((s) => s.key),
    ['1-zh', '1-pair', '1-all', '2-zh', '2-pair', '2-all'],
  )
})
test('未选择模式或只有空词表时不生成打印内容', () => {
  assert.equal(planPrint(books, [], { 1: entries, 2: entries }).sheets.length, 0)
  assert.equal(planPrint(books, ['zh'], { 1: [], 2: [] }).sheets.length, 0)
})
test('更新简单词后仅清除对应词表的打印缓存，或全量清空缓存', () => {
  const cache = { 1: entries, 2: [{ WORD: 'apple', MEANING: '苹果' }] }
  invalidatePrintCache(cache, 1)
  assert.equal(cache[1], undefined)
  assert.equal(cache[2].length, 1)
  invalidatePrintCache(cache)
  assert.deepEqual(cache, {})
})
test('全部标记为简单词时提示无可打印词条，部分排除时显示排除数量', () => {
  const allSimpleBook = [{ ID: 1, NAME: 'A', TOTAL: 2 }]
  const emptyPlan = planPrint(allSimpleBook, ['zh'], { 1: [] })
  const allSimpleInfo = summarizePrint(allSimpleBook, ['zh'], { 1: [] }, emptyPlan, false)
  assert.match(allSimpleInfo.summary, /无可打印词条/)
  assert.match(allSimpleInfo.emptyReason, /均已标记为简单词/)
  assert.equal(allSimpleInfo.excludedCount, 2)
  assert.equal(bookPrintHint(allSimpleBook[0], []), '0 / 2 可打印（全为简单词）')

  const trulyEmptyBook = [{ ID: 3, NAME: 'C', TOTAL: 0 }]
  const trulyEmptyPlan = planPrint(trulyEmptyBook, ['zh'], { 3: [] })
  const trulyEmptyInfo = summarizePrint(trulyEmptyBook, ['zh'], { 3: [] }, trulyEmptyPlan, false)
  assert.match(trulyEmptyInfo.summary, /所选词表均为空/)
  assert.match(trulyEmptyInfo.emptyReason, /暂无单词/)

  const mixedRows = { 1: [], 2: entries }
  const mixedPlan = planPrint(books, ['zh'], mixedRows)
  const mixedInfo = summarizePrint(books, ['zh'], mixedRows, mixedPlan, false)
  assert.equal(mixedInfo.emptyReason, '')
  assert.equal(mixedInfo.printableCount, 1)
  assert.equal(mixedInfo.excludedCount, 4)
  assert.match(mixedInfo.summary, /已排除 4 个简单词/)
  assert.match(mixedInfo.summary, /已跳过 1 个无可打印词条的词表/)
  assert.equal(bookPrintHint(books[1], entries), '可打印 1 / 3 个词')
  assert.equal(bookPrintHint(books[1]), '3 个词')
})

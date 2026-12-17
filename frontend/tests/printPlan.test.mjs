import test from 'node:test'
import assert from 'node:assert/strict'
import { planPrint } from '../src/printPlan.ts'
const books = [
  { ID: 1, NAME: 'A' },
  { ID: 2, NAME: 'B' },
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

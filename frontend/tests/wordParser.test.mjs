import test from 'node:test'
import assert from 'node:assert/strict'
import { looksLikeWord, parseWords } from '../src/wordParser.ts'

test('两种括号都保留完整拼写和中文释义', () => {
  for (const word of ['harbo(u)r', 'harbo（u）r']) {
    assert.ok(looksLikeWord(word))
    assert.deepEqual(parseWords(word + ' 港口'), [
      { word: 'harbor', meaning: '港口' },
      { word: 'harbour', meaning: '港口' },
    ])
  }
})
test('保留短语，移除编号和分隔符', () => {
  assert.deepEqual(
    parseWords('1. according to\nas well as, bank').map((item) => item.word),
    ['according to', 'as well as', 'bank'],
  )
})
test('照片中的时间与标题默认不勾选', () => {
  for (const value of ['15:00', 'CET', 'ooo']) assert.equal(looksLikeWord(value), false)
})

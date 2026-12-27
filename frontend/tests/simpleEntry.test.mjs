import test from 'node:test'
import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { ref } from 'vue'
import { entrySimpleKey, setEntrySimple } from '../src/api.ts'

registerHooks({
  resolve(specifier, context, nextResolve) {
    try {
      return nextResolve(specifier, context)
    } catch (err) {
      if (specifier.startsWith('./') && !specifier.endsWith('.ts')) {
        return nextResolve(specifier + '.ts', context)
      }
      throw err
    }
  },
})

const { useWordList } = await import('../src/useWordList.ts')

test('entrySimpleKey 优先使用词条自身 LID，其次使用回退词表 ID', () => {
  assert.equal(entrySimpleKey({ ID: 12, LID: 3 }, 9), '3:12')
  assert.equal(entrySimpleKey({ ID: 12 }, 9), '9:12')
})

test('setEntrySimple 发送 PUT 布尔载荷并处理 200 空正文', async () => {
  const calls = []
  const originalFetch = globalThis.fetch
  globalThis.fetch = async (url, init) => {
    calls.push({ url, init })
    return new Response('', { status: 200 })
  }
  try {
    const res1 = await setEntrySimple(1, 12, true)
    const res2 = await setEntrySimple(1, 12, false)
    assert.equal(res1, undefined)
    assert.equal(res2, undefined)
    assert.equal(calls.length, 2)
    assert.equal(calls[0].url, '/api/lists/1/entries/12/simple')
    assert.equal(calls[0].init.method, 'PUT')
    assert.equal(calls[0].init.credentials, 'same-origin')
    assert.deepEqual(calls[0].init.headers, { 'Content-Type': 'application/json' })
    assert.equal(calls[0].init.body, '{"simple":true}')
    assert.equal(calls[1].init.body, '{"simple":false}')
  } finally {
    globalThis.fetch = originalFetch
  }
})

test('setEntrySimple 在后端报错时透出错误消息与状态码', async () => {
  const originalFetch = globalThis.fetch
  globalThis.fetch = async () =>
    new Response(JSON.stringify({ message: '词条不存在' }), {
      status: 404,
      headers: { 'Content-Type': 'application/json' },
    })
  try {
    await assert.rejects(
      () => setEntrySimple(1, 999, true),
      (err) => err instanceof Error && err.message === '词条不存在' && err.status === 404,
    )
  } finally {
    globalThis.fetch = originalFetch
  }
})

test('useWordList 的 patchSimple 与 reload 同步当前词表并忽略过期响应', async () => {
  const originalFetch = globalThis.fetch
  let call = 0
  const resolvers = []
  globalThis.fetch = (url) => {
    call++
    if (call === 1) {
      return Promise.resolve(
        new Response(
          JSON.stringify({
            total: 2,
            page: 1,
            size: 100,
            pages: 1,
            items: [
              { ID: 10, LID: 5, WORD: 'apple', IPA: '', MEANING: '苹果', SOURCE: 'ECDICT', SIMPLE: false },
              { ID: 11, LID: 5, WORD: 'harbor', IPA: '', MEANING: '港口', SOURCE: 'ECDICT', SIMPLE: false },
            ],
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        ),
      )
    }
    return new Promise((resolve) => {
      resolvers.push({ url, resolve })
    })
  }
  try {
    const wl = useWordList(ref([]))
    await wl.open({ ID: 5, NAME: 'Unit 1', TOTAL: 2 }, 1)
    assert.equal(wl.rows.value[0].SIMPLE, false)

    wl.patchSimple(5, 10, true)
    assert.equal(wl.rows.value[0].SIMPLE, true)
    assert.equal(wl.rows.value[1].SIMPLE, false)

    // Trigger two overlapping reloads; resolve newer first, older second
    const pOld = wl.reload(5)
    const pNew = wl.reload(5)
    assert.equal(resolvers.length, 2)

    resolvers[1].resolve(
      new Response(
        JSON.stringify({
          total: 2,
          page: 1,
          size: 100,
          pages: 1,
          items: [
            { ID: 10, LID: 5, WORD: 'apple', IPA: '', MEANING: '苹果', SOURCE: 'ECDICT', SIMPLE: true },
            { ID: 11, LID: 5, WORD: 'harbor', IPA: '', MEANING: '港口', SOURCE: 'ECDICT', SIMPLE: true },
          ],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )
    await pNew
    assert.equal(wl.rows.value[1].SIMPLE, true)

    resolvers[0].resolve(
      new Response(
        JSON.stringify({
          total: 2,
          page: 1,
          size: 100,
          pages: 1,
          items: [
            { ID: 10, LID: 5, WORD: 'apple', IPA: '', MEANING: '苹果', SOURCE: 'ECDICT', SIMPLE: true },
            { ID: 11, LID: 5, WORD: 'harbor', IPA: '', MEANING: '港口', SOURCE: 'ECDICT', SIMPLE: false },
          ],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )
    await pOld
    // Stale response must not overwrite newer state
    assert.equal(wl.rows.value[1].SIMPLE, true)
  } finally {
    globalThis.fetch = originalFetch
  }
})

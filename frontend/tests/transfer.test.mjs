import test from 'node:test'
import assert from 'node:assert/strict'
import {
  buildTargets,
  defaultDecisions,
  duplicateEstimate,
  duplicateForMode,
  exportNotice,
  firstTouchedListId,
  sanitizeExportFile,
  summarizeImport,
} from '../src/transfer.ts'

const preview = {
  format: 'wordsapp-notebook',
  version: 1,
  lists: [
    {
      name: '核心词',
      entries: 3,
      valid: 3,
      failed: 0,
      simple: 1,
      exists: true,
      existingCount: 2,
      sameNameDuplicate: 1,
      fileDuplicate: 1,
      suggestedNewName: '核心词（2）',
      samples: [
        { word: 'adapt', meaning: '适应' },
        { word: 'harbor', meaning: '港口' },
      ],
    },
    {
      name: '新词表',
      entries: 0,
      valid: 0,
      failed: 0,
      simple: 0,
      exists: false,
      existingCount: 0,
      sameNameDuplicate: 0,
      fileDuplicate: 0,
      suggestedNewName: '新词表',
      samples: [],
    },
  ],
  totals: { lists: 2, entries: 3, valid: 3, failed: 0, simple: 1 },
}

test('同名默认合并，不同名默认新建并使用建议名称', () => {
  const decisions = defaultDecisions(preview)
  assert.deepEqual(decisions[0], { mode: 'merge', name: '核心词（2）' })
  assert.deepEqual(decisions[1], { mode: 'new', name: '新词表' })
})

test('重复数量：合并计入同名词表重复，另存只算文件内重复', () => {
  assert.equal(duplicateEstimate(preview.lists[0], { mode: 'merge', name: '' }), 2)
  assert.equal(duplicateEstimate(preview.lists[0], { mode: 'new', name: '核心词副本' }), 1)
  assert.equal(duplicateEstimate(preview.lists[1], { mode: 'new', name: '新词表' }), 0)
  // 与具体模式一一对应，供预览界面分别展示两种选择的预计重复数
  assert.equal(duplicateForMode(preview.lists[0], 'merge'), 2)
  assert.equal(duplicateForMode(preview.lists[0], 'new'), 1)
  assert.equal(duplicateForMode(preview.lists[1], 'merge'), 0)
  assert.equal(duplicateForMode(preview.lists[1], 'new'), 0)
})

test('导入目标校验：名称必填且不超过 100 字，合并不带名称', () => {
  const ok = buildTargets(preview, {
    0: { mode: 'merge', name: '忽略' },
    1: { mode: 'new', name: '  新词表  ' },
  })
  assert.equal(ok.error, '')
  assert.deepEqual(ok.targets, [
    { index: 0, mode: 'merge' },
    { index: 1, mode: 'new', name: '新词表' },
  ])

  const blank = buildTargets(preview, {
    0: { mode: 'merge', name: '' },
    1: { mode: 'new', name: '   ' },
  })
  assert.equal(blank.error, '请填写新词表名称')
  assert.deepEqual(blank.targets, [])

  const long = buildTargets(preview, {
    0: { mode: 'new', name: 'a'.repeat(101) },
    1: { mode: 'new', name: '新词表' },
  })
  assert.equal(long.error, '新词表名称不能超过 100 个字')

  const missing = buildTargets(preview, { 0: { mode: 'merge', name: '' } })
  assert.equal(missing.error, '导入方案不完整，请重新选择文件')
})

test('导入完成摘要与首个导入词表', () => {
  const result = {
    lists: [
      { name: '空表', action: 'skipped', listId: null, added: 0, duplicates: 0, failed: 2, simple: 0 },
      { name: '核心词', action: 'merged', listId: 7, added: 1, duplicates: 1, failed: 0, simple: 1 },
    ],
    totals: { lists: 2, added: 1, duplicates: 1, failed: 2 },
  }
  assert.equal(summarizeImport(result), '导入完成：新增 1 个单词，重复跳过 1，失败 2')
  assert.equal(firstTouchedListId(result), 7)
  assert.equal(firstTouchedListId({ lists: [], totals: { lists: 0, added: 0, duplicates: 0, failed: 0 } }), undefined)
})

test('导出提示包含词表数与单词数', () => {
  assert.equal(
    exportNotice([{ TOTAL: 2 }, { TOTAL: 3 }], 'wordsapp-notebooks.json'),
    '已导出 2 个词表、5 个单词：wordsapp-notebooks.json',
  )
})

test('前端只按白名单提取导出字段，不透传账号或内部标识，保留无效值交给服务端校验', () => {
  const dirty = {
    format: 'wordsapp-notebook',
    version: 1,
    uid: 99,
    email: 'a@example.com',
    lists: [
      {
        id: 3,
        listId: 3,
        name: '核心词',
        entries: [
          {
            id: 12,
            lid: 3,
            word: 'adapt',
            ipa: '/əˈdæpt/',
            meaning: '适应',
            exchange: 'd:adapted',
            source: '手动录入',
            simple: true,
            uid: 99,
          },
          { word: 123, simple: 'yes', email: 'leak@example.com' },
          'bad-entry',
        ],
      },
    ],
  }
  assert.deepEqual(sanitizeExportFile(dirty), {
    format: 'wordsapp-notebook',
    version: 1,
    lists: [
      {
        name: '核心词',
        entries: [
          {
            word: 'adapt',
            ipa: '/əˈdæpt/',
            meaning: '适应',
            exchange: 'd:adapted',
            source: '手动录入',
            simple: true,
          },
          { word: 123, simple: 'yes' },
          'bad-entry',
        ],
      },
    ],
  })
  // 非对象输入保持原样，交给服务端返回明确的 400
  assert.deepEqual(sanitizeExportFile([1, 2]), [1, 2])
  assert.equal(sanitizeExportFile(null), null)
})

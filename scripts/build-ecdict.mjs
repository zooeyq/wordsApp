// 把 ECDICT 的 ecdict.csv 压成「每词一行」的 TSV / SQL，供 data/lexicon 表使用。
// ECDICT: https://github.com/skywind3000/ECDICT （MIT License, Copyright (c) 2025 Linwei）
//
// 用法：
//   node scripts/build-ecdict.mjs [--csv data/ecdict.csv] [--out data/lexicon.tsv]
//                                 [--sql data/lexicon.sql] [--tag cet4] [--cmu data/cmudict.dict]
//
// CSV 字段：word,phonetic,definition,translation,pos,collins,oxford,tag,bnc,frq,exchange,detail,audio
// --cmu：可选，用 CMUdict 给 ECDICT 里没音标的单词补音标（ARPAbet→IPA，只补单词、不动短语）。
//        CMUdict: https://github.com/cmusphinx/cmudict （BSD-2, Copyright (C) 1993-2015 CMU）
import {readFileSync, createWriteStream} from 'node:fs'

/** 应用启动时会把 sample.tsv 的 16 个示例词种进 lexicon（source=内置示例），
    这些词已经有了人工校对的音标与释义，导入时要跳过，否则主键冲突。 */
const seeded = new Set()
try {
  for (const line of readFileSync('src/main/resources/sample.tsv', 'utf8').split(/\r?\n/)) {
    const w = (line.split('\t')[0] || '').trim()
    if (w) seeded.add(w.toLowerCase())
  }
} catch { /* 样例表不存在就不跳过 */ }

const args = process.argv.slice(2)
const argOf = (flag, dflt) => { const i = args.indexOf(flag); return i >= 0 ? args[i + 1] : dflt }
const csv = argOf('--csv', 'data/ecdict.csv')
const out = argOf('--out', 'data/lexicon.tsv')
const sqlOut = argOf('--sql', 'data/lexicon.sql')
const tagFilter = argOf('--tag', '')
const cmuPath = argOf('--cmu', '')

/** 解析 RFC4180 CSV（支持引号、"" 转义、字段内换行），返回行数组（每行是字段数组） */
function parseCsv(text) {
  const rows = []
  let row = [], field = '', quoted = false
  for (let i = 0; i < text.length; i++) {
    const c = text[i]
    if (quoted) {
      if (c === '"') {
        if (text[i + 1] === '"') { field += '"'; i++ }
        else quoted = false
      } else field += c
      continue
    }
    if (c === '"') { quoted = true; continue }
    if (c === ',') { row.push(field); field = ''; continue }
    if (c === '\n') { row.push(field); rows.push(row); row = []; field = ''; continue }
    if (c === '\r') continue
    field += c
  }
  if (field || row.length) { row.push(field); rows.push(row) }
  return rows
}

/** ECDICT 的中文释义：多行（用真正的换行或字面量 \n 分隔），每行形如 "n. 覆盖, 掩蔽" */
function tidy(translation) {
  const lines = translation
    .split(/\\n|\n/)
    .map(s => s.trim())
    .filter(Boolean)
    .map(s => s.replace(/\s*[,;，；]\s*/g, '；').replace(/；+/g, '；').replace(/；$/, ''))
  return lines.slice(0, 3).join(' ').replace(/\s+/g, ' ').trim()
}

const started = Date.now()

/** CMUdict（ARPAbet）→ IPA（美音）。重音记号放在音节首，音节首最多取 3 个辅音且必须是合法起首辅音簇。 */
const ONSETS = new Set(['pr','br','tr','dr','kr','ɡr','fr','vr','θr','ʃr','pl','bl','kl','ɡl','fl','sl',
  'sp','st','sk','sm','sn','sw','tw','kw','dw','pj','bj','fj','vj','mj','kj','ɡj','hj','tj','dj','nj','lj',
  'spl','spr','str','skr','skw','spj','stj','skj'])
const ARPA_VOWELS = new Set(['AA','AE','AH','AO','AW','AY','EH','ER','EY','IH','IY','OW','OY','UH','UW'])
const ARPA = {AA:'ɑ',AE:'æ',AH:'ʌ',AO:'ɔ',AW:'aʊ',AY:'aɪ',EH:'e',ER:'ɜ',EY:'eɪ',IH:'ɪ',IY:'i',OW:'oʊ',OY:'ɔɪ',UH:'ʊ',UW:'u',
  B:'b',CH:'tʃ',D:'d',DH:'ð',F:'f',G:'ɡ',HH:'h',JH:'dʒ',K:'k',L:'l',M:'m',N:'n',NG:'ŋ',P:'p',R:'r',S:'s',SH:'ʃ',T:'t',TH:'θ',V:'v',W:'w',Y:'j',Z:'z',ZH:'ʒ'}

function arpaToIpa(phones) {
  let out = '', onset = '', first = true
  for (const p of phones) {
    const m = /^([A-Z]+)([0-2])?$/.exec(p)
    if (!m || !(m[1] in ARPA)) return null
    const base = m[1], stress = m[2]
    if (!ARPA_VOWELS.has(base)) { onset += ARPA[base]; continue }
    let v = ARPA[base]
    if (base === 'AH' && stress === '0') v = 'ə'
    if (base === 'ER') v = stress === '0' ? 'ɚ' : 'ɝ'
    let head = onset, coda = ''
    if (!first && head.length) {           // 前面的辅音簇：能当音节首的留给重音音节，其余归前一音节
      const chars = [...head]
      let take = 0
      for (let n = Math.min(3, chars.length); n >= 1; n--) {
        if (ONSETS.has(chars.slice(chars.length - n).join('')) || n === 1) { take = n; break }
      }
      coda = chars.slice(0, chars.length - take).join('')
      head = chars.slice(chars.length - take).join('')
    }
    out += coda + (stress === '1' ? 'ˈ' : stress === '2' ? 'ˌ' : '') + head + v
    onset = ''
    first = false
  }
  return '/' + out + onset + '/'
}

/** CMUdict：小写单词 → IPA 字符串；只收单词条目，多词短语与带数字的不管 */
const cmu = new Map()
if (cmuPath) {
  let lines = 0
  for (const line of readFileSync(cmuPath, 'utf8').split(/\r?\n/)) {
    if (!line || line.startsWith(';;;')) continue
    const m = /^(\S+)\s+(.+)$/.exec(line)
    if (!m) continue
    const w = m[1].replace(/\(\d+\)$/, '').toLowerCase()
    if (cmu.has(w) || /\s/.test(w)) continue
    const ipa = arpaToIpa(m[2].trim().split(/\s+/))
    if (ipa) { cmu.set(w, ipa); lines++ }
  }
  console.log(`CMUdict ${lines} 个单词的音标已就绪，用时 ${Date.now() - started}ms`)
}

const text = readFileSync(csv, 'utf8')
console.log(`读取 ${(text.length / 1048576).toFixed(1)} MB，用时 ${Date.now() - started}ms`)

/** ECDICT 的音标是 ASCII 近似写法：西里尔 ә、撇号当重音、冒号当长音符号；统一成标准 IPA，
    和 CMUdict 补进来的那批（ˈ / ə / ɚ）保持一致，避免同一个列表里两种风格混排 */
function normIpa(s) {
  return s
    .replace(/ә/g, 'ə')      // U+04D9 西里尔 schwa → IPA ə
    .replace(/є/g, 'ɛ')      // U+0454 西里尔 → IPA ɛ
    .replace(/ε/g, 'ɛ')      // U+03B5 希腊 epsilon → IPA ɛ
    .replace(/['ˊ]/g, 'ˈ')   // 撇号 / 段音符当主重音
    .replace(/:/g, 'ː')      // 冒号当长音符号
    .replace(/[\u3000-\u303f\u4e00-\u9fff\uff00-\uffef\ue000-\uf8ff]/g, ' ')  // 偶尔混进来的中文与全角标点
    .replace(/\s+/g, ' ')
    .trim()
}

const rows = parseCsv(text)
const header = rows.shift().map(s => s.trim().toLowerCase())
const col = name => header.indexOf(name)
const I = {
  word: col('word'), phonetic: col('phonetic'), translation: col('translation'),
  tag: col('tag'), bnc: col('bnc'), frq: col('frq'), collins: col('collins'), oxford: col('oxford'),
  exchange: col('exchange')
}
for (const k of ['word', 'translation']) {
  if (I[k] < 0) { console.error(`CSV 缺少 ${k} 列，实际表头: ${header.join(',')}`); process.exit(1) }
}

const byKey = new Map()
let noMeaning = 0, nonAscii = 0, skipped = 0, filtered = 0, seededSkips = 0, fromCmu = 0
for (const r of rows) {
  const raw = (r[I.word] || '').trim()
  if (!raw) continue
  if (/[^\x20-\x7E]/.test(raw)) { nonAscii++; continue }
  // 词缀条目、超长条目、纯数字条目都不进词库
  if (/^-/.test(raw) || raw.length > 100 || !/[A-Za-z]/.test(raw)) { skipped++; continue }
  if (seeded.has(raw.toLowerCase())) { seededSkips++; continue }
  const translation = (r[I.translation] || '').trim()
  if (!translation) { noMeaning++; continue }
  const tag = (r[I.tag] || '').trim()
  if (tagFilter && !tag.split(/\s+/).includes(tagFilter)) { filtered++; continue }
  const meaning = tidy(translation)
  if (!meaning) { noMeaning++; continue }
  let ipa0 = normIpa(r[I.phonetic] || '')
  let ipa = ipa0 ? (ipa0.startsWith('/') ? ipa0 : `/${ipa0}/`) : ''
  if (!ipa && cmu.size) {                 // 没有音标时用 CMUdict 补（只补单个单词）
    const hit = cmu.get(raw.toLowerCase())
    if (hit) { ipa = hit; fromCmu++ }
  }
  const rank = (Number(r[I.bnc]) || 1e9) + (Number(r[I.frq]) || 1e9)
  const score = (r[I.oxford] === '1' ? 4 : 0) + (Number(r[I.collins]) > 0 ? 2 : 0) + (tag ? 1 : 0) - rank / 1e7
  // 词形变化：ECDICT 用 p:过去式/d:过去分词/i:现在分词/3:三单/s:复数/r:比较级/t:最高级
  const exchange = (r[I.exchange] || '').trim().replace(/[\t\r\n]+/g, ' ')
  const key = raw.toLowerCase()
  const prev = byKey.get(key)
  if (!prev) { byKey.set(key, {word: raw, ipa, meaning, score, exchange}); continue }
  // 同一小写词形出现多次：补上缺失的音标与词形，保留更像常用词的那条释义
  if (!prev.ipa && ipa) prev.ipa = ipa
  if (!prev.exchange && exchange) prev.exchange = exchange
  if (score > prev.score) { prev.word = raw; prev.meaning = meaning; prev.score = score; if (exchange) prev.exchange = exchange }
}

const list = [...byKey.values()].sort((a, b) => a.word.toLowerCase() < b.word.toLowerCase() ? -1 : 1)
const withIpa = list.filter(e => e.ipa).length
const withForms = list.filter(e => e.exchange).length

const ws = createWriteStream(out, {encoding: 'utf8'})
ws.write('word\tipa\tmeaning\tsource\texchange\n')
for (const e of list) {
  ws.write([e.word, e.ipa, e.meaning, 'ECDICT', e.exchange].map(v => v.replace(/[\t\r\n]+/g, ' ')).join('\t') + '\n')
}
await new Promise(r => ws.end(r))

if (sqlOut) {
  const q = v => "'" + v.replace(/'/g, "''") + "'"
  const sq = createWriteStream(sqlOut, {encoding: 'utf8'})
  sq.write('-- 由 scripts/build-ecdict.mjs 生成：ECDICT 词库（MIT License, github.com/skywind3000/ECDICT）\n')
  // 整表重灌：先清空（应用下次启动会把 sample.tsv 的 16 个示例词重新种回去）
  sq.write('DELETE FROM lexicon;\n')
  // 批量 INSERT：每 200 行一条语句（H2 支持 VALUES (…),(…) 多行写法）
  const BATCH = 200
  for (let i = 0; i < list.length; i += BATCH) {
    const chunk = list.slice(i, i + BATCH)
      .map(e => `(${q(e.word)},${q(e.ipa)},${q(e.meaning)},'ECDICT',${q(e.exchange)})`)
      .join(',')
    sq.write(`INSERT INTO lexicon(word,ipa,meaning,source,exchange) VALUES ${chunk};\n`)
  }
  await new Promise(r => sq.end(r))
}

console.log(`CSV 数据行 ${rows.length}，去重后 ${list.length} 个词（带音标 ${withIpa}、带词形变化 ${withForms}${fromCmu ? `，其中 ${fromCmu} 个音标来自 CMUdict` : ''}）`)
console.log(`跳过：无中文释义 ${noMeaning}、非 ASCII ${nonAscii}、词缀/超长/纯数字 ${skipped}、示例词已内置 ${seededSkips}、标签过滤 ${filtered}`)
console.log(`→ ${out}${sqlOut ? `\n→ ${sqlOut}` : ''}，总用时 ${Date.now() - started}ms`)

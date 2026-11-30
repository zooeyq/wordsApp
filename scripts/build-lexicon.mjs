// 把 kaikki.org 的「中文维基词典·英語」抽取文件（JSONL，一行一个词性）压成
// 每个单词一行的 TSV：word \t ipa \t meaning \t source
//
// 用法：
//   node scripts/build-lexicon.mjs <kaikki.jsonl> [--out data/lexicon.tsv]
//
// 词义来源：中文维基词典（zh.wiktionary.org），CC BY-SA 3.0 / GFDL。
import {createReadStream, createWriteStream} from 'node:fs'
import {createInterface} from 'node:readline'

const args=process.argv.slice(2)
const src=args[0]
const argOf=(flag,fail)=>{const i=args.indexOf(flag);return i>=0?args[i+1]:fail}
const out=argOf('--out','data/lexicon.tsv')
const sqlOut=argOf('--sql','')
if(!src){console.error('用法: node scripts/build-lexicon.mjs <kaikki.jsonl> [--out data/lexicon.tsv] [--sql data/lexicon.sql]');process.exit(1)}

// 词性缩写：中文维基的词性标题 → 习惯写法
const POS={noun:'n.',verb:'v.',adj:'adj.',adv:'adv.',prep:'prep.',pron:'pron.',conj:'conj.',
  num:'num.',intj:'int.',article:'art.',prefix:'pref.',suffix:'suf.',phrase:'phr.',
  'prep_phrase':'phr.','proper name':'n.',name:'n.',abbrev:'abbr.',contraction:'contr.',
  particle:'part.',interfix:'-',infix:'-',classifier:'量',character:'字',symbol:'符号',
  proverb:'谚',punctuation:'标点',unknown:''}

const CLEAN=s=>s
  .replace(/\{\{[^}]*\}\}/g,'')            // 模板残留
  .replace(/\[\[([^\]|]*\|)?([^\]]*)\]\]/g,'$2') // [[链接|文字]]
  .replace(/<[^>]+>/g,'')
  .replace(/&quot;/g,'"').replace(/&amp;/g,'&').replace(/&lt;/g,'<').replace(/&gt;/g,'>')
  .replace(/\s+/g,' ').trim()

/** 一行 JSONL → 一个词的片段：词性 + 释义 + 音标 */
function digest(o){
  if(o.lang_code!=='en')return null
  const word=(o.word||'').trim()
  if(!word||/[^\x20-\x7E]/.test(word))return null   // 只要纯 ASCII 词条（跳过带重音符号的外来词）
  const pos=POS[o.pos]!==undefined?POS[o.pos]:(o.pos_title||'')
  const glosses=[]
  for(const s of o.senses||[]){
    for(const g of s.glosses||[]){
      const t=CLEAN(g)
      if(t&&t.length<=40&&!glosses.includes(t))glosses.push(t)
    }
    if(glosses.length>=2)break
  }
  if(!glosses.length)return null
  let ipa=''
  const snd=(o.sounds||[]).map(s=>({ipa:s.ipa||'',tags:[...(s.tags||[]),...(s.raw_tags||[])]})).filter(s=>s.ipa)
  const pick=t=>snd.find(s=>s.tags.some(x=>x===t))?.ipa
  ipa=pick('General-American')||pick('Received-Pronunciation')||snd.find(s=>!s.tags.length)?.ipa||snd[0]?.ipa||''
  return {word,pos,glosses,ipa}
}

const words=new Map()
let seen=0,kept=0
const rl=createInterface({input:createReadStream(src,{encoding:'utf8'}),crlfDelay:Infinity})
for await(const line of rl){
  if(!line.trim())continue
  seen++
  let o
  try{o=JSON.parse(line)}catch{continue}
  const d=digest(o)
  if(!d)continue
  kept++
  const key=d.word.toLowerCase()
  let e=words.get(key)
  if(!e){e={word:d.word,ipa:'',poses:new Map()};words.set(key,e)}
  if(!e.ipa&&d.ipa)e.ipa=d.ipa
  const slot=e.poses.get(d.pos)||[]
  for(const g of d.glosses)if(slot.length<2&&!slot.includes(g))slot.push(g)
  e.poses.set(d.pos,slot)
}

const rows=[]
for(const e of words.values()){
  const meaning=[...e.poses.entries()]
    .filter(([,gs])=>gs.length)
    .slice(0,4)
    .map(([pos,gs])=>`${pos?pos+' ':''}${gs.join('；')}`)
    .join(' · ')
  if(!meaning)continue
  rows.push([e.word,e.ipa,meaning,'维基词典'])
}
rows.sort((a,b)=>a[0].toLowerCase()<b[0].toLowerCase()?-1:1)

const ws=createWriteStream(out,{encoding:'utf8'})
ws.write('word\tipa\tmeaning\tsource\n')
for(const r of rows)ws.write(r.map(v=>v.replace(/[\t\r\n]+/g,' ')).join('\t')+'\n')
await new Promise(r=>ws.end(r))

if(sqlOut){
  const q=v=>"\u0027"+v.replace(/\u0027/g,"\u0027\u0027")+"\u0027"
  const sq=createWriteStream(sqlOut,{encoding:'utf8'})
  sq.write('-- 由 scripts/build-lexicon.mjs 生成：写入中文维基词典词条（CC BY-SA 3.0 / GFDL）\n')
  for(const r of rows)sq.write(`MERGE INTO lexicon KEY(word) VALUES(${q(r[0])},${q(r[1])},${q(r[2])},${q(r[3])});\n`)
  await new Promise(r=>sq.end(r))
  console.log(`SQL: ${rows.length} 条 MERGE → ${sqlOut}`)
}

const withIpa=rows.filter(r=>r[1]).length
console.log(`读入 ${seen} 行，保留 ${kept} 行，合并为 ${rows.length} 个单词，其中 ${withIpa} 个带音标 → ${out}`)

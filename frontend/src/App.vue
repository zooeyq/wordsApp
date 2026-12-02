<script setup lang="ts">
import {ref,computed,onMounted,watch} from 'vue'
import AccountPanel from './AccountPanel.vue'
import ImportPanel from './ImportPanel.vue'
import {api,formsOf,type Book,type Entry,type Page,type Search,type User} from './api'

const PAGE_SIZE=100
const user=ref<User|null>(null),books=ref<Book[]>([]),samples=ref<Entry[]>([]),rows=ref<Entry[]>([]),active=ref<Book|null>(null),page=ref<'home'|'list'|'find'>('home')
const dialog=ref<HTMLDialogElement>(),panel=ref(''),notice=ref(''),name=ref(''),query=ref(''),results=ref<Entry[]>([]),findTotal=ref(0),edited=ref<Entry>(),busy=ref(false),bad=ref(false)
const picked=ref<number[]>([]),modes=ref<string[]>(['zh']),printRows=ref<Record<number,Entry[]>>({})
const listTotal=ref(0),pageNo=ref(1),pagePages=ref(1)
const MODES=[{key:'zh',label:'中译英',hint:'只印中文释义'},{key:'en',label:'英译中',hint:'只印英文单词'},{key:'all',label:'词表',hint:'单词 + 音标 + 释义 + 变形'}]
const MODE_LABEL:Record<string,string>={zh:'中译英',en:'英译中',all:'词表'}

const demo=computed(()=>({ID:0,NAME:'日常英语',TOTAL:samples.value.length}))
const collection=computed(()=>user.value?books.value:[demo.value])
const initial=computed(()=>user.value?user.value.EMAIL.slice(0,1).toUpperCase():'')
const listing=computed(()=>page.value==='find'?results.value:rows.value)
const preview=computed(()=>samples.value.filter(e=>e.MEANING&&e.MEANING.trim()&&e.MEANING!=='待补全').slice(0,12))
const pickedLists=computed(()=>collection.value.filter(b=>picked.value.includes(b.ID)))
const sections=computed(()=>{
  const out:{key:string;name:string;mode:string;items:Entry[]}[]=[]
  for(const b of pickedLists.value)for(const m of MODES)if(modes.value.includes(m.key))out.push({key:b.ID+'-'+m.key,name:b.NAME,mode:m.key,items:printRows.value[b.ID]??[]})
  return out
})
/** 空词表不排版：否则纸上会多出一张只有标题的白页 */
const sheets=computed(()=>sections.value.filter(s=>s.items.length>0))
const skipped=computed(()=>sections.value.filter(s=>s.items.length===0).length)
const previewSheet=computed(()=>sheets.value[0]??sections.value[0]??null)
const summary=computed(()=>sheets.value.length?`A4 纵向 · 共 ${sheets.value.length} 页 · ${pickedLists.value.length} 个词表 × ${modes.value.length} 种内容${skipped.value?`（已跳过 ${skipped.value} 个空词表）`:''}`:'先选词表和打印内容')

function report(e:unknown){bad.value=true;notice.value=(e as Error).message||'操作失败'}
async function run(fn:()=>Promise<void>){if(busy.value)return;busy.value=true;notice.value='';bad.value=false;try{await fn()}catch(e){report(e)}finally{busy.value=false}}
async function refresh(){books.value=user.value?await api<Book[]>('lists'):[]}
async function init(){try{user.value=await api<User>('me')}catch(e){if((e as {status?:number}).status!==401)throw e;user.value=null}samples.value=await api('sample');await refresh();home()}
onMounted(()=>run(async()=>{await init()}))
function home(){page.value='home';active.value=null;rows.value=[];listTotal.value=0;pageNo.value=1;pagePages.value=1}
async function loadPage(b:Book,n=1){
  if(!b.ID){
    const total=samples.value.length,pages=Math.max(1,Math.ceil(total/PAGE_SIZE)),cur=Math.min(Math.max(1,n),pages)
    rows.value=samples.value.slice((cur-1)*PAGE_SIZE,cur*PAGE_SIZE)
    listTotal.value=total;pageNo.value=cur;pagePages.value=pages
    return
  }
  const r=await api<Page>('lists/'+b.ID+'?page='+n+'&size='+PAGE_SIZE)
  rows.value=r.items;listTotal.value=r.total;pageNo.value=r.page;pagePages.value=r.pages
}
async function open(b:Book,n=1){
  active.value=b;page.value='list'
  rows.value=[];listTotal.value=0;pageNo.value=1;pagePages.value=1
  await loadPage(b,n)
}
async function goPage(n:number){if(!active.value||n<1||n>pagePages.value)return;await loadPage(active.value,n)}
function show(which:string){notice.value='';panel.value=which;dialog.value?.showModal();dialog.value?.focus()}
function close(){dialog.value?.close();panel.value=''}
function privatePanel(which:string){name.value='';show(user.value?which:'账号')}
async function changed(){close();await run(init)}
/** 保存后回到这张词表：编辑留在原页，导入跳到末页（新词按 id 升序排在最后） */
async function saved(id:number,message:string,last=false){
  const was=page.value==='list'&&active.value?.ID===id?pageNo.value:1
  close();await refresh()
  await open(books.value.find(x=>x.ID===id)!,last?1_000_000:was)
  bad.value=false;notice.value=message
}
async function saveName(){if(!name.value.trim())return;if(panel.value==='新建词表'){const v=await api<{id:number}>('import',{name:name.value,items:[]});return saved(v.id,'词表已保存')}let id=active.value!.ID;await api('lists/'+id+'/rename',{name:name.value});await saved(id,'词表已重命名')}
async function removeBook(){if(!confirm('删除整张词表及其中的单词？'))return;await api('lists/'+active.value!.ID,undefined,'DELETE');close();await refresh();home()}
async function editWord(remove=false){let e=edited.value!,id=active.value!.ID;if(remove&&!confirm('从当前词表移除这个词？'))return;await api('lists/'+id+'/entries/'+e.ID,remove?undefined:{word:e.WORD,ipa:e.IPA,meaning:e.MEANING,exchange:e.EXCHANGE},remove?'DELETE':'PUT');await saved(id,remove?'已移除':'已保存')}
let request=0;async function search(){const n=++request;const q=query.value;if(user.value){const r=await api<Search>('search?q='+encodeURIComponent(q));if(n===request){results.value=r.items;findTotal.value=r.total}}else{const hit=samples.value.filter(e=>e.WORD.toLowerCase().includes(q.toLowerCase()));if(n===request){results.value=hit;findTotal.value=hit.length}}}
watch([query,page],()=>{if(page.value==='find')search().catch(report)})
function print(){close();window.print()}
async function entriesFor(b:Book){const seen=printRows.value[b.ID];if(seen)return seen;const list=b.ID?(await api<Page>('lists/'+b.ID+'?size=0')).items:samples.value;printRows.value={...printRows.value,[b.ID]:list};return list}
async function openPrint(id?:number){
  picked.value=id!=null?[id]:collection.value.map(b=>b.ID)
  modes.value=['zh']
  printRows.value={}
  show('打印')
  for(const b of pickedLists.value)await entriesFor(b)
}
async function toggleList(b:Book){const on=picked.value.includes(b.ID);picked.value=on?picked.value.filter(x=>x!==b.ID):[...picked.value,b.ID];if(!on)await entriesFor(b)}
function toggleMode(key:string){const on=modes.value.includes(key);modes.value=on?modes.value.filter(x=>x!==key):[...modes.value,key]}
</script>
<template>
<aside class="rail">
  <button class="brand" @click="home" aria-label="回到我的词表"><i>W</i> 词笺 <small>wordsApp</small></button>
  <nav>
    <button :class="{active:page!=='find'}" @click="home">
      <svg aria-hidden="true" width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"><path d="M3 3.6h10M3 8h10M3 12.4h6"/></svg>
      我的词表
    </button>
    <button :class="{active:page==='find'}" @click="page='find'">
      <svg aria-hidden="true" width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"><circle cx="7" cy="7" r="4.2"/><path d="M10.3 10.3 13.6 13.6"/></svg>
      查找单词
    </button>
  </nav>
  <button id="account" @click="show('账号')">
    <span class="avatar">
      <template v-if="user">{{initial}}</template>
      <svg v-else aria-hidden="true" width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"><circle cx="8" cy="6" r="2.6"/><path d="M3.4 13.1c.9-2.1 2.6-3.1 4.6-3.1s3.7 1 4.6 3.1"/></svg>
    </span>
    {{user?'我的账号':'登录 / 注册'}}
  </button>
</aside>

<main class="stage">
  <p class="flash" :class="{bad}" v-if="notice&&!panel" :role="bad?'alert':'status'">{{notice}}</p>

  <template v-if="page==='home'">
    <div class="pagehead">
      <div>
        <h1>我的词表</h1>
        <p class="lede">拍下一页单词，核对后存进词表，随时打印成 A4 默写纸。</p>
      </div>
      <div class="actions">
        <button @click="run(()=>openPrint())">
          <svg aria-hidden="true" width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"><path d="M4.6 6V2.6h6.8V6"/><rect x="2.4" y="6" width="11.2" height="5.4" rx="1.2"/><path d="M4.6 9.4h6.8v4H4.6z"/></svg>
          打印
        </button>
        <button @click="privatePanel('新建词表')">新建词表</button>
        <button class="primary" @click="privatePanel('导入单词')">
          <svg aria-hidden="true" width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"><path d="M8 3.4v9.2M3.4 8h9.2"/></svg>
          导入单词
        </button>
      </div>
    </div>
    <div class="homegrid">
      <section>
        <h2 class="secthead">{{user?'全部词表':'示例词表'}}<span class="count">{{collection.length}}</span></h2>
        <div class="listgrid">
          <button class="book" v-for="b in collection" :key="b.ID" @click="run(()=>open(b))">
            <strong>{{b.NAME}}</strong>
            <span>{{b.TOTAL}} 个单词
              <svg aria-hidden="true" class="arrow" width="13" height="13" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 3.6 10.4 8 6 12.4"/></svg>
            </span>
          </button>
          <p class="empty" v-if="!collection.length">还没有词表，拍一张单词页开始，或者先新建一本。<br><button class="primary" @click="privatePanel('导入单词')">导入单词</button></p>
        </div>
        <section class="ledger" v-if="!user&&samples.length">
          <h2 class="secthead">示例词表里的词<span class="count">{{samples.length}}</span></h2>
          <div class="ledger-grid">
            <div class="ledger-row" v-for="e in samples" :key="e.WORD"><b>{{e.WORD}}</b><span>{{e.MEANING||'待补全'}}</span></div>
          </div>
        </section>
      </section>
      <div class="preview">
        <figure class="sheet">
          <div class="sheet-head"><b>默写纸</b><span>中译英</span></div>
          <div class="sheet-cols"><p class="sheet-q" v-for="(e,i) in preview" :key="i"><span>{{i+1}}. {{e.MEANING}}</span><i></i></p></div>
        </figure>
        <p class="caption">示例词表，A4 纵向三列</p>
      </div>
    </div>
  </template>

  <template v-else>
    <div class="pagehead">
      <div>
        <p class="crumb" v-if="page==='list'"><button @click="home">
          <svg aria-hidden="true" width="13" height="13" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12.4 8H3.6M7 4.6 3.6 8 7 11.4"/></svg>
          我的词表</button></p>
        <h1>{{page==='find'?'查找单词':active?.NAME}}</h1>
        <p class="lede" v-if="page==='list'">{{listTotal}} 个单词{{active?.ID?'':' · 示例词表，登录后可建立自己的词表'}}</p>
      </div>
      <div class="actions" v-if="page==='list'">
        <template v-if="active?.ID">
          <button @click="privatePanel('导入单词')">导入</button>
          <button @click="name=active.NAME;show('管理词表')">管理词表</button>
        </template>
        <button class="primary" @click="run(()=>openPrint(active?.ID))">
          <svg aria-hidden="true" width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"><path d="M4.6 6V2.6h6.8V6"/><rect x="2.4" y="6" width="11.2" height="5.4" rx="1.2"/><path d="M4.6 9.4h6.8v4H4.6z"/></svg>
          打印试题
        </button>
      </div>
    </div>
    <div class="search" v-if="page==='find'">
      <svg aria-hidden="true" width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"><circle cx="7" cy="7" r="4.2"/><path d="M10.3 10.3 13.6 13.6"/></svg>
      <input v-model="query" placeholder="输入英文单词" aria-label="查找单词" autofocus>
    </div>
    <p class="findmeta" v-if="page==='find'&&query.trim()">{{findTotal}} 个匹配<template v-if="findTotal>results.length">，只显示前 {{results.length}} 条，再输入几个字母缩小范围</template></p>
    <div class="table">
      <div class="entry" v-for="e in listing" :key="e.ID||e.WORD">
        <div><b class="word">{{e.WORD}}</b><small class="ipa">{{e.IPA}}</small></div>
        <div><div class="meaning">{{e.MEANING||'待补全'}}</div><p class="forms" v-if="formsOf(e.EXCHANGE)">{{formsOf(e.EXCHANGE)}}</p><small class="src">{{e.NAME||e.SOURCE}}</small></div>
        <button class="entry-edit" v-if="page==='list'&&active?.ID" @click="edited={...e};show('编辑单词')">编辑</button>
      </div>
      <p class="empty" v-if="!listing.length">
        <template v-if="page==='find'">没有找到「{{query}}」。<br>换一个拼写，或到词表里导入它。</template>
        <template v-else>这张词表还是空的。<br><button class="primary" v-if="active?.ID" @click="privatePanel('导入单词')">导入单词</button></template>
      </p>
    </div>
    <div class="pager" v-if="page==='list'&&pagePages>1">
      <button :disabled="pageNo<=1||busy" @click="run(()=>goPage(pageNo-1))">上一页</button>
      <p>第 <b>{{pageNo}}</b> / {{pagePages}} 页<span class="count">共 {{listTotal}} 个词</span></p>
      <button :disabled="pageNo>=pagePages||busy" @click="run(()=>goPage(pageNo+1))">下一页</button>
    </div>
  </template>
</main>

<dialog ref="dialog" tabindex="-1" @close="panel=''">
  <div class="dialoghead">
    <h2>{{panel}}</h2>
    <button class="icon-btn" aria-label="关闭" @click="close">
      <svg aria-hidden="true" width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"><path d="M4 4l8 8M12 4l-8 8"/></svg>
    </button>
  </div>
  <div class="dialogbody">
    <p class="flash" :class="{bad}" v-if="notice" :role="bad?'alert':'status'">{{notice}}</p>
    <AccountPanel v-if="panel==='账号'" :user="user" @changed="changed"/>
    <ImportPanel v-if="panel==='导入单词'" :books="books" :selected="active?.ID||null" @saved="(id,msg,last)=>run(()=>saved(id,msg,last))"/>
    <form v-if="['管理词表','新建词表'].includes(panel)" @submit.prevent="run(saveName)">
      <label>词表名称<input required maxlength="100" v-model="name"></label>
      <div class="saved-actions"><button class="primary">保存</button><button type="button" class="danger" v-if="panel==='管理词表'" @click="run(removeBook)">删除词表</button></div>
    </form>
    <form v-if="panel==='编辑单词'&&edited" @submit.prevent="run(()=>editWord())">
      <label>英文<input required v-model="edited.WORD"></label>
      <label>音标<input v-model="edited.IPA"></label>
      <label>中文释义<textarea v-model="edited.MEANING"></textarea></label>
      <div class="saved-actions"><button class="primary">保存</button><button type="button" class="danger" @click="run(()=>editWord(true))">移出词表</button></div>
    </form>
    <template v-if="panel==='打印'">
      <p class="pickshead">词表<span class="count">{{picked.length}}/{{collection.length}}</span></p>
      <div class="picks">
        <label class="pick" v-for="b in collection" :key="b.ID">
          <input type="checkbox" :checked="picked.includes(b.ID)" @change="run(()=>toggleList(b))">
          <span>{{b.NAME}}<small>{{b.TOTAL}} 个词</small></span>
        </label>
      </div>
      <p class="pickshead">打印内容<span class="count">{{modes.length}}/{{MODES.length}}</span></p>
      <div class="picks">
        <label class="pick" v-for="m in MODES" :key="m.key">
          <input type="checkbox" :checked="modes.includes(m.key)" @change="toggleMode(m.key)">
          <span>{{m.label}}<small>{{m.hint}}</small></span>
        </label>
      </div>
      <figure class="sheet" :class="previewSheet?.mode" v-if="previewSheet">
        <div class="sheet-head"><b>{{previewSheet.name}}</b><span>{{MODE_LABEL[previewSheet.mode]}}</span></div>
        <div class="sheet-cols">
          <p class="sheet-q" v-for="(e,i) in previewSheet.items.slice(0,10)" :key="i"><span v-if="previewSheet.mode==='all'">{{i+1}}. <b>{{e.WORD}}</b> {{e.MEANING}}</span><span v-else>{{i+1}}. {{previewSheet.mode==='zh'?e.MEANING||'〔待补全〕':e.WORD}}</span><i v-if="previewSheet.mode!=='all'"></i></p>
        </div>
      </figure>
      <div class="sheetfoot">
        <p class="caption">{{summary}}</p>
        <button class="primary" :disabled="!sheets.length" @click="print">打印 / 另存为 PDF</button>
      </div>
    </template>
  </div>
</dialog>

<Teleport to="body">
  <section id="paper"><section class="paper-page" v-for="s in sheets" :key="s.key"><h1>{{s.name}} · {{MODE_LABEL[s.mode]}}</h1><div class="columns" :class="s.mode"><div class="question" :class="s.mode" v-for="(e,i) in s.items" :key="i"><template v-if="s.mode==='all'"><span class="pn">{{i+1}}.</span><b class="pw">{{e.WORD}}</b><span class="pi" v-if="e.IPA">{{e.IPA}}</span><span class="pz">{{e.MEANING||'〔待补全〕'}}</span><span class="pf" v-if="formsOf(e.EXCHANGE)">{{formsOf(e.EXCHANGE)}}</span></template><template v-else>{{i+1}}. {{s.mode==='zh'?e.MEANING||'〔待补全〕':e.WORD}}<span class="rule"></span></template></div></div></section></section>
</Teleport>
</template>

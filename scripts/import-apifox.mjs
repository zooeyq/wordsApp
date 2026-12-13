import { execFileSync } from 'node:child_process'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

const file = fileURLToPath(new URL('../docs/wordsApp.openapi.json', import.meta.url))
const spec = JSON.parse(readFileSync(file, 'utf8'))
const cli = join(process.env.APPDATA ?? '', 'npm/node_modules/apifox-cli/bin/cli.js')
const windows = process.platform === 'win32'
let cliEnv = { ...process.env }
function call(...args) {
  let output
  try {
    output = execFileSync(windows ? process.execPath : 'apifox', windows ? [cli, ...args] : args, {
      env: cliEnv, encoding: 'utf8', maxBuffer: 16 * 1024 * 1024, timeout: 90000, windowsHide: true,
      stdio: ['ignore', 'pipe', 'inherit']
    })
  } catch (error) {
    if (error.signal || !error.stdout) throw error
    output = error.stdout
  }
  const result = JSON.parse(output)
  if (result.success !== true) throw Error(result.error?.message || 'CLI 未确认操作成功')
  return result.data
}
function list(data) {
  const rows = Array.isArray(data) ? data : data?.items ?? data?.list
  if (!Array.isArray(rows)) throw Error('Apifox 列表结构无法识别，已停止。')
  return rows
}
function idOf(value) {
  if (!/^[1-9]\d*$/.test(String(value))) throw Error('缺少有效的 Apifox ID')
  return String(value)
}
// 只重试读取操作。创建或导入请求超时后，服务端可能已经写入。
function connect(team) {
  const query = () => list(call('project', 'list', ...(team ? ['--team', team] : [])))
  try {
    const projects = query()
    console.log('Apifox 默认连接成功，可读取项目列表。')
    return projects
  } catch (error) {
    if (!/ETIMEDOUT|ECONNREFUSED|ENOTFOUND|EAI_AGAIN|ECONNRESET|EHOSTUNREACH|ENETUNREACH|timeout|超时/i.test(error.message)) throw error
    console.warn('默认连接失败：' + error.message)
    console.log('仅对 Apifox 子进程尝试直连…')
    for (const name of Object.keys(cliEnv)) {
      if (/^(https?|all|wss?)_proxy$/i.test(name)) delete cliEnv[name]
    }
    cliEnv.NO_PROXY = '*'
    const projects = query()
    console.log('Apifox 直连成功，本次将继续使用直连。')
    return projects
  }
}
function run() {
  if (windows && !existsSync(cli)) throw Error('未找到当前 Windows 用户的 Apifox CLI')
  const args = process.argv.slice(2)
  const check = args.includes('--check')
  const branch = args.find(arg => arg.startsWith('--branch='))?.slice('--branch='.length)
  const projectId = args.find(arg => arg.startsWith('--project='))?.slice('--project='.length)
  if (branch !== undefined && !branch.trim()) throw Error('请指定分支名')
  if (projectId !== undefined) idOf(projectId)
  const branchArgs = branch ? ['--branch', branch] : []
  const verify = args.includes('--verify')
  const teamArg = args.find(arg => arg !== '--check' && arg !== '--verify' && !arg.startsWith('--branch=') && !arg.startsWith('--project='))
  const team = teamArg ? idOf(teamArg) : null
  const title = spec.info.title
  const projects = connect(team)
  const matches = projects.filter(p => p.name?.toLowerCase() === title.toLowerCase() && (!projectId || String(p.id) === projectId))
  if (check) {
    console.log('可见项目数量', projects.length, '匹配 wordsApp 的项目数量', matches.length)
    return
  }
  if (matches.length > 1) throw Error('存在多个同名项目，请指定团队 ID。')
  let project = matches[0]
  if (!project) {
    if (verify || projectId || branch) throw Error('没有找到指定的 wordsApp 项目，未创建新项目。')
    const teams = list(call('team', 'list'))
    const selected = team ? teams.find(t => String(t.id) === team) : teams.length === 1 ? teams[0] : null
    if (!selected) {
      console.table(teams.map(({id,name}) => ({id,name})))
      throw Error('请在命令末尾追加目标团队 ID。尚未创建项目。')
    }
    project = call('project','create','--team',idOf(selected.id),'--name',title,'--type','HTTP')
  }
  const id = idOf(project.id ?? project.projectId ?? project)
  console.log('目标项目',title,id)
  if (branch) console.log('目标分支', branch)
  if (!verify) {
    const result = call('import','--project',id,...branchArgs,'--format','openapi','--file',file,
      '--module-map',title+'=default','--overwrite-mode','ignore')
    console.log('导入响应', result)
  }
  const endpoints = list(call('endpoint','list','--project',id,...branchArgs))
  const actual = new Set(endpoints.map(e=>String(e.method).toUpperCase()+' '+e.path))
  const expected = Object.entries(spec.paths).flatMap(([p,ops])=>Object.keys(ops).map(m=>m.toUpperCase()+' '+p))
  const missing = expected.filter(key=>!actual.has(key))
  console.log('云端共 '+endpoints.length+' 个接口，匹配 '+(expected.length-missing.length)+'/'+expected.length)
  if (missing.length) throw Error('未匹配以下接口\n'+missing.join('\n'))
}
try { run() } catch (error) { console.error(error.message); process.exitCode = 1 }

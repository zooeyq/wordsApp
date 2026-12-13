// 同时保留短语上下文和行尾的中文释义。词尾括号可能是注释，只展开词内括号。
function expandSpellings(text: string) {
  const optional = /(?<=[A-Za-z])[(（]([A-Za-z]+)[)）](?=[A-Za-z])/g
  const short = text.replace(optional, '')
  return short === text ? [text] : [short, text.replace(optional, '$1')]
}
export function looksLikeWord(s: string) {
  return expandSpellings(s).every(validWordLine)
}
/** 只由英文/空格/连字符/撇号组成、有小写、既有元音也有辅音 —— 过滤掉「CET」「15:00」「*fifi.」「ooo」这类杂行 */
function validWordLine(s: string) {
  if (!/^[A-Za-z][A-Za-z'’\- ]*$/.test(s) || !/[a-z]/.test(s)) return false
  return /[aeiouy]/.test(s.toLowerCase()) && /[bcdfghjklmnpqrstvwxz]/.test(s.toLowerCase())
}
/** 一行（或一个逗号段）算一个词条：段内空格保留，所以 "according to" 不会被拆成两个词；
    开头的「1.」「-」之类序号会去掉；同一行跟在英文后面的中文当作释义带过来。 */
export function parseWords(text: string) {
  const out: { word: string; meaning: string }[] = []
  for (const seg of text.replace(/([A-Za-z])[.。](?=\s)/g, '$1\n').split(/[\n\r,;、，；\t|]+/)) {
    const s = seg
      .replace(/^\s*(?:\(?\d{1,3}[.)、]\s*|[-–—•·*]\s*)/, '')
      .replace(/\s+/g, ' ')
      .trim()
    for (const spelling of expandSpellings(s)) {
      const m = spelling.match(/[A-Za-z][A-Za-z0-9'’\- ]*/)
      if (!m) continue
      const word = m[0].replace(/['’\- ]+$/, ''),
        rest = spelling.slice(m.index! + m[0].length).replace(/^[\s:：\-–—·•]+/, '')
      out.push({ word, meaning: /[\u4e00-\u9fff]/.test(rest) ? rest : '' })
    }
  }
  return out
}

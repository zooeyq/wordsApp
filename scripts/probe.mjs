import { readFileSync } from 'node:fs';

const mode = process.argv[2];
const port = process.env.WORDS_PORT || '8787';
const base = `http://127.0.0.1:${port}`;

async function probeApi() {
  try {
    const response = await fetch(`${base}/api/setup`, {signal: AbortSignal.timeout(2500), redirect: 'manual'});
    if (!response.ok) return 2;
    const setup = await response.json().catch(() => null);
    const ours = typeof setup?.first === 'boolean' && typeof setup?.localMail === 'boolean';
    return ours ? 0 : 2;
  } catch (err) {
    return err.cause?.code === 'ECONNREFUSED' ? 1 : 2;
  }
}

async function probeWeb() {
  try {
    const response = await fetch(`${base}/`, {signal: AbortSignal.timeout(2500), redirect: 'manual'});
    if (!response.ok) return 2;
    const page = await response.text();
    const built = /\/assets\/index-[^"]+\.js/.test(page);
    const dev = page.includes('/src/main.ts');
    return page.includes('wordsApp</title>') && (built || dev) ? 0 : 2;
  } catch (err) {
    return err.cause?.code === 'ECONNREFUSED' ? 1 : 2;
  }
}

if (mode === 'api') {
  process.exitCode = await probeApi();
} else if (mode === 'web') {
  process.exitCode = await probeWeb();
} else if (mode === 'wait') {
  const deadline = Date.now() + Number(process.env.WORDS_WAIT_MS || 30000);
  let ready = false;
  while (Date.now() < deadline) {
    if ((await probeApi()) === 0 && (await probeWeb()) === 0) {
      ready = true;
      break;
    }
    await new Promise(resolve => setTimeout(resolve, 500));
  }
  process.exitCode = ready ? 0 : 1;
} else if (mode === 'log') {
  try {
    const text = readFileSync('data/words-app.log', 'utf8').trimEnd();
    const lines = text ? text.split(/\r?\n/) : [];
    for (const line of lines.slice(-25)) console.log(line);
  } catch (err) {
    console.error(`Cannot read data/words-app.log: ${err.message}`);
  }
  process.exitCode = 0;
} else {
  console.error('Usage: node scripts/probe.mjs api|web|wait|log');
  process.exit(1);
}

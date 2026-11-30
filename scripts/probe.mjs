const api = process.argv[2] === 'api';
const url = api ? 'http://127.0.0.1:8787/api/setup' : 'http://127.0.0.1:5173/';
try {
  const response = await fetch(url, {signal: AbortSignal.timeout(2500), redirect: 'manual'});
  let ours = false;
  if (response.ok && api) {
    const setup = await response.json().catch(() => null);
    ours = typeof setup?.first === 'boolean' && typeof setup?.localMail === 'boolean';
  } else if (response.ok) {
    const page = await response.text();
    ours = page.includes('wordsApp</title>') && page.includes('/src/main.ts');
  }
  process.exitCode = ours ? 0 : 2;
} catch (err) {
  process.exitCode = err.cause?.code === 'ECONNREFUSED' ? 1 : 2;
}
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
const proxy = { '/api': { target: 'http://127.0.0.1:8787' } }
// 编辑器/工具常以「同目录临时文件 + 原子替换」方式保存，watcher 会短暂看到 .xxx.tmpdir 并抛 EBUSY
const watch = { ignored: ['**/.*.tmpdir/**', '**/*.tmpdir/**'] }
export default defineConfig({ plugins: [vue()], server: { host: '127.0.0.1', port: 5173, strictPort: false, proxy, watch }, preview: { host: '127.0.0.1', port: 5173, strictPort: false, proxy } })

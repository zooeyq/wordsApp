import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
const proxy = { '/api': { target: 'http://127.0.0.1:8787' } }
// 编辑器/工具常以「同目录临时文件 + 原子替换」方式保存，watcher 会短暂看到 .xxx.tmpdir 并抛 EBUSY
const watch = { ignored: ['**/.*.tmpdir/**', '**/*.tmpdir/**'] }
// 生产构建直接写入 Spring Boot 的静态资源目录，由后端打包并托管（启动时不再需要 Vite/esbuild）
const build = { outDir: '../src/main/resources/static', emptyOutDir: true }
export default defineConfig({ plugins: [vue()], build, server: { host: '127.0.0.1', port: 5173, strictPort: false, proxy, watch }, preview: { host: '127.0.0.1', port: 5173, strictPort: false, proxy } })

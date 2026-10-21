import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  // 图标包（public/icons，~2800 张图）**不烤进主包**：它是可选资源，
  // 运行时由服务端直接从 public/icons 对外（/icons/*）；主包里没有它，缺了就是 404。
  // 想把它打进 dist 就删掉下面这行、重新 build。
  publicDir: false,
  build: {
    outDir: 'dist',
    emptyOutDir: true
  },
  test: {
    include: ['tests/**/*.test.ts'],
    testTimeout: 120000,
    hookTimeout: 120000,
    fileParallelism: false
  }
})

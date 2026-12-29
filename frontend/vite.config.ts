import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'
import { fileURLToPath, URL } from 'node:url'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const isDemo = mode === 'demo'
  return {
    // 演示模式部署在 GitHub Pages 的 /anno-soft/demo/ 子路径下，使用相对 base 兼容本地与线上预览
    base: isDemo ? './' : '/',
    plugins: [
      vue(),
      // Element Plus 按需自动导入：组件与 API 无需手动 import
      AutoImport({
        resolvers: [ElementPlusResolver()],
        imports: ['vue', 'vue-router', 'pinia'],
        dts: 'src/types/auto-imports.d.ts',
      }),
      Components({
        resolvers: [ElementPlusResolver()],
        dts: 'src/types/components.d.ts',
      }),
    ],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    build: isDemo
      ? {
          outDir: '../docs/demo',
          emptyOutDir: true,
        }
      : undefined,
    server: {
      port: 5173,
      proxy: {
        // 开发环境代理到后端，生产环境由网关/Nginx 处理
        '/api': {
          target: 'http://localhost:8080',
          changeOrigin: true,
        },
      },
    },
  }
})

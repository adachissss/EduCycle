import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 学生端 SPA：部署路径 /，dev 端口 5173，/api 反代后端 8080。
export default defineConfig({
  base: '/',
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },
});

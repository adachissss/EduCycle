import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 学生端 SPA：部署路径 /，dev 端口 5173，/api 反代后端 8080。
export default defineConfig({
  base: '/',
  plugins: [react()],
  server: {
    host: true,
    port: 5173,
    // 局域网访问：放行所有 Host（IPv6/主机名访问不放行时 Vite 会返回 403）
    allowedHosts: true,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },
});

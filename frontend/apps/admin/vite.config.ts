import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 管理端 SPA：部署路径 /admin/，dev 端口 5174，/api 反代后端 8080。
export default defineConfig({
  base: '/admin/',
  plugins: [
    react(),
    {
      // dev：/ 与不带斜杠的 /admin 统一 302 到 /admin/（base 前缀下 Vite 不自动补斜杠）
      name: 'admin-root-redirect',
      configureServer(server) {
        server.middlewares.use((req, res, next) => {
          const url = ((req as { url?: string }).url ?? '').split('?')[0];
          if (url === '/' || url === '/admin') {
            res.statusCode = 302;
            res.setHeader('Location', '/admin/');
            res.end();
            return;
          }
          next();
        });
      },
    },
  ],
  server: {
    host: true,
    port: 5174,
    // 局域网访问：放行所有 Host（IPv6/主机名访问不放行时 Vite 会返回 403）
    allowedHosts: true,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },
});

/** 管理端配置（两端 token 存储键隔离，同域部署共享 localStorage 互不覆盖）。 */

export const APP_TITLE = '校循环AI 管理端';

export const SESSION_KEY = 'educycle.admin.session';

/** 学生端入口：开发为独立 dev server，生产为同源 /。 */
export const STUDENT_URL = import.meta.env.DEV ? 'http://localhost:5173/login' : '/login';

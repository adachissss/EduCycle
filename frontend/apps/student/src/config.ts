/** 学生端配置（两端 token 存储键隔离，同域部署共享 localStorage 互不覆盖）。 */

export const APP_TITLE = '校循环AI';

export const SESSION_KEY = 'educycle.student.session';

/** 管理端入口：开发为独立 dev server，生产为同源 /admin/。 */
export const ADMIN_URL = import.meta.env.DEV ? 'http://localhost:5174/admin/' : '/admin/';

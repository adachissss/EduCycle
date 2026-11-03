#!/usr/bin/env node
/**
 * UI 截图/验证脚本（依赖全局安装的 playwright，复用系统 Chrome，无需项目依赖）。
 *
 * 用法：
 *   # 无头模式：自动起一个临时 Chrome（默认）
 *   node frontend/scripts/ui-shot.mjs --app student --path /items --shot /tmp/x.png
 *   node frontend/scripts/ui-shot.mjs --app admin  --user admin --path /admin/ --shot /tmp/y.png --full-page
 *   node frontend/scripts/ui-shot.mjs --app student --path / --shot /tmp/z.png --wait '.ant-table' --console
 *
 *   # CDP 模式：接管已开启调试端口的活 Chrome（--remote-debugging-port=9222）
 *   node frontend/scripts/ui-shot.mjs --app student --path /items --shot /tmp/x.png --cdp http://127.0.0.1:9222
 *
 * 选项：
 *   --app <student|admin>   目标应用（决定 origin 与默认账号）
 *   --user <username>       登录账号（student 默认 stu_smoke，admin 默认 admin）
 *   --pass <password>       密码（默认 Test123456）
 *   --origin <url>          页面来源地址（用于远程部署验证）
 *   --api-origin <url>      API 来源地址（远程默认与页面相同）
 *   --session-file <file>   从私有 JSON 文件读取令牌，不执行登录
 *   --anonymous             匿名访问，不注入登录态
 *   --path <path>           应用内路径，默认 /
 *   --shot <file>           截图输出路径（必填）
 *   --full-page             整页截图
 *   --wait <selector>       截图前等待该选择器出现（默认 networkidle）
 *   --console               打印页面 console 错误
 *   --viewport <W,H>        视口，默认 1440,900（仅无头模式）
 *   --cdp <endpoint>        接管运行中的 Chrome（connectOverCDP），不另起浏览器
 */
import { createRequire } from 'node:module';
import path from 'node:path';
import fs from 'node:fs';

// 定位全局 playwright（node 可执行文件上级的 lib/node_modules）
const globalModules = path.join(path.dirname(process.execPath), '..', 'lib', 'node_modules');
const requireGlobal = createRequire(path.join(globalModules, 'noop.js'));
let chromium;
try {
  ({ chromium } = requireGlobal('playwright'));
} catch {
  console.error('未找到全局 playwright：先执行 npm i -g playwright');
  process.exit(2);
}

const args = process.argv.slice(2);
const get = (name, dflt) => {
  const i = args.indexOf(name);
  return i >= 0 ? args[i + 1] : dflt;
};
const has = (name) => args.includes(name);

const APPS = {
  student: { origin: 'http://127.0.0.1:5183', base: '', sessionKey: 'educycle.student.session', defaultUser: 'stu_smoke' },
  admin: { origin: 'http://127.0.0.1:5184', base: '/admin', sessionKey: 'educycle.admin.session', defaultUser: 'admin' },
};

const appConfig = APPS[get('--app', '')];
if (!appConfig) {
  console.error('用法：ui-shot.mjs --app <student|admin> --path <path> --shot <file> [...]');
  process.exit(2);
}
const app = { ...appConfig, origin: get('--origin', appConfig.origin).replace(/\/$/, '') };
const apiOrigin = get('--api-origin', has('--origin') ? app.origin : 'http://127.0.0.1:8080').replace(/\/$/, '');
const user = get('--user', app.defaultUser);
const pass = get('--pass', 'Test123456');
const shotPath = get('--shot', '');
if (!shotPath) {
  console.error('缺少 --shot <file>');
  process.exit(2);
}
const [vw, vh] = (get('--viewport', '1440,900').split(',') ?? []).map((n) => Number(n.trim()) || 1440);
const waitSel = get('--wait', null);
const showConsole = has('--console');
const fullPage = has('--full-page');
const cdp = get('--cdp', null);
const targetPath = get('--path', '/');
const targetUrl = `${app.origin}${app.base}${targetPath}`;

let sessionValue = null;
if (!has('--anonymous')) {
  let tokens;
  if (has('--session-file')) {
    tokens = JSON.parse(fs.readFileSync(get('--session-file'), 'utf8'));
  } else {
    const loginRes = await fetch(`${apiOrigin}/api/v1/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: user, password: pass }),
    });
    if (!loginRes.ok) {
      console.error(`登录失败 ${user}: ${loginRes.status} ${await loginRes.text()}`);
      process.exit(1);
    }
    tokens = await loginRes.json();
  }
  const { accessToken, refreshToken, accessExpiresAt } = tokens;
  if (!accessToken || !refreshToken || !accessExpiresAt) {
    throw new Error('登录会话缺少必要令牌字段');
  }
  sessionValue = JSON.stringify({ accessToken, refreshToken, accessExpiresAt });
}

const errors = [];
let browser;
let closeBrowser = true;
try {
  // 1. 连接浏览器：CDP 接管活实例，或起临时无头实例
  if (cdp) {
    browser = await chromium.connectOverCDP(cdp);
    closeBrowser = false;
  } else {
    browser = await chromium.launch({ channel: 'chrome', headless: true });
  }

  const ctx = cdp ? browser.contexts()[0] : await browser.newContext({
    viewport: { width: vw, height: vh },
    storageState: {
      cookies: [],
      origins: sessionValue ? [{ origin: app.origin, localStorage: [{ name: app.sessionKey, value: sessionValue }] }] : [],
    },
  });

  // 2. 取页面：CDP 模式优先复用该应用已有标签页，否则新开
  let page = ctx.pages().find((p) => p.url().startsWith(app.origin));
  let pageCreated = false;
  if (!page) {
    page = await ctx.newPage();
    pageCreated = true;
  }
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  page.on('pageerror', (e) => errors.push(`pageerror: ${e.message}`));

  // 3. 打开目标页。CDP 模式先落到应用根路径注入 token（SPA 登录态在 localStorage），再进目标
  if (cdp && sessionValue) {
    await page.goto(`${app.origin}${app.base}/`, { waitUntil: 'load', timeout: 30000 });
    await page.evaluate(([k, v]) => localStorage.setItem(k, v), [app.sessionKey, sessionValue]);
  }
  await page.goto(targetUrl, { waitUntil: 'load', timeout: 30000 });
  await page.waitForTimeout(1000);
  if (sessionValue && page.url().includes('/login')) {
    await page.evaluate(([k, v]) => localStorage.setItem(k, v), [app.sessionKey, sessionValue]);
    await page.goto(targetUrl, { waitUntil: 'load', timeout: 30000 });
  }
  if (sessionValue && page.url().includes('/login')) {
    errors.push('登录会话未生效，页面返回登录入口');
  }
  if (waitSel) {
    await page.waitForSelector(waitSel, { timeout: 15000 });
  } else {
    await page.waitForLoadState('networkidle', { timeout: 15000 }).catch(() => {});
    await page.waitForTimeout(500);
  }

  // 4. 截图与诊断
  await page.screenshot({ path: shotPath, fullPage });
  console.log(`OK ${targetUrl} -> ${shotPath}${pageCreated ? '（新开标签页）' : '（复用已有标签页）'}`);
  if (showConsole && errors.length) {
    console.log('--- console errors ---');
    for (const e of errors) console.log(e);
    process.exitCode = 1;
  }
  if (pageCreated) await page.close();
} finally {
  if (closeBrowser) await browser.close();
  else browser.close().catch(() => {});
}

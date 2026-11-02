import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';

const studentRequire = createRequire(new URL('../apps/student/package.json', import.meta.url));
const ts = studentRequire('typescript');
const axios = studentRequire('axios');
const original = { accessToken: 'expired', refreshToken: 'valid', accessExpiresAt: '2026-01-01' };
const renewed = { accessToken: 'renewed', refreshToken: 'next', accessExpiresAt: '2027-01-01' };

// 使用现有 TypeScript 依赖加载实际客户端和会话模块；HTTP 由 Axios adapter 提供。
function loadTs(relativePath, overrides, storage) {
  const url = new URL(relativePath, import.meta.url);
  const require = createRequire(url);
  const module = { exports: {} };
  const output = ts.transpileModule(readFileSync(url, 'utf8'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
    fileName: fileURLToPath(url),
  }).outputText;
  const browser = { addEventListener() {}, setTimeout, clearTimeout };
  const run = new Function('require', 'module', 'exports', 'localStorage', 'window', 'BroadcastChannel', output);
  run((name) => overrides[name] ?? require(name), module, module.exports, storage, browser, undefined);
  return module.exports;
}

function setup(app, refresh) {
  const values = new Map([['session', JSON.stringify(original)]]);
  const storage = {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: (key) => values.delete(key),
  };
  const { api, bindSession } = loadTs('../packages/api/src/client.ts', {}, storage);
  const { useSession } = loadTs(`../apps/${app}/src/store/session.ts`, {
    '@educycle/api': { getMe: () => api.get('/me') },
    '../config': { SESSION_KEY: 'session' },
  }, storage);
  const sentTokens = [];
  let refreshCalls = 0;
  const response = (config, data) => ({ status: 200, data, config, headers: {}, statusText: 'OK' });
  api.http.defaults.adapter = async (config) => {
    sentTokens.push(config.headers.Authorization);
    if (config.headers.Authorization !== 'Bearer renewed') {
      throw new axios.AxiosError('Expired', 'ERR_BAD_REQUEST', config, null, {
        ...response(config, { code: 'UNAUTHENTICATED' }), status: 401,
      });
    }
    return response(config, { id: '1', nickname: 'session-check' });
  };
  api.raw.defaults.adapter = async (config) => {
    refreshCalls++;
    return response(config, await refresh());
  };
  bindSession({
    getTokens: () => useSession.getState().tokens,
    setTokens: (tokens) => useSession.getState().setTokens(tokens),
    isLive: () => useSession.getState().live,
    onSessionExpired: () => useSession.getState().reset(),
  });
  return { useSession, sentTokens, storage, refreshCalls: () => refreshCalls };
}

for (const app of ['student', 'admin']) {
  test(`${app}: startup refresh persists tokens and restores the user`, async () => {
    const context = setup(app, async () => renewed);
    await context.useSession.getState().loadInitial();
    const session = context.useSession.getState();
    assert.equal(session.status, 'authenticated');
    assert.equal(session.user.id, '1');
    assert.deepEqual(session.tokens, renewed);
    assert.deepEqual(JSON.parse(context.storage.getItem('session')), renewed);
    assert.equal(context.refreshCalls(), 1);
    assert.deepEqual(context.sentTokens, ['Bearer expired', 'Bearer renewed']);
  });

  test(`${app}: a failed refresh clears the session`, async () => {
    const context = setup(app, async () => { throw new Error('refresh rejected'); });
    await context.useSession.getState().loadInitial();
    assert.equal(context.useSession.getState().status, 'anonymous');
    assert.equal(context.useSession.getState().tokens, null);
    assert.equal(context.storage.getItem('session'), null);
  });

  test(`${app}: logout during startup prevents a late response from restoring the session`, async () => {
    let finishRefresh;
    let notifyStarted;
    const started = new Promise((resolve) => { notifyStarted = resolve; });
    const pending = new Promise((resolve) => { finishRefresh = resolve; });
    const context = setup(app, () => { notifyStarted(); return pending; });
    const restoring = context.useSession.getState().loadInitial();
    await started;
    context.useSession.getState().reset();
    finishRefresh(renewed);
    await restoring;
    const session = context.useSession.getState();
    assert.equal(session.status, 'anonymous');
    assert.equal(session.live, false);
    assert.equal(session.tokens, null);
    assert.equal(session.user, null);
    assert.equal(context.storage.getItem('session'), null);
  });
}

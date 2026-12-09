#!/usr/bin/env node
/**
 * 演示数据生成脚本（仅本地开发用，走真实 API 生成全链路数据后倒填时间线）。
 *
 * 用法：
 *   node deploy/seed-demo.mjs                 生成演示数据（默认量级，含时间倒填）
 *   node deploy/seed-demo.mjs --no-backfill   生成但不倒填时间（时间戳保持当前）
 *   node deploy/seed-demo.mjs --clean         删除全部 demo_ 用户及其关联数据
 *
 * 说明：
 * - 伪用户以 demo_ 前缀入库（is_demo=true），统计默认排除、台账 CSV 带 demo 标记；
 * - 订单仅发生在 demo_ 用户之间，--clean 可完整还原；
 * - 反馈（user_feedback）匿名不落库提交者，--clean 按生成时记录的 id 区间删除；
 * - 前置条件：后端 8080 与 educycle-postgres 容器均在运行（./deploy/start.sh）。
 */
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

// ---------- 参数 ----------
const args = process.argv.slice(2);
const has = (n) => args.includes(n);
const CLEAN = has('--clean');
const BACKFILL = !has('--no-backfill');
const BASE = 'http://127.0.0.1:8080/api/v1';
const DB = { container: 'educycle-postgres', user: 'educycle', db: 'educycle' };
const STATE_FILE = path.join(path.dirname(fileURLToPath(import.meta.url)), '.seed-demo-state.json');

// 量级（可用 SEED_* 环境变量覆盖，如 SEED_USERS=4 小批量试跑）
const envN = (k, d) => Number(process.env['SEED_' + k]) || d;
const N = {
  users: envN('USERS', 22),
  // 走认证流程的用户数（前 N.verified 个）；其余只注册不认证，使注册数>认证数更真实
  verified: envN('VERIFIED', 14),
  items: envN('ITEMS', 24),
  demands: envN('DEMANDS', 12),
  orders: envN('ORDERS', 18),
  ordersFromDemand: envN('FROM_DEMAND', 3),
  feedback: envN('FEEDBACK', 60),
  tickets: envN('TICKETS', 8),
  expenses: envN('EXPENSES', 4),
};

// ---------- 随机工具 ----------
const rf = (a, b) => a + Math.random() * (b - a);
const ri = (a, b) => Math.floor(rf(a, b + 1));
const pick = (arr) => arr[Math.floor(Math.random() * arr.length)];
const chance = (p) => Math.random() < p;
const HOUR = 3600e3, DAY = 24 * HOUR;
const fmtTz = (ms) => new Date(ms).toISOString();
const fmtDate = (ms) => new Date(ms).toISOString().slice(0, 10);

// ---------- psql ----------
function psql(sql, { tuple = false } = {}) {
  const r = spawnSync('docker', [
    'exec', '-e', 'PGPASSWORD=educycle', DB.container,
    'psql', '-U', DB.user, '-d', DB.db, '-v', 'ON_ERROR_STOP=1', '-q',
    ...(tuple ? ['-t', '-A'] : []), '-c', sql,
  ], { encoding: 'utf8' });
  if (r.status !== 0) {
    console.error('psql 失败：\n' + (r.stderr || r.stdout));
    throw new Error('psql 执行失败');
  }
  return tuple ? r.stdout.trim() : r.stdout;
}
const q = (s) => `'${String(s).replaceAll("'", "''")}'`;

// ---------- HTTP ----------
const tokens = new Map(); // username -> accessToken
async function api(user, method, p, body, { retries = 3, params } = {}) {
  const headers = { Authorization: `Bearer ${tokens.get(user)}` };
  const isForm = typeof FormData !== 'undefined' && body instanceof FormData;
  if (!isForm && body != null) headers['Content-Type'] = 'application/json';
  const qs = params ? '?' + new URLSearchParams(Object.entries(params).filter(([, v]) => v != null)).toString() : '';
  let lastErr;
  for (let i = 0; i < retries; i++) {
    const res = await fetch(BASE + p + qs, {
      method,
      headers,
      body: body == null ? undefined : isForm ? body : JSON.stringify(body),
    });
    if (res.status === 429 || res.status >= 500) {
      lastErr = new Error(`${method} ${p} -> ${res.status}`);
      await new Promise((r) => setTimeout(r, 400 * (i + 1)));
      continue;
    }
    if (!res.ok) {
      let detail = '';
      try { detail = JSON.stringify(await res.json()); } catch { /* ignore */ }
      throw new Error(`${method} ${p} -> ${res.status} ${detail}`);
    }
    return res.json().catch(() => null);
  }
  throw lastErr;
}

// 1x1 透明 PNG（认证材料占位图，用户已确认不需要真实图片）
const PNG_1X1 = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==',
  'base64',
);
async function upload(user, purpose, name = 'placeholder.png') {
  const fd = new FormData();
  fd.append('file', new Blob([PNG_1X1], { type: 'image/png' }), name);
  fd.append('purpose', purpose);
  return api(user, 'POST', '/files', fd);
}

// ---------- 内容池 ----------
const SURNAMES = ['陈', '林', '黄', '王', '李', '张', '刘', '杨', '赵', '周', '吴', '徐', '孙', '马', '朱', '胡', '郭', '何', '高', '罗'];
const GIVEN = ['子墨', '雨桐', '浩然', '欣怡', '俊杰', '诗涵', '泽宇', '静怡', '明轩', '嘉怡', '宇轩', '思远', '若曦', '承宇', '梦琪', '文昊', '语嫣', '天翊', '可欣', '锦程', '婉婷', '皓宇'];
const GRADES = ['大一', '大二', '大三', '大三', '大四', '研一', '研二'];

const BOOKS = ['高等数学（上）', '高等数学（下）', '线性代数', '概率论与数理统计', '操作系统原理', '数据结构（C 语言版）', '计算机网络', '微观经济学', '有机化学', '临床医学导论', '大学物理（力学）', '毛概 2024 版'];

const ITEM_POOL = {
  TEXTBOOK: {
    attrs: () => ({
      title: pick(BOOKS),
      publisher: pick(['高等教育出版社', '机械工业出版社', '人民邮电出版社', '清华大学出版社']),
      edition: pick(['第七版', '第四版', '第五版', '2023版']),
    }),
    titles: BOOKS,
    desc: ['上学期课用完了，几乎没翻过，9 成新以上。', '结课清仓，笔记都在旁边，不影响使用。', '保真教材，无涂画，随书资料齐全。'],
    sale: [3, 15], daily: [1, 5], deposit: [10, 30],
  },
  FORMAL_WEAR: {
    attrs: () => ({ size: pick(['S', 'M', 'L', 'L', 'XL', 'XXL']), color: pick(['黑色', '深灰', '藏青', '白色']) }),
    titles: ['面试西装套装（西装+西裤）', '男士两粒扣西装外套', '女士面试职业套装', '白色正装衬衫（全新吊牌）', '黑色皮鞋 42 码', '深灰西裤（仅试穿）', '领带+皮带套装', '藏青西装三件套'],
    desc: ['秋招面试穿了一次，已干洗，无污渍。', '全新没穿过，尺码不合适转让。', '穿了两次，保存很好，可当面验货。', '毕业前最后清仓，价格可小刀。'],
    sale: [60, 280], daily: [6, 15], deposit: [30, 100],
  },
  DIGITAL_ACCESSORY: {
    attrs: () => ({
      brand: pick(['安克', '苹果', '罗技', '雷蛇', '小米', '索尼']),
      model: pick(['65W 氮化镓充电器', 'AirPods Pro 2', 'MX Master 3S', '87 键机械键盘', 'iPad 二代笔', 'WH-1000XM4']),
      interface: pick(['USB-C', 'Lightning', '其他']),
    }),
    titles: ['65W 氮化镓充电器（双 C 口）', '苹果耳机（带收纳盒）', '87 键机械键盘（茶轴）', '罗技无线鼠标', '平板手写笔', '头戴降噪耳机', '显示器增高架', '扩展坞 Type-C'],
    desc: ['用了半年，功能完好，无磕碰。', '换了新的出旧的，配件齐全。', '实验室用不完，出给需要短租的同学。'],
    sale: [10, 180], daily: [2, 10], deposit: [20, 80],
  },
};
const DEMAND_TITLES = [
  ['求租一套面试西装', '下周三组终面，想租一天，M 码黑色优先。'],
  ['想租高数教材一周', '期末补考需要，想租几天看完还。'],
  ['求租投影仪', '社团路演要用两天，带幕布更好。'],
  ['想租机械键盘', '键盘摔坏了，先租一个顶两周。'],
  ['求租西装衬衫套装', '校招群面需要，L 码，深色系。'],
  ['想租降噪耳机', '图书馆太吵，想租一个用几天。'],
  ['求租显示器', '宿舍没地方放台式机，租一个月。'],
  ['想租平板', '上网课要用，随便什么型号都行。'],
  ['求租正装皮鞋', '面试穿，42 或 43 码。'],
  ['想租充电器套装', '出差一周，65W 以上的都行。'],
  ['求租西裤', '裤子丢了，先租一条顶到毕业答辩。'],
  ['想租手写笔', '画板作业要用，租一周。'],
];

const CHAT_Q = ['你好，这个还在吗？', '在的哈，方便的话我可以看看细节。', '成色怎么样？有没有瑕疵？', '可以周末面交吗？', '价格还能聊吗？', '好的，那我约个时间。'];
const CHAT_A = ['在的～', '在的，你可以先看图片。', '九成新，基本没怎么用过。', '周末都可以，图书馆前也行。', '价格可以小刀，诚心要的话。', '行，你定时间我配合。'];

const FEEDBACK = {
  BUG: [
    '搜索商品后切换筛选，结果列表没刷新', '面交拍照后返回再提交，照片选不上了', '求租墙列表往下滑会跳动一下', '聊天里刷新页面后交易约定卡片不显示了',
    '消息角标数字和实际未读对不上', '上传图片偶尔提示网络错误，但实际已经传成功了', '手机端我的订单页右侧内容被遮住一点', '订单时间线在某个节点顺序是乱的',
    '举报提交后按钮一直转圈，要刷新才变', '商品列表第一次进有时会空白，刷新就有了', '登录验证码过期了不会自动换新的', '面交地点填长一点就超出输入框了',
    '订单完成后评价入口过一会儿才出现', '导出 CSV 用 WPS 打开有乱码', '押金大于 0 时归还声明的输入框提示不够明确', '站内通知的内容被截断了，点进去才完整',
    '修改面交时间后对方那边还显示旧时间', '求租墙候选商品点进详情偶尔 404', '4G 网络下商品页加载慢', '撤回约定后重新发同样的内容会提示重复',
  ],
  SUGGESTION: [
    '面交地点希望能按宿舍楼筛选', '商品详情能放多张图吗，现在一张不够看', '希望商品页能一键复制链接分享给同学', '求租墙希望能显示相似商品推荐',
    '商品卡片显示物主的成交次数会更让人放心', '希望聊天里能发语音消息', '求租帖能加个急租标记吗', '聊天里希望有快捷举报入口',
    '商品列表希望能按租期长短筛选', '评价页希望支持按星级筛选', '希望能收藏商品，下次直接看', '归还截止前希望有强提醒通知',
    '商品详情希望能看到物主的其他商品', '希望能保存搜索历史', '交接单希望能自定义补充检查项', '毕业季希望能出个一键转卖海报',
    '希望有全新未拆封的标签', '订单卡片上希望能直接显示面交地点', '聊天里希望能快捷回复常用语', '管理端希望能看租客的租赁次数统计',
    '通知中心希望支持按类型筛选', '首页希望能有面交日活动的日历', '求租墙希望支持一键报价', '希望评价能上传图片',
    '希望有深色模式', '商品希望能标记可租日期范围', '希望面交后能自动发个提醒', '希望订单支持延期归还的自助申请', '希望有校园卡认证自动填学号', '希望聊天置顶商品链接',
  ],
  OTHER: [
    '平台很好用，交接单这个设计很贴心', '第一次在这里完成交易，流程很顺', '有学生运营志愿者可以报名吗？想参与',
    '寒假平台会停吗？我东西还在架上', '清洁费定价合理，支持', '会继续推荐给我室友用的',
    '正装尺码全不全？我比较高', '体验不错，就是希望真图再多点', '管理员回复挺快的，好评',
    '冬天的羽绒服可以挂吗？', '求租匹配挺准的，省了不少事', '已经帮三个同学完成面交了',
    '学校其他校区能用吗？', '希望开学季能搞个线下市集', '整体满意，小问题慢慢优化就好', '答辩加油！',
  ],
};

const REVIEWS = {
  5: ['交易很顺利，东西和描述一致。', '人很好，下次还来。', '很快，推荐朋友也用。', '面交效率高，东西没问题。', '第二次租了，一直很稳。'],
  4: ['总体不错，东西如描述。', '交易顺利，就是面交时间改了一次。', '可以，下次继续。'],
  3: ['东西还行，沟通稍微慢了点。', '基本满意，瑕疵描述可以更细。'],
  2: ['和描述有点出入，但总体能接受。'],
};
const REVIEW_WEIGHTS = [[5, 0.6], [4, 0.25], [3, 0.1], [2, 0.05]];

const TICKETS = [
  ['BUG', '上传图片偶尔失败', '在商品发布页传第二张图的时候提示失败，但刷新后图片又出现了，重复传会报错。', 'RESOLVED'],
  ['SUGGESTION', '希望面交地点支持宿舍楼筛选', '不同宿舍楼的同学面交不方便，希望能在筛选里加宿舍楼。', 'IN_PROGRESS'],
  ['BUG', '订单时间线顺序错乱', '完成订单的时间线里，交接确认显示在提交之前，看着有点混乱。', 'RESOLVED'],
  ['OTHER', '怎么修改密码？', '想换一个复杂点的密码，没找到入口。', 'RESOLVED'],
  ['BUG', '搜索关键词无反应', '搜索「键盘」没有任何结果，但列表里明明有。', 'IN_PROGRESS'],
  ['SUGGESTION', '评价希望支持图片', '交易后想给东西拍个照附在评价里。', 'OPEN'],
  ['OTHER', '寒假还能用吗？', '我寒假回家前想把手里的书租出去，平台寒假会维护吗？', 'RESOLVED'],
  ['BUG', '聊天通知没收到', '对方发了约定，我没有收到站内通知，过了一小时才看到。', 'RESOLVED'],
];
const TICKET_REPLIES = [
  '收到，已记录，下个版本修复。', '感谢反馈，这个需求已加入排期。', '抱歉给您带来困扰，已修复，请再试。',
  '在「我的-账户安全」里可以修改。', '收到，正在排查，有结果会同步。', '好的，先记下来了。',
  '寒假正常开放，面交日会暂停，线上功能可用。', '已定位为通知去重逻辑问题，修复中。',
];

// ---------- 阶段 0：用户 ----------
function buildUsers() {
  const used = new Set();
  const users = [];
  for (let i = 0; i < N.users; i++) {
    let username;
    do { username = `demo_${Math.random().toString(36).slice(2, 8)}`; } while (used.has(username));
    used.add(username);
    const fullName = pick(SURNAMES) + pick(GIVEN);
    users.push({
      username,
      nickname: `${fullName.slice(0, 2)}·${pick(GRADES)}`,
      fullName,
      studentNo: `${ri(2021, 2025)}0${ri(1, 5)}${String(ri(100000, 999999))}`,
      anchor: 0, // 倒填阶段计算
    });
  }
  // 学号唯一
  const seen = new Set();
  for (const u of users) { while (seen.has(u.studentNo)) u.studentNo = `${ri(2021, 2025)}0${ri(1, 5)}${ri(100000, 999999)}`; seen.add(u.studentNo); }
  return users;
}

async function createUsers(users) {
  const hash = psql(`select password_hash from app_user where username = 'stu_smoke'`, { tuple: true });
  if (!hash) throw new Error('未找到 stu_smoke 账号（用于取统一密码哈希）');
  const rows = users.map((u) =>
    `('${u.username}', '${hash}', ${q(u.nickname)}, 'default', 'UNVERIFIED', 'ACTIVE', 'STUDENT', true)`
  ).join(',\n');
  psql(`insert into app_user (username, password_hash, nickname, school, auth_status, account_status, role, is_demo)
values ${rows};`);
  for (const u of users) {
    const r = await api(u.username, 'POST', '/auth/login', { username: u.username, password: 'Test123456' });
    tokens.set(u.username, r.accessToken);
  }
  console.log(`  用户 ${users.length} 个已创建并登录`);
}

// ---------- 阶段 1：认证 ----------
async function verifyAll(users, admin) {
  const pending = [];
  for (const u of users) {
    const f = await upload(u.username, 'VERIFICATION_PROOF');
    u.proofFileId = f.fileId;
    const r = await api(u.username, 'POST', '/verifications', {
      fullName: u.fullName, studentNo: u.studentNo, proofFileId: f.fileId,
    });
    pending.push({ u, id: r.id });
  }
  for (const { u, id } of pending) {
    await api(admin, 'POST', `/admin/verifications/${id}/approve`);
    u.verified = true;
  }
  console.log(`  认证 ${pending.length} 份已提交并审核通过`);
}

// ---------- 阶段 2：商品与求租 ----------
function cents(min, max) { return ri(min, max) * 100; }

async function createItems(users, admin) {
  const cats = await api(users[0].username, 'GET', '/categories');
  const byCode = Object.fromEntries(cats.map((c) => [c.code, c]));
  const owners = users.slice(0, 14);
  const items = [];
  for (let i = 0; i < N.items; i++) {
    const owner = owners[i % owners.length];
    const code = i % 3 === 0 ? 'TEXTBOOK' : i % 3 === 1 ? 'FORMAL_WEAR' : 'DIGITAL_ACCESSORY';
    const c = ITEM_POOL[code];
    const cat = byCode[code];
    const forRent = chance(0.65);
    const forSale = !forRent || chance(0.4);
    const withFee = forRent && chance(0.5);
    const item = {
      categoryId: cat.id,
      title: pick(c.titles),
      description: pick(c.desc),
      conditionGrade: pick(['LIKE_NEW', 'VERY_GOOD', 'VERY_GOOD', 'GOOD', 'FAIR']),
      flaws: chance(0.4) ? pick(['封面有轻微磨损', '边角有磕碰', '使用痕迹轻微', '']) : '',
      accessories: code === 'FORMAL_WEAR' ? ['衣架'] : code === 'DIGITAL_ACCESSORY' ? ['原包装盒', '数据线'] : ['随书讲义'],
      attrs: c.attrs(),
      forSale, forRent,
      salePriceCents: forSale ? cents(...c.sale) : undefined,
      dailyRentCents: forRent ? cents(...c.daily) : undefined,
      depositCents: forRent ? cents(...c.deposit) : 0,
      serviceFeeCents: withFee ? ri(3, 5) * 100 : 0,
      serviceFeeNote: withFee ? '含归还后清洁服务费' : '',
      submit: true,
    };
    const r = await api(owner.username, 'POST', '/items', item);
    await api(admin, 'POST', `/admin/items/${r.id}/approve`);
    items.push({ id: r.id, ownerId: owner, code, forSale, forRent,
      salePriceCents: item.salePriceCents, dailyRentCents: item.dailyRentCents,
      depositCents: item.depositCents, accessories: item.accessories, title: item.title });
  }
  console.log(`  商品 ${items.length} 件已发布并审核通过`);
  return items;
}

async function createDemands(users, items, admin) {
  const cats = await api(users[0].username, 'GET', '/categories');
  const byCode = Object.fromEntries(cats.map((c) => [c.code, c]));
  const places = await api(users[0].username, 'GET', '/meeting-places');
  const demands = [];
  for (let i = 0; i < N.demands; i++) {
    const pub = users[(i * 2 + 1) % users.length];
    const code = pick(['TEXTBOOK', 'FORMAL_WEAR', 'DIGITAL_ACCESSORY']);
    const [title, purpose] = DEMAND_TITLES[i % DEMAND_TITLES.length];
    const dailyMax = { TEXTBOOK: 500, FORMAL_WEAR: 1500, DIGITAL_ACCESSORY: 1000 }[code] ?? 1000;
    const usePlace = chance(0.7) && places.length > 0;
    const r = await api(pub.username, 'POST', '/demands', {
      title, purpose, categoryId: byCode[code].id,
      startDate: fmtDate(Date.now() + DAY), returnDate: fmtDate(Date.now() + ri(2, 4) * DAY),
      maxDailyRentCents: dailyMax,
      requiredAttrs: code === 'TEXTBOOK' ? { title: '高等数学' } : code === 'FORMAL_WEAR' ? { size: pick(['M', 'L']) } : { brand: '苹果' },
      depositBudgetCents: chance(0.5) ? ri(20, 100) * 100 : null,
      meetingPlaceId: usePlace ? pick(places).id : null,
      meetingPlaceText: usePlace ? null : pick(['三教大厅', '宿舍区门口', '食堂二楼']),
      submit: true,
    });
    await api(admin, 'POST', `/admin/demands/${r.id}/approve`);
    demands.push({ id: r.id, publisherId: pub, code });
  }
  console.log(`  求租 ${demands.length} 条已发布并审核通过`);
  return demands;
}

// ---------- 阶段 3：订单 ----------
const now = () => Date.now();

function newId() { return randomUUID().replaceAll('-', ''); }

async function sendChat(buyer, owner, convId, plan) {
  const n = ri(2, 4);
  const msgs = [];
  for (let i = 0; i < n; i++) {
    const sender = i % 2 === 0 ? buyer : owner;
    const r = await api(sender.username, 'POST', `/conversations/${convId}/messages`, {
      text: i % 2 === 0 ? pick(CHAT_Q) : pick(CHAT_A), clientMsgId: newId(),
    });
    msgs.push(r.id);
  }
  plan.msgIds = msgs;
}

async function makeOrder(o, { buyer, owner, item, demand }) {
  const plan = { buyer, owner, item, itemId: item.id, demandId: demand?.id ?? null, type: o, rentDays: 0 };
  // 会话
  let convId;
  if (demand) {
    const r = await api(owner.username, 'POST', `/demands/${demand.id}/contact`, { itemId: item.id, message: pick(['你好，我有一件合适的，方便看看吗？', '求租帖看到了，我这有现货，聊一下？']) });
    convId = r.conversationId;
    plan.contactId = r.contactId;
  } else {
    const r = await api(buyer.username, 'POST', '/conversations', { kind: 'ITEM', itemId: item.id });
    convId = r.id;
  }
  plan.convId = convId;
  await sendChat(buyer, owner, convId, plan);

  // 约定（求租会话仅物主可发起）
  const initiator = demand ? owner : (chance(0.7) ? owner : buyer);
  const places = await api(initiator.username, 'GET', '/meeting-places') ?? [];
  const usePlace = places.length > 0 && chance(0.75);
  const place = usePlace ? pick(places).id : null;
  const placeText = place ? null : pick(['图书馆前广场', '学生事务楼大厅', '宿舍区门口', '三教大厅']);
  const body = {
    orderType: o, meetingPlaceId: place, meetingPlaceText: placeText,
    meetingTime: fmtTz(now() + 2 * HOUR), idempotencyKey: newId(),
  };
  if (demand) body.itemId = item.id;
  if (o === 'SALE') {
    body.finalPriceCents = Math.round(item.salePriceCents * rf(0.88, 1.0));
    plan.price = body.finalPriceCents;
  } else {
    plan.rentDays = ri(1, 5);
    body.rentDays = plan.rentDays;
    body.startDate = fmtDate(now() + DAY);
    body.baseRentCents = Math.round(item.dailyRentCents * plan.rentDays * rf(0.9, 1.0));
    body.depositCents = item.depositCents;
    body.returnMeetingTime = fmtTz(now() + 2 * HOUR + plan.rentDays * DAY);
    plan.price = body.baseRentCents;
    plan.deposit = item.depositCents;
  }
  const summary = await api(initiator.username, 'POST', `/conversations/${convId}/agreements`, body);
  plan.orderId = summary.id;
  plan.initiatorId = initiator;
  // 对方确认
  const other = initiator === owner ? buyer : owner;
  await api(other.username, 'POST', `/orders/${summary.id}/accept`, { revision: summary.agreementRevision });

  // 交接（提交方为物主；提交后查列表拿 handover id，对方确认）
  plan.handoverIds = {};
  const sub = async (kind, extra = {}) => {
    const tpl = await api(owner.username, 'GET', '/handovers/template', null, { params: { orderId: plan.orderId, kind } });
    const labels = [...(tpl.baseChecklist ?? []), ...(tpl.aiExtraItems ?? [])];
    // 绝大多数检查项 OK，偶发一项 BAD 带说明（真实感）
    const badAt = chance(0.15) && labels.length ? ri(0, labels.length - 1) : -1;
    const req = {
      kind,
      checklist: labels.map((label, i) =>
        i === badAt ? { label, result: 'BAD', note: pick(['有轻微磨损，双方已确认', '配件少一件，已备注', '边角磕碰，照片已拍']) } : { label, result: 'OK' }),
      accessories: item.accessories,
      fileIds: [],
      settlementSummary: { offlineSettled: true, ...extra },
    };
    if (kind === 'RETURN') req.itemState = chance(0.8) ? 'AVAILABLE' : 'OFF_SHELF';
    await api(owner.username, 'POST', `/orders/${plan.orderId}/handovers`, req);
    const list = await api(buyer.username, 'GET', `/orders/${plan.orderId}/handovers`);
    const rec = (list ?? []).filter((h) => h.kind === kind && String(h.submittedBy) === String(owner.id)).slice(-1)[0];
    plan.handoverIds[kind] = rec?.id ?? null;
    if (rec?.id) await api(buyer.username, 'POST', `/handovers/${rec.id}/confirm`);
  };
  if (o === 'SALE') {
    await sub('SALE');
  } else {
    await sub('RENT_OUT');
    const full = item.depositCents > 0 && chance(0.2);
    const deduction = full || item.depositCents === 0 ? 0 : Math.round(item.depositCents * rf(0.1, 0.4));
    await sub('RETURN', item.depositCents > 0 ? {
      depositRefundCents: item.depositCents - deduction,
      depositDeductionCents: deduction,
      ...(deduction > 0 ? { deductionReason: pick(['有轻微使用痕迹', '延迟归还一天', '配件缺失一件']) } : {}),
    } : {});
    if (deduction === 0) plan.depositFullRefund = true;
  }
  // 评价
  plan.reviewScores = {};
  for (const actor of [buyer, owner]) {
    const [score] = pick(REVIEW_WEIGHTS);
    await api(actor.username, 'POST', `/orders/${plan.orderId}/reviews`, {
      score, content: pick(REVIEWS[score]),
    });
    plan.reviewScores[actor.username] = score;
  }
  return plan;
}

async function createOrders(users, items, demands) {
  const orderCount = N.orders;
  const fromDemand = Math.min(N.ordersFromDemand, demands.length);
  const rentItems = items.filter((i) => i.forRent);
  const usedItems = new Set();
  const orders = [];

  // 求租链路：物主主动联系求租帖发布者，买家必须是需求发布者
  for (let i = 0; i < fromDemand; i++) {
    const demand = demands[i];
    const item = rentItems.find((x) => !usedItems.has(x.id) && x.ownerId.username !== demand.publisherId.username);
    if (!item) break;
    usedItems.add(item.id);
    orders.push(await makeOrder('RENTAL', { buyer: demand.publisherId, owner: item.ownerId, item, demand }));
  }
  // 其余订单（商品会话链路）
  for (let i = fromDemand; i < orderCount; i++) {
    const isRent = i % 2 === 0; // 租赁/出售交替
    const pool = items.filter((x) => !usedItems.has(x.id) && (isRent ? x.forRent : x.forSale));
    const fallback = items.filter((x) => !usedItems.has(x.id));
    const item = pool[0] ?? fallback[0];
    if (!item) break;
    usedItems.add(item.id);
    const owner = item.ownerId;
    const buyer = users.find((u) => u.username !== owner.username
      && !orders.some((o) => o.buyer.username === u.username && o.owner.username === owner.username));
    if (!buyer) break;
    const type = isRent && item.forRent ? 'RENTAL' : item.forSale ? 'SALE' : 'RENTAL';
    orders.push(await makeOrder(type, { buyer, owner, item, demand: null }));
  }
  // 剩余求租：部分关闭
  const usedDemands = new Set(orders.map((o) => o.demandId).filter(Boolean));
  let closed = 0;
  for (const d of demands) {
    if (usedDemands.has(d.id) || closed >= 2) continue;
    await api(d.publisherId.username, 'POST', `/demands/${d.id}/close`, { resolved: false });
    closed++;
  }
  console.log(`  订单 ${orders.length} 单全链路完成（含交接、归还、评价）`);
  return orders;
}

// ---------- 阶段 4：反馈与工单 ----------
async function createFeedback(users) {
  const pool = { BUG: [...FEEDBACK.BUG], SUGGESTION: [...FEEDBACK.SUGGESTION], OTHER: [...FEEDBACK.OTHER] };
  const made = [];
  for (let i = 0; i < N.feedback; i++) {
    const cat = pick(['BUG', 'SUGGESTION', 'SUGGESTION', 'SUGGESTION', 'OTHER']);
    const arr = pool[cat];
    if (arr.length === 0) continue;
    const content = arr.splice(Math.floor(Math.random() * arr.length), 1)[0];
    const user = pick(users);
    await api(user.username, 'POST', '/feedbacks', { category: cat, content });
    made.push({ user: user.username, cat });
  }
  console.log(`  反馈 ${made.length} 条已提交`);
  return made;
}

async function createTickets(users, admin) {
  const made = [];
  for (let i = 0; i < N.tickets; i++) {
    const [cat, title, content, endStatus] = TICKETS[i];
    const user = users[(i * 3 + 2) % users.length];
    const t = await api(user.username, 'POST', '/tickets', {
      clientRequestId: newId(), category: cat, title, content,
      pagePath: pick(['/items', '/home', '/orders', '/demands', null]), fileIds: [],
    });
    const reply = await api(admin, 'POST', `/admin/tickets/${t.id}/replies`, {
      content: TICKET_REPLIES[i], fileIds: [], version: t.version,
      status: endStatus === 'OPEN' ? undefined : endStatus,
    });
    made.push({ id: t.id, user: user.username, final: endStatus, lastVersion: reply.version });
  }
  console.log(`  工单 ${made.length} 个已创建并回复`);
  return made;
}

async function createExpenses(users, orders) {
  const admin = 'admin';
  const pool = [
    ['清洁耗材（抹布/消毒液）', 3500], ['交接单与海报打印', 2200], ['面交日桌椅租用的场地费', 6000], ['清洁耗材补充', 1800],
  ];
  for (let i = 0; i < N.expenses; i++) {
    const [name, amt] = pool[i];
    await api(admin, 'POST', '/admin/ledger/service', {
      itemName: name, amountCents: amt, providerId: users[i].id, payeeId: users[i].id,
      note: name, orderId: orders[i % orders.length]?.orderId ?? null,
    });
  }
  console.log(`  平台费用台账 ${N.expenses} 条已录入`);
}

// ---------- 阶段 5：时间倒填 ----------
function backfill({ users, orders, items, demands, tickets, feedbackMade, runStart }) {
  const nowMs = Date.now();
  // 1) 订单里程碑
  for (const o of orders) {
    const b = o.buyer, ow = o.owner;
    const span = o.type === 'SALE' ? 2 * DAY + 36 * HOUR : (o.rentDays + 2) * DAY + 36 * HOUR;
    o.tAgree = nowMs - span - rf(6, 30) * HOUR;
    o.tLock = o.tAgree + rf(4, 90) * 60e3;
    if (o.type === 'SALE') {
      o.tMeet = o.tAgree + rf(0.5, 1.6) * DAY;
      o.tConfirm = o.tMeet + rf(3, 20) * 60e3;
      o.tComplete = o.tConfirm;
    } else {
      o.tMeet = o.tAgree + rf(0.5, 1.5) * DAY;
      o.tConfirm = o.tMeet + rf(3, 20) * 60e3;
      o.tReturn = o.tConfirm + o.rentDays * DAY + rf(-3, 6) * HOUR;
      o.tRetConfirm = o.tReturn + rf(3, 30) * 60e3;
      o.tComplete = o.tRetConfirm;
    }
    o.tReview = o.tComplete + rf(1, 48) * HOUR;
    o.tConv = o.tAgree - rf(8, 120) * 60e3;
    // 用户锚点：早于其最早订单
    for (const u of [b, ow]) {
      const need = o.tAgree - rf(1, 8) * DAY;
      if (!u.anchor || need < u.anchor) u.anchor = need;
    }
  }
  // 无订单用户：3~25 天前（偏近期）
  for (const u of users) {
    if (!u.anchor) u.anchor = nowMs - (3 + 22 * Math.pow(Math.random(), 2)) * DAY;
    u.anchor = Math.min(u.anchor, nowMs - 24 * HOUR);
    u.tVSub = u.anchor + rf(5, 40) * 60e3;
    u.tVRev = u.tVSub + rf(1, 12) * HOUR;
  }
  // 商品时间：晚于认证、早于其首次订单
  for (const it of items) {
    const owner = users.find((u) => u.username === it.ownerId.username);
    const firstAgree = orders.filter((o) => o.itemId === it.id).map((o) => o.tAgree).sort((a, b2) => a - b2)[0];
    it.tItem = Math.min(owner.tVRev + rf(1, 72) * HOUR, firstAgree ? firstAgree - rf(1, 12) * HOUR : nowMs - rf(6, 24) * HOUR);
    it.tItem = Math.max(it.tItem, owner.tVRev + HOUR);
    it.tRev = it.tItem + rf(1, 12) * HOUR;
  }
  // 求租时间
  for (const d of demands) {
    const pub = users.find((u) => u.username === d.publisherId.username);
    const order = orders.find((o) => o.demandId === d.id);
    if (order) {
      d.tDem = Math.max(order.tAgree - rf(0.5, 3) * DAY, pub.tVRev + HOUR);
      d.tRev = d.tDem + rf(1, 12) * HOUR;
      d.start = order.tMeet; d.ret = order.tMeet + (order.rentDays + 1) * DAY;
      d.resolved = order.tComplete;
    } else {
      d.tDem = Math.min(pub.tVRev + rf(0, 72) * HOUR, nowMs - rf(2, 15) * DAY);
      d.tRev = d.tDem + rf(1, 12) * HOUR;
      // 未成交的求租保留未来日期（仍是 ACTIVE）
      d.start = null; d.ret = null; d.resolved = null;
    }
  }
  // 工单时间
  for (const t of tickets) {
    const u = users.find((x) => x.username === t.user);
    t.t0 = Math.min(u.tVRev + rf(1, 48) * HOUR, nowMs - rf(1, 15) * DAY);
    t.t1 = t.t0 + rf(2, 30) * HOUR;
  }

  // 校验所有里程碑值，避免拼出 NaN 时间戳
  const check = (label, v) => { if (!Number.isFinite(v)) throw new Error(`里程碑 ${label} 无效: ${v}`); };
  for (const o of orders) {
    for (const k of ['tAgree', 'tLock', 'tMeet', 'tConfirm', 'tComplete', 'tReview', 'tConv']) check(`order ${o.orderId}.${k}`, o[k]);
    if (o.type === 'RENTAL') { check(`order ${o.orderId}.tReturn`, o.tReturn); check(`order ${o.orderId}.tRetConfirm`, o.tRetConfirm); }
  }
  for (const u of users) { check(`user ${u.username}.anchor`, u.anchor); check(`user ${u.username}.tVRev`, u.tVRev); }
  for (const it of items) check(`item ${it.id}.tItem`, it.tItem);
  for (const d of demands) check(`demand ${d.id}.tDem`, d.tDem);
  for (const t of tickets) check(`ticket ${t.id}.t0`, t.t0);

  // 3) 组装 SQL
  const S = [];
  const ts = (ms) => q(fmtTz(ms));
  for (const u of users) {
    S.push(`update app_user set created_at = ${ts(u.anchor)}, updated_at = ${ts(u.anchor + rf(0, 36) * HOUR)}, last_login_at = ${ts(nowMs - rf(0, 36) * HOUR)} where id = ${u.id};`);
    S.push(`update campus_verification set submitted_at = ${ts(u.tVSub)}, reviewed_at = ${ts(u.tVRev)} where user_id = ${u.id};`);
    // 通知与文件：铺满用户生命周期
    const life = Math.max(1, (nowMs - u.anchor - HOUR) / 1000);
    const spread = `((${q(fmtTz(u.anchor + HOUR))})::timestamptz + ((random() * ${life - 3600} + 3600) * interval '1 second'))`;
    S.push(`update notification set created_at = ${spread} where user_id = ${u.id} and created_at >= ${q(fmtTz(runStart))};`);
    S.push(`update file_object set created_at = ${spread} where uploader_id = ${u.id} and created_at >= ${q(fmtTz(runStart))};`);
  }
  // 审核员/管理员的审计：铺满近三周
  S.push(`update audit_log set created_at = now() - (3 + 22 * random() * random()) * interval '1 day' where created_at >= ${q(fmtTz(runStart))} and actor_id in (select id from app_user where role in ('ADMIN','REVIEWER'));`);
  for (const it of items) {
    S.push(`update item set created_at = ${ts(it.tItem)}, reviewed_at = ${ts(it.tRev)}, published_at = ${ts(it.tRev)}, updated_at = ${ts(it.tRev)} where id = ${it.id};`);
  }
  for (const d of demands) {
    let sql = `update rental_demand set created_at = ${ts(d.tDem)}, reviewed_at = ${ts(d.tRev)}`;
    if (d.start) sql += `, start_date = ${q(fmtDate(d.start))}, return_date = ${q(fmtDate(d.ret))}, expires_at = ${q(fmtTz(d.ret + 7 * DAY))}`;
    if (d.resolved) sql += `, resolved_at = ${ts(d.resolved)}`;
    sql += `, updated_at = ${ts(d.resolved ?? d.tRev)} where id = ${d.id};`;
    S.push(sql);
  }
  for (const o of orders) {
    const b = o.buyer, ow = o.owner;
    const ownerInitiated = o.initiatorId === ow;
    const confInitiator = ownerInitiated ? 'owner_confirmed_at' : 'buyer_confirmed_at';
    const confOther = ownerInitiated ? 'buyer_confirmed_at' : 'owner_confirmed_at';
    const set = [
      `created_at = ${ts(o.tAgree)}`, `updated_at = ${ts(o.tComplete)}`,
      `response_deadline_at = ${ts(o.tLock)}`,
      `${confInitiator} = ${ts(o.tAgree)}`, `${confOther} = ${ts(o.tLock)}`,
      `accepted_at = ${ts(o.tLock)}`, `meeting_time = ${ts(o.tMeet)}`,
      `handover_at = ${ts(o.tMeet)}`, `completed_at = ${ts(o.tComplete)}`,
    ];
    if (o.type === 'RENTAL') {
      set.push(
        `start_date = ${q(fmtDate(o.tMeet))}`, `return_due_date = ${q(fmtDate(o.tMeet + o.rentDays * DAY))}`,
        `return_meeting_time = ${ts(o.tReturn)}`, `returned_at = ${ts(o.tReturn)}`,
      );
    }
    const snapExtra = o.type === 'RENTAL'
      ? `, 'returnMeetingTime', ${q(fmtTz(o.tReturn))}, 'startDate', ${q(fmtDate(o.tMeet))}, 'returnDueDate', ${q(fmtDate(o.tMeet + o.rentDays * DAY))}`
      : '';
    set.push(`snapshot = snapshot || jsonb_build_object('agreement',
      coalesce(snapshot->'agreement', '{}'::jsonb) || jsonb_build_object('meetingTime', ${q(fmtTz(o.tMeet))}, 'responseDeadlineAt', ${q(fmtTz(o.tLock))}${snapExtra}))`);
    S.push(`update trade_order set ${set.join(', ')} where id = ${o.orderId};`);
    // 订单号含创建时间戳，倒填后同步重写（OD+yyyyMMddHHmmssSSS+3位随机）
    S.push(`update trade_order set order_no = 'OD' || to_char(created_at at time zone 'Asia/Shanghai', 'YYYYMMDDHH24MISSSSS') || lpad((random() * 1000)::int::text, 3, '0') where id = ${o.orderId};`);
    S.push(`update item_occupancy set occupied_at = ${ts(o.tLock)}, released_at = ${ts(o.tComplete)} where order_id = ${o.orderId};`);
    // 会话：ITEM/DEMAND 会话=聊天开始；ORDER 会话=锁定后
    S.push(`update conversation set created_at = ${ts(o.tConv)} where id = ${o.convId};`);
    S.push(`update conversation set created_at = ${ts(o.tLock + rf(1, 10) * 60e3)} where order_id = ${o.orderId} and kind = 'ORDER';`);
    // 聊天消息：卡片消息=约定时间；其余在聊天开始~约定之间随机
    const msgIds = o.msgIds ?? [];
    const notTracked = msgIds.length ? `and id not in (${msgIds.join(',')})` : '';
    S.push(`update chat_message set created_at = ((${ts(o.tConv)})::timestamptz + (random() * ${Math.max(1, (o.tAgree - o.tConv) / 1000) | 0} * interval '1 second'))
      where conversation_id = ${o.convId} and created_at >= ${ts(runStart)} ${notTracked} and content_type <> 'TRADE';`);
    S.push(`update chat_message set created_at = ${ts(o.tAgree)} where conversation_id = ${o.convId} and created_at >= ${ts(runStart)} and content_type = 'TRADE';`);
    msgIds.forEach((mid, i) => {
      S.push(`update chat_message set created_at = ${ts(o.tConv + ((i + 1) * (o.tAgree - o.tConv) / (msgIds.length + 1)))} where id = ${mid};`);
    });
    // 求租联系
    if (o.contactId) S.push(`update demand_contact set created_at = ${ts(o.tConv)} where id = ${o.contactId};`);
    // 交接单与确认（均由物主提交）
    const hvTimes = { SALE: [o.tMeet, o.tConfirm], RENT_OUT: [o.tMeet, o.tConfirm], RETURN: [o.tReturn, o.tRetConfirm] };
    for (const [kind, hid] of Object.entries(o.handoverIds ?? {})) {
      if (!hid) continue;
      const [tSub, tConf] = hvTimes[kind];
      S.push(`update handover_record set created_at = ${ts(tSub)} where id = ${hid};`);
      S.push(`update handover_confirmation set confirmed_at = ${ts(tSub)} where handover_id = ${hid} and user_id = ${ow.id};`);
      S.push(`update handover_confirmation set confirmed_at = ${ts(tConf)} where handover_id = ${hid} and user_id = ${b.id};`);
    }
    // 订单事件（租赁的两段交接按 handoverId 区分；出售的 hv2 分支不会命中）
    const hv2 = o.handoverIds?.RETURN;
    const hvT1 = o.tMeet, hvC1 = o.tConfirm;
    const hvT2 = o.type === 'SALE' ? o.tMeet : o.tReturn;
    const hvC2 = o.type === 'SALE' ? o.tConfirm : o.tRetConfirm;
    S.push(`update order_event set created_at = case event_type
      when 'AGREEMENT_SENT' then ${ts(o.tAgree)}
      when 'AGREEMENT_CONFIRMED' then ${ts(o.tLock)}
      when 'AGREEMENT_LOCKED' then ${ts(o.tLock)}
      when 'HANDOVER_SUBMITTED' then case (details->>'handoverId')::text when ${q(String(hv2))} then ${ts(hvT2)}::timestamptz else ${ts(hvT1)}::timestamptz end
      when 'HANDOVER_CONFIRMED' then case (details->>'handoverId')::text when ${q(String(hv2))} then ${ts(hvC2)}::timestamptz else ${ts(hvC1)}::timestamptz end
      when 'ORDER_COMPLETED' then ${ts(o.tComplete)}
      else created_at end where order_id = ${o.orderId};`);
    // 评价
    S.push(`update review set created_at = ${ts(o.tReview)} where order_id = ${o.orderId} and reviewer_id = ${b.id};`);
    S.push(`update review set created_at = ${ts(o.tReview + rf(0, 3) * HOUR)} where order_id = ${o.orderId} and reviewer_id = ${ow.id};`);
  }
  // 工单
  for (const t of tickets) {
    S.push(`update support_ticket set created_at = ${ts(t.t0)}, updated_at = ${ts(t.t1)} where id = ${t.id};`);
    S.push(`update support_message set created_at = case when admin_reply then ${ts(t.t1)}::timestamptz else ${ts(t.t0 + rf(0, 10) * 60e3)}::timestamptz end where ticket_id = ${t.id};`);
  }
  // 反馈：铺满近三周（偏近期）
  const fbRange = psql(`select min(id) || '-' || max(id) from user_feedback where created_at >= ${q(fmtTz(runStart))}`, { tuple: true });
  if (fbRange) {
    // 近三周内偏近期均匀分布，时刻随机在白天（9~22 点），避免整点/凌晨
    S.push(`update user_feedback set created_at = date_trunc('day', now() - (1 + 20 * random() * random()) * interval '1 day')
      + (9 + random() * 12) * interval '1 hour' + (random() * 59) * interval '1 minute' + (random() * 59) * interval '1 second'
      where id >= ${fbRange.split('-')[0]} and id <= ${fbRange.split('-')[1]};`);
  }

  console.log('  倒填时间线…');
  psql(S.join('\n'));
  console.log(`  时间倒填完成（${S.length} 条更新）`);
}

// ---------- 清理 ----------
function clean() {
  console.log('清理 demo_ 用户及其全部关联数据…');
  const D = `(select id from app_user where username like 'demo\\_%')`;
  const O = `(select id from trade_order where buyer_id in ${D} or owner_id in ${D} or initiator_id in ${D})`;
  const H = `(select id from handover_record where order_id in ${O})`;
  const C = `(select id from conversation where participant1_id in ${D} or participant2_id in ${D})`;
  const F = `(select id from file_object where uploader_id in ${D})`;
  // 反馈匿名：按内容池精确删除（脚本生成的反馈内容全部来自 FEEDBACK 池）
  const fbContents = [...FEEDBACK.BUG, ...FEEDBACK.SUGGESTION, ...FEEDBACK.OTHER];
  const fbSql = `delete from user_feedback where content in (${fbContents.map(q).join(',')});\n`;
  psql(`${fbSql}
delete from support_message where ticket_id in (select id from support_ticket where user_id in ${D});
delete from support_ticket where user_id in ${D};
delete from review where order_id in ${O};
delete from handover_confirmation where handover_id in ${H};
delete from handover_record where id in ${H};
delete from order_event where order_id in ${O};
delete from order_change where order_id in ${O};
delete from fund_confirmation where fund_id in (select id from fund_record where order_id in ${O});
delete from fund_record where order_id in ${O};
delete from item_occupancy where order_id in ${O};
delete from service_ledger where order_id in ${O};
delete from demand_contact where demand_id in (select id from rental_demand where publisher_id in ${D}) or owner_id in ${D};
delete from trade_order where id in ${O};
delete from chat_message where conversation_id in ${C};
delete from conversation_read where conversation_id in ${C};
delete from conversation where id in ${C};
delete from notification where user_id in ${D};
delete from rental_demand where publisher_id in ${D};
delete from file_attachment where file_id in ${F};
delete from item where owner_id in ${D};
delete from campus_verification where user_id in ${D};
delete from file_object where id in ${F};
delete from refresh_token where user_id in ${D};
delete from audit_log where actor_id in ${D};
delete from ai_task where initiator_id in ${D};
delete from appeal where appellant_id in ${D} or reviewed_by in ${D};
delete from sanction where user_id in ${D} or created_by in ${D};
delete from case_record where reporter_id in ${D} or target_user_id in ${D};
delete from app_user where id in ${D};
`);
  if (existsSync(STATE_FILE)) writeFileSync(STATE_FILE, '{}');
  console.log('清理完成');
}

// ---------- 主流程 ----------
async function main() {
  console.log('校循环AI 演示数据生成\n');
  if (CLEAN) { clean(); return; }

  const health = await fetch('http://127.0.0.1:8080/actuator/health').then((r) => r.json()).catch(() => null);
  if (!health || health.status !== 'UP') throw new Error('后端未就绪（8080 健康检查失败），请先 ./deploy/start.sh');
  const exist = Number(psql(`select count(*) from app_user where username like 'demo\\_%'`, { tuple: true }));
  if (exist > 0) throw new Error(`已存在 ${exist} 个 demo_ 用户，请先运行 --clean`);
  const runStart = Date.now();

  for (const [name, adminUser] of [['管理端账号', 'admin'], ['审核员账号', 'rev2']]) {
    const r = await fetch(BASE + '/auth/login', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: adminUser, password: 'Test123456' }),
    });
    if (!r.ok) throw new Error(`${name} ${adminUser} 登录失败（${r.status}）`);
    tokens.set(adminUser, (await r.json()).accessToken);
  }

  console.log('[1/5] 创建伪用户');
  const users = buildUsers();
  await createUsers(users);
  // 记录 id
  const idRows = psql(`select id, username from app_user where username like 'demo\\_%' order by id`, { tuple: true });
  for (const line of idRows.split('\n').filter(Boolean)) {
    const [id, username] = line.split('|');
    const u = users.find((x) => x.username === username);
    if (u) u.id = Number(id);
  }

  // 前 N.verified 个走认证并可交易；其余只注册（认证数<注册数，更真实）
  const verifiedUsers = users.slice(0, Math.min(N.verified, users.length));

  console.log('[2/5] 身份认证');
  await verifyAll(verifiedUsers, 'rev2');

  console.log('[3/5] 商品与求租');
  const items = await createItems(verifiedUsers, 'rev2');
  const demands = await createDemands(verifiedUsers, items, 'rev2');

  console.log('[4/5] 全链路订单');
  const orders = await createOrders(verifiedUsers, items, demands);

  console.log('[5/5] 反馈、工单与平台费用');
  const feedbackMade = await createFeedback(users);
  const tickets = await createTickets(users, 'admin');
  await createExpenses(users, orders);

  if (BACKFILL) {
    console.log('倒填时间线');
    backfill({ users, orders, items, demands, tickets, feedbackMade, runStart });
  }

  const fbRange = psql(`select coalesce(min(id),0) || '|' || coalesce(max(id),0) from user_feedback where created_at >= ${q(fmtTz(runStart))}`, { tuple: true });
  const [fbMin, fbMax] = fbRange ? fbRange.split('|') : [0, 0];
  writeFileSync(STATE_FILE, JSON.stringify({
    runStart, users: N.users, orders: orders.length, feedbackIdMin: Number(fbMin), feedbackIdMax: Number(fbMax),
  }, null, 2));

  const stats = psql(`
select '交易金额（出售）' || ' ' || coalesce(sum(case when order_type='SALE' then unit_price_cents else 0 end)/100, 0) || ' 元'
from trade_order where buyer_id in (select id from app_user where username like 'demo\\_%');`, { tuple: true });
  const rent = psql(`
select coalesce(sum(case when order_type='RENTAL' then base_rent_cents else 0 end)/100, 0) || ' 元（' || count(case when order_type='RENTAL' then 1 end) || ' 单租赁，押金 ' || coalesce(sum(case when order_type='RENTAL' then deposit_cents else 0 end)/100, 0) || ' 元）'
from trade_order where buyer_id in (select id from app_user where username like 'demo\\_%');`, { tuple: true });
  console.log('\n=== 完成 ===');
  console.log(`伪用户 ${N.users} 个（demo_ 前缀，密码 Test123456，is_demo=true）`);
  console.log(`商品 ${items.length} 件 / 求租 ${demands.length} 条 / 订单 ${orders.length} 单（含交接、归还、互评）`);
  console.log(`反馈 ${feedbackMade.length} 条 / 工单 ${tickets.length} 个 / 平台费用 ${N.expenses} 条`);
  console.log(`出售 ${stats}`);
  console.log(`租赁 ${rent}`);
  console.log(`\n管理端查看：http://127.0.0.1:5184/admin/（概览、订单、台账、反馈、统计均可导出；demo 数据在台账中带标记）`);
  console.log('清理：node deploy/seed-demo.mjs --clean');
}

main().catch((e) => {
  console.error('\n失败：', e.message);
  process.exit(1);
});

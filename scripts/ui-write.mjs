/**
 * 写操作完整提交链路验收（真实落库 + 可回滚清理）
 *
 * 与 ui-interact.mjs 的区别：那个只验前端校验拦截，本脚本**真实提交写请求**，
 * 验证「表单 → 网关 → 服务 → 数据库 → 界面回显」全链路，然后清理现场。
 *
 * 安全策略：
 *   - 建议与随访：创建 → 验证出现 → 在界面上取消（随访状态转 CANCELLED；建议的「取消」业务语义是置为
 *     EXPIRED（取消即失效），前端显示「已过期」，见 CareWorkflowServiceImpl.cancelAdvice，属正常业务数据）
 *   - 改密码 / 保存资料 / 上传头像：用**当次注册的临时账号**做，doctor 账号不动
 *   - doctor 的头像上传会真实落库：跑完脚本后用文末附带的 SQL 恢复（见输出提示）
 *
 * 运行：NODE_PATH=D:\e2e-tmp\node_modules node scripts/ui-write.mjs
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import { createRequire } from 'node:module';

const requireFrom = createRequire(import.meta.url);
const { chromium } = (() => {
  for (const c of ['playwright', 'D:/e2e-tmp/node_modules/playwright']) {
    try { return requireFrom(c); } catch { /* next */ }
  }
  console.error('未找到 playwright'); process.exit(2);
})();

const BASE = process.env.E2E_BASE || 'http://localhost:3000';
const OUT = path.join(os.tmpdir(), 'edge-ui-audit');
fs.mkdirSync(OUT, { recursive: true });

const TS = Date.now().toString(36);
const TS_USER = `e2ewrite_${TS}`;
const TS_PASS = 'E2eWrite#2026';
const MARK = `[E2E写链路${TS}]`;
const PATIENT = 'PT-DEMO-001';

// ---------- 生成一张合法 PNG（64×64 纯色），避免依赖素材文件 ----------
function makePng(size = 64, r = 103, g = 232, b = 249) {
  const raw = Buffer.alloc((size * 3 + 1) * size);
  for (let y = 0; y < size; y++) {
    const row = y * (size * 3 + 1);
    raw[row] = 0;
    for (let x = 0; x < size; x++) {
      const i = row + 1 + x * 3;
      raw[i] = r; raw[i + 1] = g; raw[i + 2] = b;
    }
  }
  const table = [];
  for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; table[n] = c >>> 0; }
  const crc32 = (buf) => { let c = 0xffffffff; for (const b of buf) c = table[(c ^ b) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
  const chunk = (type, data) => {
    const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
    const td = Buffer.concat([Buffer.from(type), data]);
    const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
    return Buffer.concat([len, td, crc]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0); ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8; ihdr[9] = 2;
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0)),
  ]);
}

// ---------- 驱动 ----------
const browser = await chromium.launch({ channel: process.env.E2E_CHANNEL || 'chrome', headless: true });
const results = [];
const api = [];
const cons = [];
const perr = [];

function assert(cond, msg) { if (!cond) throw new Error(msg); }

async function newSession(user, pass) {
  const ctx = await browser.newContext({ viewport: { width: 1680, height: 1050 }, locale: 'zh-CN' });
  const page = await ctx.newPage();
  page.setDefaultTimeout(30000);
  page.on('response', async (r) => {
    const u = r.url();
    if (!u.includes('/api/')) return;
    const item = { s: r.status(), m: r.request().method(), u: u.replace(BASE, '').slice(0, 120) };
    if (item.s < 300) {
      try {
        const ct = r.headers()['content-type'] || '';
        if (ct.includes('json')) {
          const j = await r.json();
          if (j && typeof j.code === 'number' && j.code !== 200 && j.code !== 0) item.bizCode = j.code;
        }
      } catch { /* ignore */ }
    }
    api.push(item);
  });
  page.on('console', (m) => { if (m.type() === 'error') cons.push(m.text().slice(0, 200)); });
  page.on('pageerror', (e) => perr.push(String(e).slice(0, 200)));

  if (user) {
    await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('input[placeholder="请输入用户名"]');
    await page.fill('input[placeholder="请输入用户名"]', user);
    await page.fill('input[placeholder="请输入密码"]', pass);
    await page.click('button[type=submit]');
    await page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
    await page.waitForTimeout(2500);
  }
  return { ctx, page };
}

async function step(name, fn, opt = {}) {
  const mApi = api.length;
  const mErr = cons.length;
  const mPerr = perr.length;
  try {
    const detail = (await fn()) || '';
    const bad = api.slice(mApi).filter((c) => c.s >= 400 || c.bizCode);
    if (bad.length && !opt.allowBad) throw new Error('接口异常 ' + JSON.stringify(bad.slice(0, 3)));
    if (cons.length > mErr) throw new Error('console.error: ' + cons.slice(mErr).join(' | ').slice(0, 180));
    if (perr.length > mPerr) throw new Error('未捕获异常: ' + perr.slice(mPerr).join(' | ').slice(0, 180));
    results.push({ name, ok: true, detail });
    console.log(`  OK  ${name}${detail ? ' :: ' + detail : ''}`);
  } catch (e) {
    results.push({ name, ok: false, detail: String(e.message || e).slice(0, 320) });
    console.log(`  !!  ${name} :: ${String(e.message || e).slice(0, 240)}`);
  }
}

const go = async (page, p) => {
  await page.goto(BASE + p, { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(2600);
};
const txt = (page) => page.locator('body').innerText();

// ================= Phase A：doctor 写操作 =================
console.log('== Phase A: doctor（建议 / 随访 / 头像） ==');
const A = await newSession(process.env.E2E_USER || 'doctor', process.env.E2E_PASS || '123456');

let adviceMarked = false;
await step('W1 下发建议（真实 POST）', async () => {
  await go(A.page, '/advice');
  await A.page.locator('input[placeholder="请输入患者编号"]').first().fill(PATIENT);
  await A.page.locator('textarea[placeholder="请填写建议内容..."]').fill(`${MARK} 每日午休后自测一次心率并记录`);
  const selects = A.page.locator('main select');
  await selects.nth(0).selectOption('LIFESTYLE');
  await selects.nth(1).selectOption('LOW');
  await A.page.click('button:has-text("提交建议")');
  await A.page.waitForTimeout(2600);
  const t = await txt(A.page);
  assert(/建议已下发/.test(t), '未见成功提示「建议已下发」');
  adviceMarked = true;
  return `内容标记 ${MARK}`;
}, { group: 'advice' });

await step('W2 查询并确认建议落库', async () => {
  await A.page.locator('input[placeholder="输入患者编号查询建议"]').fill(PATIENT);
  await A.page.click('button:has-text("查询")');
  await A.page.waitForTimeout(2600);
  const card = A.page.locator('div.rounded-xl.border', { hasText: MARK }).last();
  assert((await card.count()) >= 1, '列表中未找到刚下发的建议');
  const cardText = await card.innerText();
  assert(/生活方式|LIFESTYLE/.test(cardText), '类型不是 LIFESTYLE');
  assert(/待处理|PENDING/.test(cardText), '初始状态不是 PENDING');
  return '列表可见，状态 PENDING';
}, { group: 'advice' });

await step('W3 在界面上取消该建议', async () => {
  const card = A.page.locator('div.rounded-xl.border', { hasText: MARK }).last();
  assert((await card.count()) >= 1, '找不到目标建议卡片');
  await card.locator('button:has-text("取消")').first().click();
  await A.page.waitForTimeout(2600);
  const t = await txt(A.page);
  assert(/建议已取消/.test(t), '未见「建议已取消」提示');
  const cardText = await A.page.locator('div.rounded-xl.border', { hasText: MARK }).last().innerText();
  // 后端 cancelAdvice 的语义是「取消即失效」→ 状态置 EXPIRED，前端标签「已过期」
  assert(/已过期|EXPIRED/.test(cardText), `状态未变: ${cardText.slice(0, 80)}`);
  return '建议已取消（状态转 EXPIRED，前端显示「已过期」）';
}, { group: 'advice' });

const tomorrow = new Date(Date.now() + 24 * 3600 * 1000);
const sched = `${tomorrow.getFullYear()}-${String(tomorrow.getMonth() + 1).padStart(2, '0')}-${String(tomorrow.getDate()).padStart(2, '0')}T10:00`;

await step('W4 创建随访计划（真实 POST）', async () => {
  await go(A.page, '/followup');
  await A.page.locator('input[placeholder="请输入患者编号"]').first().fill(PATIENT);
  await A.page.locator('input[placeholder="请输入标题"]').fill(`${MARK} 两周后复查动态心电`);
  await A.page.locator('textarea[placeholder="请填写说明..."]').fill('E2E 写链路验证创建的随访，稍后取消');
  await A.page.locator('input[type="datetime-local"]').first().fill(sched);
  await A.page.click('button:has-text("创建计划")');
  await A.page.waitForTimeout(2800);
  const t = await txt(A.page);
  assert(/创建成功|已创建|成功/.test(t), '未见创建成功提示');
  return `计划时间 ${sched}`;
}, { group: 'followup' });

await step('W5 查询并确认随访落库', async () => {
  await A.page.locator('input[placeholder="患者编号"]').last().fill(PATIENT);
  await A.page.click('button:has-text("查询")');
  await A.page.waitForTimeout(2600);
  const card = A.page.locator('div.rounded-xl.border, article', { hasText: MARK }).last();
  assert((await card.count()) >= 1, '列表中未找到刚创建的随访');
  return '列表可见';
}, { group: 'followup' });

await step('W6 在界面上取消该随访（含确认弹窗）', async () => {
  const card = A.page.locator('div.rounded-xl.border, article', { hasText: MARK }).last();
  assert((await card.count()) >= 1, '找不到目标随访卡片');
  await card.locator('button:has-text("取消")').first().click();
  await A.page.waitForTimeout(1200);
  // 出现确认弹窗 → 点确认
  const confirmBtn = A.page.locator('button:has-text("确认")').last();
  const t1 = await txt(A.page);
  assert(/确定要取消此随访吗/.test(t1), '未弹出取消确认框');
  await confirmBtn.click();
  await A.page.waitForTimeout(2800);
  const t2 = await txt(A.page);
  assert(/随访已取消/.test(t2), '未见「随访已取消」提示');
  return '确认弹窗 → 已取消';
}, { group: 'followup' });

await step('W7 doctor 上传头像（multipart → 本地存储 → 回显）', async () => {
  await go(A.page, '/profile');
  const avatarImg = A.page.locator('img[src*="avatar"], img[src*="dicebear"]').first();
  const beforeSrc = await avatarImg.getAttribute('src').catch(() => '');
  const input = A.page.locator('input[type="file"]');
  await input.setInputFiles({ name: `e2e-avatar-${TS}.png`, mimeType: 'image/png', buffer: makePng() });
  await A.page.click('button:has-text("上传头像")');
  await A.page.waitForTimeout(3200);
  const t = await txt(A.page);
  assert(/上传成功|成功/.test(t), '未见上传成功提示');
  const afterSrc = await avatarImg.getAttribute('src').catch(() => '');
  assert(afterSrc && afterSrc !== beforeSrc, `头像 src 未变化: ${beforeSrc} -> ${afterSrc}`);
  assert(/\/api\/auth\/avatars\//.test(afterSrc), `头像 URL 不是存储路径: ${afterSrc}`);
  // 断言图片真实可加载（走网关静态回源）
  const loaded = await A.page.evaluate(async (u) => {
    if (u.startsWith('/')) u = location.origin + u;
    return await new Promise((res) => { const img = new Image(); img.onload = () => res(img.naturalWidth); img.onerror = () => res(-1); img.src = u; });
  }, afterSrc);
  assert(loaded > 0, `上传后的头像加载失败 (naturalWidth=${loaded}): ${afterSrc}`);
  return `64×64 PNG 已上传并可回读 ${afterSrc.slice(0, 60)}`;
}, { group: 'avatar' });

await A.ctx.close();

// ================= Phase B：临时账号（注册 / 改密 / 资料 / 头像） =================
console.log('\n== Phase B: 临时账号（注册 / 改密 / 资料 / 头像） ==');
const B = await newSession(null, null);

await step('W8 注册临时账号（真实 POST）', async () => {
  await go(B.page, '/register');
  await B.page.locator('input[placeholder="请输入用户名"]').fill(TS_USER);
  await B.page.locator('input[placeholder="请输入真实姓名"], input[placeholder*="姓名"]').first().fill('E2E写链路验证');
  await B.page.locator('input[type="password"]').first().fill(TS_PASS);
  await B.page.locator('input[type="password"]').nth(1).fill(TS_PASS);
  // 机构默认选第一个，不动
  await B.page.click('button[type=submit]');
  await B.page.waitForFunction(() => document.body.innerText.includes('注册成功'), null, { timeout: 20000 }).catch(() => {});
  const t = await txt(B.page);
  assert(/注册成功/.test(t), '未见注册成功提示');
  await B.page.waitForURL((u) => u.pathname.includes('login'), { timeout: 10000 }).catch(() => {});
  return TS_USER;
}, { group: 'register' });

await step('W9 临时账号登录', async () => {
  await B.page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
  await B.page.waitForSelector('input[placeholder="请输入用户名"]');
  await B.page.fill('input[placeholder="请输入用户名"]', TS_USER);
  await B.page.fill('input[placeholder="请输入密码"]', TS_PASS);
  await B.page.click('button[type=submit]');
  await B.page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
  await B.page.waitForTimeout(2500);
  return '登录成功';
}, { group: 'register' });

await step('W10 修改密码（真实 PUT）', async () => {
  await go(B.page, '/profile');
  await B.page.click('button:has-text("修改密码")');
  await B.page.waitForTimeout(800);
  await B.page.locator('input[placeholder="当前密码"]').fill(TS_PASS);
  await B.page.locator('input[placeholder="新密码（至少 6 位）"]').fill('E2eWrite#7777');
  await B.page.click('button:has-text("确认修改")');
  await B.page.waitForTimeout(2600);
  const t = await txt(B.page);
  assert(/密码修改成功/.test(t), '未见「密码修改成功」提示');
  return '已改为 E2eWrite#7777';
}, { group: 'password' });

await step('W11 退出后用新密码重新登录', async () => {
  await B.page.evaluate(() => { localStorage.clear(); sessionStorage.clear(); });
  await B.page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
  await B.page.waitForSelector('input[placeholder="请输入用户名"]');
  await B.page.fill('input[placeholder="请输入用户名"]', TS_USER);
  await B.page.fill('input[placeholder="请输入密码"]', 'E2eWrite#7777');
  await B.page.click('button[type=submit]');
  await B.page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
  await B.page.waitForTimeout(2500);
  return '新密码可登录';
}, { group: 'password' });

await step('W12 修改资料（真实 PUT）', async () => {
  await go(B.page, '/profile');
  const input = B.page.locator('input[placeholder="显示名称"]');
  const before = await input.inputValue();
  await input.fill('E2E改名验证');
  await B.page.click('button:has-text("保存资料")');
  await B.page.waitForTimeout(2600);
  const t = await txt(B.page);
  assert(/成功/.test(t), '未见保存成功提示');
  await B.page.click('button:has-text("重新加载")');
  await B.page.waitForTimeout(2600);
  const after = await B.page.locator('input[placeholder="显示名称"]').inputValue();
  assert(after === 'E2E改名验证', `刷新后显示名未持久化: ${after}`);
  return `${before} -> ${after}（已持久化）`;
}, { group: 'profile' });

await step('W13 临时账号上传头像', async () => {
  const avatarImg = B.page.locator('img[src*="avatar"], img[src*="default-avatar"], img[src*="dicebear"]').first();
  const beforeSrc = await avatarImg.getAttribute('src').catch(() => '');
  await B.page.locator('input[type="file"]').setInputFiles({ name: `e2e-b-${TS}.png`, mimeType: 'image/png', buffer: makePng(48, 244, 114, 182) });
  await B.page.click('button:has-text("上传头像")');
  await B.page.waitForTimeout(3200);
  const afterSrc = await avatarImg.getAttribute('src').catch(() => '');
  assert(afterSrc && afterSrc !== beforeSrc, `头像 src 未变化: ${beforeSrc} -> ${afterSrc}`);
  assert(/\/api\/auth\/avatars\//.test(afterSrc), `头像 URL 不对: ${afterSrc}`);
  const loaded = await B.page.evaluate(async (u) => {
    if (u.startsWith('/')) u = location.origin + u;
    return await new Promise((res) => { const img = new Image(); img.onload = () => res(img.naturalWidth); img.onerror = () => res(-1); img.src = u; });
  }, afterSrc);
  assert(loaded > 0, `头像加载失败: ${afterSrc}`);
  return afterSrc.slice(0, 60);
}, { group: 'avatar' });

await B.ctx.close();
await browser.close();

// ================= 汇总 =================
const failed = results.filter((r) => !r.ok);
fs.writeFileSync(path.join(OUT, 'ui-write.json'), JSON.stringify({ at: new Date().toISOString(), total: results.length, failed: failed.length, results, mark: MARK }, null, 2), 'utf-8');

console.log('\n===== 汇总 =====');
console.log(`写链路用例 ${results.length} 个，通过 ${results.length - failed.length}，失败 ${failed.length}`);
if (failed.length) for (const f of failed) console.log(`  !! ${f.name} :: ${f.detail}`);
console.log('\n[清理提示] doctor 的头像已被本脚本改为本地上传文件，如需恢复原 dicebear 头像执行：');
console.log(`  docker exec dev-postgres psql -U fhg -d fhgnet_auth -c "update sys_user set avatar_url='https://api.dicebear.com/7.x/avataaars/svg?seed=doctor' where username='doctor';"`);
console.log(`临时账号 ${TS_USER} 留在库中（无删除接口，不影响演示；如需清理可 delete from sys_user where username='${TS_USER}'）`);
console.log('产物:', path.join(OUT, 'ui-write.json'));
process.exit(failed.length ? 1 : 0);

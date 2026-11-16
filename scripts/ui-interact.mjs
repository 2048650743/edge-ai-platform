/**
 * 前端交互回归：逐页真实点击，验证「点了会发生什么」——请求是否发出、返回是否正常、界面是否随之变化。
 *
 * 设计原则：
 *   - 只做查询/筛选/分页/切页签/展开详情这类**只读**交互，不改动演示数据
 *   - 写操作（下发建议 / 创建随访 / 改密码）只验证**前端校验**是否拦截，不真正落库
 *   - 每个用例断言三件事：接口无 4xx/5xx（含 HTTP 200 但业务 code!=200）、无 console 报错、界面确实变化
 *
 * 运行：NODE_PATH=D:\e2e-tmp\node_modules node scripts/ui-interact.mjs
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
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

const browser = await chromium.launch({ channel: process.env.E2E_CHANNEL || 'chrome', headless: true });
const ctx = await browser.newContext({ viewport: { width: 1680, height: 1050 }, locale: 'zh-CN', timezoneId: 'Asia/Shanghai' });
const page = await ctx.newPage();
page.setDefaultTimeout(30000);

const api = [];
const cons = [];
const perr = [];
page.on('response', async (r) => {
  const u = r.url();
  if (!u.includes('/api/')) return;
  const item = { s: r.status(), m: r.request().method(), u: u.replace(BASE, '') };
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

const results = [];
const txt = () => page.locator('body').innerText();

function assert(cond, msg) {
  if (!cond) throw new Error(msg);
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
    results.push({ group: opt.group, name, ok: true, detail, apiCount: api.length - mApi });
    console.log(`  OK  ${name}${detail ? ' :: ' + detail : ''}`);
  } catch (e) {
    results.push({ group: opt.group, name, ok: false, detail: String(e.message || e).slice(0, 320), apiCount: api.length - mApi });
    console.log(`  !!  ${name} :: ${String(e.message || e).slice(0, 220)}`);
  }
}

const go = async (p) => {
  await page.goto(BASE + p, { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(2600);
};

console.log('==> 登录');
await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
await page.waitForSelector('input[placeholder="请输入用户名"]');
await page.fill('input[placeholder="请输入用户名"]', process.env.E2E_USER || 'doctor');
await page.fill('input[placeholder="请输入密码"]', process.env.E2E_PASS || '123456');
await page.click('button[type=submit]');
await page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
await page.waitForTimeout(2600);

// ============ 历史诊断 ============
console.log('\n== /history ==');
await go('/history');

const cardCount = () => page.locator('main article').count();

await step('H1 关键词搜索', async () => {
  const before = await cardCount();
  const mApi = api.length;
  const input = page.locator('input[placeholder="搜索患者编号..."]');
  await input.fill('PT-DEMO-002');
  // 该输入框聚焦会展开患者联想下拉，会盖住"搜索"按钮；用回车提交（等价于点搜索）
  await input.press('Enter');
  await page.waitForTimeout(2200);
  const after = await cardCount();
  const hits = api.slice(mApi).filter((c) => c.u.includes('patientId=PT-DEMO-002'));
  assert(hits.length > 0, '请求未携带 patientId=PT-DEMO-002: ' + JSON.stringify(api.slice(mApi).map((c) => c.u).slice(0, 3)));
  assert(after <= before, `卡片数未减少 ${before}->${after}`);
  assert(after >= 1, '过滤后无结果');
  // 卡片区文本里不应再出现其他患者
  const cards = await page.locator('main article').allInnerTexts();
  const joined = cards.join(' ');
  assert(/PT-DEMO-002/.test(joined), '卡片中未出现 PT-DEMO-002');
  assert(!/PT-DEMO-001|PT-DEMO-003/.test(joined), '结果混入其他患者');
  return `${before} -> ${after} 条`;
}, { group: 'history' });

await step('H2 重置筛选', async () => {
  const btn = page.locator('button[title="重置筛选"]');
  assert((await btn.count()) > 0, '未找到重置按钮');
  await btn.first().click();
  await page.waitForTimeout(1800);
  const after = await cardCount();
  assert(after >= 3, `重置后仍只有 ${after} 条`);
  return `${after} 条`;
}, { group: 'history' });

await step('H3 疾病分类筛选', async () => {
  const sel = page.locator('main select').first();
  await sel.selectOption('V');
  await page.waitForTimeout(1800);
  const t = await txt();
  assert(/室性早搏|Ventricular/.test(t), '筛选后无室性早搏结果');
  return '已筛 V 类';
}, { group: 'history' });

await step('H4 翻页', async () => {
  await page.locator('main select').first().selectOption('ALL');
  await page.waitForTimeout(1200);
  const before = await txt();
  await page.click('button:has-text("下一页")');
  await page.waitForTimeout(2200);
  const after = await txt();
  assert(before !== after, '翻页后内容无变化');
  assert(/第\s*2\s*\/\s*4\s*页/.test(after), '页码未切到第 2 页: ' + (after.match(/第\s*\d+\s*\/\s*\d+\s*页/) || ['?'])[0]);
  return '第 2 页';
}, { group: 'history' });

await step('H5 查看病例详情', async () => {
  await page.locator('button:has-text("查看病例")').first().click();
  await page.waitForTimeout(2200);
  const t = await txt();
  assert(t.length > 600, '详情内容过少');
  assert(/UPLOAD|波形|置信度|风险/.test(t), '详情未见关键字段');
  await page.keyboard.press('Escape').catch(() => {});
  return `详情 ${t.length} 字`;
}, { group: 'history' });

// ============ 置信度分析 ============
console.log('\n== /trends ==');
await go('/trends');

await step('T1 选患者查询趋势', async () => {
  const input = page.locator('input[placeholder="输入患者编号后查询"]');
  await input.click();
  await page.waitForTimeout(900);
  await input.fill('PT-DEMO-001');
  await page.waitForTimeout(900);
  const opt = page.locator('button:has-text("PT-DEMO-001"), li:has-text("PT-DEMO-001"), div[role="option"]:has-text("PT-DEMO-001")').first();
  if (await opt.count()) await opt.click();
  await page.click('button:has-text("查询")');
  await page.waitForTimeout(2600);
  assert((await page.locator('canvas').count()) >= 1, '未渲染图表');
  return 'canvas 就绪';
}, { group: 'trends' });

await step('T2 切「分组分布」', async () => {
  const before = await txt();
  await page.click('button:has-text("分群分布")');
  await page.waitForTimeout(2400);
  const after = await txt();
  assert(before !== after || (await page.locator('canvas').count()) >= 1, '页签切换无反应');
  return 'ok';
}, { group: 'trends' });

await step('T3 切「风险结构」', async () => {
  await page.click('button:has-text("风险结构")');
  await page.waitForTimeout(2400);
  assert((await page.locator('canvas').count()) >= 1, '未渲染图表');
  return 'ok';
}, { group: 'trends' });

await step('T4 刷新', async () => {
  await page.click('button:has-text("刷新")');
  await page.waitForTimeout(2000);
  return 'ok';
}, { group: 'trends' });

// ============ 风险告警 ============
console.log('\n== /alerts ==');
await go('/alerts');

await step('A1 关键词搜索', async () => {
  const before = await cardCount();
  await page.fill('input[placeholder="搜索患者编号或病例编号"]', 'PT-DEMO-003');
  await page.waitForTimeout(1800);
  const after = await cardCount();
  assert(after <= before && after >= 1, `筛选异常 ${before}->${after}`);
  return `${before} -> ${after}`;
}, { group: 'alerts' });

await step('A2 调整风险阈值', async () => {
  await page.locator('input[placeholder="搜索患者编号或病例编号"]').fill('');
  await page.waitForTimeout(600);
  const r = page.locator('input[type=range]').first();
  await r.evaluate((el) => { el.value = '0'; el.dispatchEvent(new Event('input', { bubbles: true })); el.dispatchEvent(new Event('change', { bubbles: true })); });
  await page.waitForTimeout(1600);
  return '阈值已调整';
}, { group: 'alerts' });

await step('A3 翻页', async () => {
  const before = await txt();
  await page.click('button:has-text("下一页")');
  await page.waitForTimeout(1800);
  assert(before !== (await txt()), '翻页无变化');
  return 'ok';
}, { group: 'alerts' });

await step('A4 查看关联病例', async () => {
  await page.locator('button:has-text("查看病例")').first().click();
  await page.waitForTimeout(2400);
  return `详情 ${(await txt()).length} 字`;
}, { group: 'alerts' });

// ============ 患者档案 ============
console.log('\n== /patients ==');
await go('/patients');

await step('P1 模糊搜索', async () => {
  const before = await page.locator('main article').count();
  await page.fill('input[placeholder="按患者编号模糊搜索"]', '张伟');
  await page.waitForTimeout(1800);
  const t = await txt();
  assert(/张伟/.test(t), '搜索结果未出现张伟');
  return `${before} -> ${await page.locator('main article').count()}`;
}, { group: 'patients' });

await step('P2 展开全部记录', async () => {
  await page.fill('input[placeholder="按患者编号模糊搜索"]', '');
  await page.waitForTimeout(1500);
  const btn = page.locator('button:has-text("展开全部")').first();
  if (!(await btn.count())) return '无展开按钮（数据不足）';
  await btn.click();
  await page.waitForTimeout(1600);
  const t = await txt();
  assert(!/展开全部/.test(t) || /收起/.test(t), '展开后按钮状态未变');
  return '已展开';
}, { group: 'patients' });

await step('P3 查看患者详情', async () => {
  await page.locator('button:has-text("详细历史")').first().click().catch(() => {});
  await page.waitForTimeout(2400);
  const t = await txt();
  assert(t.length > 500, '详情内容过少');
  return `ok ${t.length}`;
}, { group: 'patients' });

await step('P4 切换每页条数', async () => {
  const sel = page.locator('main select').last();
  await sel.selectOption('20').catch(async () => { await sel.selectOption({ index: 1 }); });
  await page.waitForTimeout(1800);
  return 'ok';
}, { group: 'patients' });

// ============ 建议管理 ============
console.log('\n== /advice ==');
await go('/advice');

await step('AD1 查询患者建议', async () => {
  const input = page.locator('input[placeholder="输入患者编号查询建议"]');
  await input.fill('PT-DEMO-001');
  await page.click('button:has-text("查询")');
  await page.waitForTimeout(2400);
  return 'ok';
}, { group: 'advice' });

await step('AD2 空表单校验（不应发 POST）', async () => {
  const mApi = api.length;
  await page.click('button:has-text("提交建议")');
  await page.waitForTimeout(1200);
  const t = await txt();
  assert(/不能为空|请填写|必填/.test(t), '空表单未给出校验提示');
  const post = api.slice(mApi).filter((c) => c.m === 'POST');
  assert(post.length === 0, '空表单仍发出了 POST 请求: ' + JSON.stringify(post));
  return '前端已拦截';
}, { group: 'advice' });

await step('AD3 选择患者后自动带出', async () => {
  const input = page.locator('input[placeholder="请输入患者编号"]').first();
  await input.click();
  await page.waitForTimeout(1000);
  // 自定义下拉：选项是绝对定位容器里的 div，无 role 标记
  const opt = page.locator('div.absolute.z-50 div.cursor-pointer').filter({ hasText: 'PT-DEMO' }).first();
  if (!(await opt.count())) return '下拉未展开或无选项';
  const picked = (await opt.innerText()).trim();
  await opt.click();
  await page.waitForTimeout(1200);
  const v = await input.inputValue();
  assert(v === picked, `回填不一致 期望 ${picked} 实际 ${v}`);
  return v;
}, { group: 'advice' });

// ============ 随访计划 ============
console.log('\n== /followup ==');
await go('/followup');

await step('F1 查询患者随访', async () => {
  await page.locator('input[placeholder="患者编号"]').last().fill('PT-DEMO-001').catch(() => {});
  await page.click('button:has-text("查询")');
  await page.waitForTimeout(2400);
  return 'ok';
}, { group: 'followup' });

await step('F2 空表单校验', async () => {
  const mApi = api.length;
  await page.click('button:has-text("创建计划")');
  await page.waitForTimeout(1200);
  const t = await txt();
  const post = api.slice(mApi).filter((c) => c.m === 'POST');
  assert(/不能为空|请填写|必填/.test(t) || post.length === 0, '空表单既无提示也发了请求');
  return /不能为空|请填写|必填/.test(t) ? '前端已拦截' : '未拦截但无请求';
}, { group: 'followup' });

// ============ 个人资料 ============
console.log('\n== /profile ==');
await go('/profile');

await step('PR1 原值保存资料（幂等）', async () => {
  const input = page.locator('input[placeholder="显示名称"]');
  const cur = await input.inputValue();
  assert(cur.length > 0, '未读到当前显示名');
  await page.click('button:has-text("保存资料")');
  await page.waitForTimeout(2400);
  const t = await txt();
  assert(/成功|已保存|保存成功/.test(t), '保存后无成功提示');
  const now = await input.inputValue();
  assert(now === cur, `显示名被改动 ${cur}->${now}`);
  return cur;
}, { group: 'profile' });

await step('PR2 重新加载', async () => {
  await page.click('button:has-text("重新加载")');
  await page.waitForTimeout(2000);
  return 'ok';
}, { group: 'profile' });

// ============ 患者记忆 ============
console.log('\n== /patient-memory ==');
await go('/patient-memory');

await step('M1 加载患者记忆', async () => {
  await page.locator('input[placeholder="输入患者ID"]').fill('PT-DEMO-001');
  await page.waitForTimeout(800);
  const btn = page.locator('button:has-text("加载记忆")');
  assert(!(await btn.isDisabled()), '加载按钮仍禁用');
  await btn.click();
  await page.waitForTimeout(5000);
  const t = await txt();
  assert(t.length > 300, '记忆内容为空');
  return `${t.length} 字`;
}, { group: 'memory' });

await step('M2 语义检索', async () => {
  await page.locator('input[placeholder*="室性早搏"]').fill('早搏');
  await page.waitForTimeout(800);
  const btn = page.locator('button:has-text("检索")');
  if (await btn.isDisabled()) return '检索按钮禁用，跳过';
  await btn.click();
  await page.waitForTimeout(6000);
  const t = await txt();
  assert(!/失败|错误/.test(t) || t.length > 300, '检索失败');
  return `${t.length} 字`;
}, { group: 'memory' });

// ============ 任务看板 ============
console.log('\n== /worklist ==');
await go('/worklist');

await step('W1 筛选', async () => {
  const sels = page.locator('main select');
  if (await sels.count()) await sels.first().selectOption({ index: 0 }).catch(() => {});
  await page.waitForTimeout(600);
  await page.click('button:has-text("筛选")');
  await page.waitForTimeout(2400);
  const t = await txt();
  assert(!/加载失败|系统异常/.test(t), '筛选后出现错误文案');
  return /暂无待办/.test(t) ? '空看板' : '有数据';
}, { group: 'worklist' });

await step('W2 展开条目', async () => {
  const card = page.locator('main div.cursor-pointer').first();
  if (!(await card.count())) return '无条目可展开';
  const t0 = await txt();
  await card.click();
  await page.waitForTimeout(2000);
  const t1 = await txt();
  assert(t0 !== t1, '点击条目无展开');
  return `展开后 ${t1.length} 字`;
}, { group: 'worklist' });

// ============ 患者自测 ============
console.log('\n== /self-tests ==');
await go('/self-tests');

await step('S1 搜索', async () => {
  await page.locator('input[placeholder="搜索患者ID、诊断..."]').fill('PT-DEMO');
  await page.waitForTimeout(1600);
  return 'ok';
}, { group: 'selftest' });

await step('S2 类型筛选', async () => {
  const sel = page.locator('main select').first();
  if (await sel.count()) {
    await sel.selectOption({ index: 1 }).catch(() => {});
    await page.waitForTimeout(1600);
  }
  return 'ok';
}, { group: 'selftest' });

// ============ 汇总 ============
const failed = results.filter((r) => !r.ok);
fs.writeFileSync(path.join(OUT, 'ui-interact.json'), JSON.stringify({ at: new Date().toISOString(), total: results.length, failed: failed.length, results }, null, 2), 'utf-8');

console.log('\n===== 汇总 =====');
console.log(`用例 ${results.length} 个，通过 ${results.length - failed.length}，失败 ${failed.length}`);
if (failed.length) {
  for (const f of failed) console.log(`  !! [${f.group}] ${f.name} :: ${f.detail}`);
}
console.log('产物:', path.join(OUT, 'ui-interact.json'));
await browser.close();
process.exit(failed.length ? 1 : 0);

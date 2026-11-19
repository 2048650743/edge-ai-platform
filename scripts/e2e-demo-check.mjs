/**
 * 演示流程自动化验收（Playwright + 本机 Chrome/Edge，无需下载浏览器）
 *
 * 前置：
 *   1) 中间件 + 9 个业务服务已启动（共享中间件栈已启动（C:\Machines\Docker\stacks\docker-services）+ scripts/dev-up.ps1）
 *   2) 演示数据已导入（scripts/seed-demo.ps1）
 *   3) 安装 playwright（任选其一）：
 *        npm i -D playwright          # 在项目根或 web-app 目录
 *        npm i playwright             # 在任意目录，用 NODE_PATH 指向其 node_modules
 *
 * 运行：
 *   node scripts/e2e-demo-check.mjs
 *
 * 输出：截图 + report.json 写入系统临时目录（默认 %TEMP%/edge-e2e），
 *       控制台打印逐步结果；全部通过退出码 0，有失败断言退出码 1。
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, '..');
const OUT = path.join(os.tmpdir(), 'edge-e2e');
const BASE = process.env.E2E_BASE || 'http://localhost:3000';
const DAT = path.join(ROOT, 'docs', 'demo-assets', 'demo-vt.dat');
const PATIENT_ID = 'PT-DEMO-001';

// ---------- 解析 playwright ----------
function loadPlaywright() {
  const requireFrom = createRequire(import.meta.url);
  const candidates = [
    'playwright',
    path.join(ROOT, 'node_modules', 'playwright'),
    path.join(ROOT, 'web-app', 'node_modules', 'playwright'),
    path.join(process.cwd(), 'node_modules', 'playwright'),
  ];
  for (const c of candidates) {
    try {
      return requireFrom(c);
    } catch {
      /* next */
    }
  }
  console.error('未找到 playwright。请先安装：npm i -D playwright');
  process.exit(2);
}

const { chromium } = loadPlaywright();

const steps = [];
const errors = [];
const pageErrors = [];
const apiCalls = [];
const notFound = [];

function mark(name, ok, detail = '') {
  steps.push({ name, ok, detail });
  console.log(`${ok ? 'OK ' : '!!!'} ${name}${detail ? ' :: ' + detail : ''}`);
}

fs.mkdirSync(OUT, { recursive: true });

const browser = await chromium.launch({ channel: process.env.E2E_CHANNEL || 'chrome', headless: true, args: ['--disable-dev-shm-usage'] });
const ctx = await browser.newContext({ viewport: { width: 1680, height: 1050 }, locale: 'zh-CN', timezoneId: 'Asia/Shanghai' });
const page = await ctx.newPage();
page.setDefaultTimeout(60000);

page.on('console', (m) => {
  if (m.type() === 'error') errors.push(m.text().slice(0, 400));
});
page.on('pageerror', (e) => pageErrors.push(String(e).slice(0, 400)));
page.on('response', (r) => {
  const u = r.url();
  if (u.includes('/api/')) apiCalls.push({ s: r.status(), m: r.request().method(), u: u.replace(BASE, '') });
  if (r.status() === 404 && !u.endsWith('/favicon.ico')) notFound.push(u.replace(BASE, ''));
});

const shot = (n) => page.screenshot({ path: path.join(OUT, `${n}.png`), fullPage: true });
const txt = () => page.locator('body').innerText();

try {
  // S1 登录
  await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('input[placeholder="请输入用户名"]', { timeout: 30000 });
  await shot('01-login');
  await page.fill('input[placeholder="请输入用户名"]', process.env.E2E_USER || 'doctor');
  await page.fill('input[placeholder="请输入密码"]', process.env.E2E_PASS || '123456');
  await page.click('button[type=submit]');
  await page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
  await page.waitForTimeout(3500);
  await shot('02-dashboard');
  mark('S1 登录', !page.url().includes('login'), page.url());

  // S2 Dashboard
  const navCount = await page.locator('a.nav-tab').count();
  mark('S2 Dashboard 渲染', navCount >= 5 && /AI 临床诊断中心/.test(await txt()), `nav=${navCount}`);

  // S3 患者档案
  await page.click('a[href="/patients"]');
  await page.waitForTimeout(3000);
  await shot('03-patients');
  mark('S3 患者档案', /张伟|王芳|李强/.test(await txt()), (await txt()).match(/(张伟|王芳|李强)/g)?.join(',') || '');

  // S4 历史诊断
  await page.click('a[href="/history"]');
  await page.waitForTimeout(3000);
  await shot('04-history');
  const t4 = await txt();
  mark('S4 历史诊断', /PT-DEMO/.test(t4) && !/加载失败/.test(t4), `PT-DEMO=${/PT-DEMO/.test(t4)}`);

  // S5 患者 + 记录组
  await page.click('a[href="/"]');
  await page.waitForTimeout(2000);
  const patientInput = page.locator('input[placeholder="请输入患者编号或姓名"]');
  await patientInput.fill(PATIENT_ID);
  await page.click('button:has-text("加载患者")');
  await page.waitForTimeout(3000);
  await shot('05a-patient-loaded');
  const idAfter = await patientInput.inputValue();
  mark('S5a 加载患者', /张伟/.test(await txt()), `张伟=${/张伟/.test(await txt())}`);
  mark('S5b 编号未被改写', idAfter === PATIENT_ID, `input=${idAfter}`);

  if (!fs.existsSync(DAT)) throw new Error('演示样例不存在：' + DAT);
  await page.locator('input[type=file][accept=".dat"]').setInputFiles(DAT);
  await page.waitForTimeout(1000);
  await shot('05c-file-selected');
  await page.click('button:has-text("解析记录")');
  await page.waitForFunction(() => document.body.innerText.includes('UPLOAD'), { timeout: 60000 }).catch(() => {});
  await page.waitForTimeout(2000);
  await shot('05d-parsed');
  const t5 = await txt();
  const canvasCount = await page.locator('canvas').count();
  mark('S5c 解析记录', /UPLOAD/.test(t5) && /128\s*Hz/.test(t5) && canvasCount >= 1, `canvas=${canvasCount}`);

  // S6 AI 推理
  const inferBtn = page.locator('button:has-text("执行 AI 推理")');
  mark('S6a 推理按钮可用', !(await inferBtn.isDisabled()));
  await inferBtn.click();
  await page.waitForFunction(() => /HIGH|MEDIUM|LOW/.test(document.body.innerText), { timeout: 120000 }).catch(() => {});
  await page.waitForFunction(() => !document.body.innerText.includes('分析中...'), { timeout: 120000 }).catch(() => {});
  await page.waitForTimeout(2500);
  await shot('06-result');
  mark('S6b 推理结果', /HIGH|MEDIUM|LOW/.test(await txt()), (await txt()).match(/(HIGH|MEDIUM|LOW)/)?.[0] || '');

  // S7 Agent 会诊
  const agentTab = page.locator('button:has-text("智能分析")');
  const hasAgentTab = (await agentTab.count()) > 0;
  mark('S7a 智能分析入口', hasAgentTab, `count=${await agentTab.count()}`);
  if (hasAgentTab) {
    await agentTab.first().click();
    await page.waitForTimeout(3000);
    await shot('07a-agent-running');
    await page.waitForFunction(() => /100%/.test(document.body.innerText), { timeout: 180000 }).catch(() => {});
    await page.waitForTimeout(3000);
    await shot('07b-agent-done');
    const t7 = await txt();
    mark('S7b Agent 跑满 100%', /100%/.test(t7), t7.match(/\d+%$/m)?.[0] || '');
    mark('S7c Agent 有结论', /临床解释|随访|建议|诊断/.test(t7) && t7.length > 600, `len=${t7.length}`);
  }

  // S8 其余页面
  for (const [href, name] of [
    ['/worklist', 'S8a 任务看板'],
    ['/trends', 'S8b 置信度分析'],
    ['/alerts', 'S8c 风险告警'],
    ['/advice', 'S8d 建议管理'],
    ['/followup', 'S8e 随访计划'],
  ]) {
    await page.click(`a[href="${href}"]`);
    await page.waitForTimeout(2500);
    await shot(name.slice(0, 3).toLowerCase());
    const t = await txt();
    mark(name, t.length > 80 && !/加载失败|出错了|系统异常/.test(t), `len=${t.length}`);
  }
} catch (e) {
  mark('执行异常', false, String(e).slice(0, 300));
} finally {
  const bad = apiCalls.filter((c) => c.s >= 400);
  fs.writeFileSync(
    path.join(OUT, 'report.json'),
    JSON.stringify({ steps, apiTotal: apiCalls.length, apiBad: bad, notFound, consoleErrors: errors, pageErrors, at: new Date().toISOString() }, null, 2),
    'utf-8'
  );
  console.log('\n===== 汇总 =====');
  console.log('API 调用:', apiCalls.length, ' 4xx/5xx:', bad.length);
  bad.slice(0, 15).forEach((b) => console.log('  !!', b.s, b.m, b.u));
  if (notFound.length) console.log('404 资源:', [...new Set(notFound)].slice(0, 8));
  console.log('console.error:', errors.length);
  errors.slice(0, 6).forEach((e) => console.log('  !!', e));
  console.log('pageerror:', pageErrors.length);
  pageErrors.slice(0, 6).forEach((e) => console.log('  !!', e));
  const failed = steps.filter((s) => !s.ok);
  console.log(failed.length ? `\n失败 ${failed.length} 项: ${failed.map((f) => f.name).join(' | ')}` : '\n全部断言通过');
  console.log('截图与报告:', OUT);
  await browser.close();
  process.exit(failed.length ? 1 : 0);
}

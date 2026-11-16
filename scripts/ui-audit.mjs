/**
 * 前端全页面 UI 审计（Playwright + 本机 Chrome）
 *
 * 与 e2e-demo-check.mjs 的区别：那个脚本验的是"演示流程跑得通"（业务链路），
 * 这个脚本验的是"每个页面渲染得对"（显示 / 排版 / 请求 / 控制台）。
 *
 * 逐页面检查：
 *   1) 路由是否被重定向（登录守卫、权限守卫）
 *   2) 文档标题是否与路由 meta 一致
 *   3) 横向溢出（出现横向滚动条即失败）
 *   4) 元素越出视口右边界
 *   5) 文字块相互压盖（Range 取真实文字矩形，非 DOM 盒子猜测）
 *   6) 文案里出现 undefined / NaN / [object Object] / Invalid Date
 *   7) 图片裂图（complete 但 naturalWidth=0）
 *   8) 可点击元素尺寸过小（< 8x8，基本点不到）
 *   9) 主内容区文字量（判断白屏 / 空态异常）
 *  10) 该页产生的 /api 请求：HTTP 4xx/5xx、以及 HTTP 200 但业务 code != 200
 *  11) console.error 与未捕获异常
 *
 * 视口：1920x1080（主）、1366x768（笔记本）、768x1024（平板竖屏，只查溢出）
 *
 * 运行：
 *   $env:NODE_PATH="D:\e2e-tmp\node_modules"; node scripts/ui-audit.mjs
 * 输出：截图 + ui-audit.json 写入 %TEMP%/edge-ui-audit
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, '..');
const OUT = path.join(os.tmpdir(), 'edge-ui-audit');
const BASE = process.env.E2E_BASE || 'http://localhost:3000';
const CHANNEL = process.env.E2E_CHANNEL || 'chrome';

function loadPlaywright() {
  const requireFrom = createRequire(import.meta.url);
  const candidates = [
    'playwright',
    path.join(ROOT, 'node_modules', 'playwright'),
    path.join(ROOT, 'web-app', 'node_modules', 'playwright'),
    'D:/e2e-tmp/node_modules/playwright',
  ];
  for (const c of candidates) {
    try {
      return requireFrom(c);
    } catch {
      /* next */
    }
  }
  console.error('未找到 playwright。请 npm i playwright 到任意目录并设置 NODE_PATH，或放到 D:/e2e-tmp。');
  process.exit(2);
}
const { chromium } = loadPlaywright();

// ---------------- 路由清单 ----------------
// guard: 'public' | 'doctor' | 'admin'
const ROUTES = [
  { path: '/login', name: 'Login', guard: 'public', expectTitle: 'Sign In - MORTIS Clinical', minText: 40 },
  { path: '/register', name: 'Register', guard: 'public', expectTitle: 'Create Account - MORTIS Clinical', minText: 40 },
  { path: '/', name: 'Dashboard', guard: 'doctor', expectTitle: 'Realtime Diagnostics - MORTIS Clinical', minText: 200 },
  { path: '/worklist', name: 'Worklist', guard: 'doctor', minText: 120 },
  { path: '/history', name: 'History', guard: 'doctor', minText: 120 },
  { path: '/trends', name: 'Trends', guard: 'doctor', minText: 120 },
  { path: '/alerts', name: 'Alerts', guard: 'doctor', minText: 80 },
  { path: '/patients', name: 'Patients', guard: 'doctor', minText: 120 },
  { path: '/advice', name: 'Advice', guard: 'doctor', minText: 80 },
  { path: '/followup', name: 'Followup', guard: 'doctor', minText: 80 },
  { path: '/self-tests', name: 'PatientSelfTest', guard: 'doctor', minText: 80 },
  { path: '/profile', name: 'Profile', guard: 'doctor', minText: 60 },
  { path: '/patient-memory', name: 'PatientMemory', guard: 'doctor', minText: 60 },
  { path: '/admin/access', name: 'AdminAccess', guard: 'admin', minText: 120 },
];

const VIEWPORTS = [
  { w: 1920, h: 1080, tag: '1920' },
  { w: 1366, h: 768, tag: '1366' },
  { w: 768, h: 1024, tag: '768' },
  { w: 390, h: 844, tag: '390' },
];

const results = [];
const globalIssues = [];

function short(sel) {
  return sel;
}

// ---------------- 页面内审计函数（在浏览器上下文执行） ----------------
function auditInPage() {
  const vw = window.innerWidth;
  const de = document.documentElement;
  const out = {
    overflowX: de.scrollWidth - de.clientWidth,
    overflowY: de.scrollHeight - de.clientHeight,
    outOfView: [],
    overlaps: [],
    badTokens: [],
    brokenImgs: [],
    tinyClickables: [],
    textLen: 0,
    firstPaintText: '',
    hiddenByCss: 0,
  };

  const visible = (el) => {
    const cs = getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden') return false;
    if (parseFloat(cs.opacity) < 0.1) return false;
    const r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  };

  const pathOf = (el) => {
    const bits = [];
    let cur = el;
    let depth = 0;
    while (cur && cur !== document.body && depth < 4) {
      let s = cur.tagName.toLowerCase();
      if (cur.id) {
        s += '#' + cur.id;
        bits.unshift(s);
        break;
      }
      const cls = (cur.className && typeof cur.className === 'string' ? cur.className : '').trim().split(/\s+/).filter(Boolean).slice(0, 2);
      if (cls.length) s += '.' + cls.join('.');
      bits.unshift(s);
      cur = cur.parentElement;
      depth++;
    }
    return bits.join('>');
  };

  // ---- 1. 元素越出视口右边界 ----
  // 被 overflow:hidden/clip 祖先裁剪掉的不算（视觉上不越界、不产生滚动条）
  const clippedBy = (el) => {
    let p = el.parentElement;
    while (p && p !== document.documentElement) {
      const cs = getComputedStyle(p);
      if (cs.overflowX === 'hidden' || cs.overflowX === 'clip' || cs.overflow === 'hidden') {
        const pr = p.getBoundingClientRect();
        if (pr.right <= vw + 4) return true;
      }
      p = p.parentElement;
    }
    return false;
  };
  const all = document.querySelectorAll('body *');
  for (const el of all) {
    if (!visible(el)) continue;
    const cs = getComputedStyle(el);
    if (cs.position === 'fixed') continue; // 固定层（抽屉/遮罩）允许
    const r = el.getBoundingClientRect();
    if (r.width < 6) continue;
    if (r.right > vw + 4 && r.left < vw) {
      let parentOver = false;
      let p = el.parentElement;
      while (p && p !== document.body) {
        const pr = p.getBoundingClientRect();
        if (pr.right > vw + 4 && pr.width > 0) {
          parentOver = true;
          break;
        }
        p = p.parentElement;
      }
      if (parentOver || clippedBy(el)) continue;
      out.outOfView.push({ sel: pathOf(el), right: Math.round(r.right), width: Math.round(r.width), text: (el.innerText || '').trim().slice(0, 30) });
    }
  }

  const isFixedLayer = (el) => {
    let p = el;
    while (p && p !== document.body) {
      if (getComputedStyle(p).position === 'fixed') return true;
      p = p.parentElement;
    }
    return false;
  };

  // ---- 2. 文字块压盖：用 Range 拿真实文字矩形 ----
  const runs = [];
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  let node;
  while ((node = walker.nextNode())) {
    const val = node.nodeValue;
    if (!val || !val.trim()) continue;
    const p = node.parentElement;
    if (!p) continue;
    const tag = p.tagName;
    if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT') continue;
    if (!visible(p)) continue;
    if (p.closest('[aria-hidden="true"]')) continue;
    if (isFixedLayer(p)) continue; // 固定浮层（底部导航 / 遮罩 / toast）不参与压盖判定
    if (getComputedStyle(p).textOverflow === 'ellipsis' && p.scrollWidth > p.clientWidth + 2) continue; // 省略号是设计
    const rng = document.createRange();
    rng.selectNodeContents(node);
    const rects = rng.getClientRects();
    for (const r of rects) {
      if (r.width < 5 || r.height < 5) continue;
      runs.push({ el: p, l: r.left, t: r.top, r: r.right, b: r.bottom, txt: val.trim().slice(0, 26) });
    }
  }
  // 按 top 排序，滑动窗口比较，避免 O(n^2) 全比
  runs.sort((a, b) => a.t - b.t);
  const maxRuns = 1500;
  const rs = runs.length > maxRuns ? runs.slice(0, maxRuns) : runs;
  const seen = new Set();
  for (let i = 0; i < rs.length; i++) {
    const a = rs[i];
    for (let j = i + 1; j < rs.length; j++) {
      const b = rs[j];
      if (b.t > a.b) break;
      if (a.el === b.el) continue;
      if (a.el.contains(b.el) || b.el.contains(a.el)) continue;
      const iw = Math.min(a.r, b.r) - Math.max(a.l, b.l);
      const ih = Math.min(a.b, b.b) - Math.max(a.t, b.t);
      if (iw <= 3 || ih <= 3) continue;
      const inter = iw * ih;
      const smaller = Math.min((a.r - a.l) * (a.b - a.t), (b.r - b.l) * (b.b - b.t));
      if (smaller <= 0) continue;
      if (inter / smaller < 0.42) continue;
      const key = a.txt + '|' + b.txt + '|' + Math.round(a.t);
      if (seen.has(key)) continue;
      seen.add(key);
      out.overlaps.push({ a: a.txt, b: b.txt, selA: pathOf(a.el), selB: pathOf(b.el), ratio: +(inter / smaller).toFixed(2), top: Math.round(a.t) });
      if (out.overlaps.length >= 12) break;
    }
    if (out.overlaps.length >= 12) break;
  }

  // ---- 3. 异常文案 ----
  const bodyText = document.body.innerText || '';
  const re = /\b(undefined|NaN|\[object Object\]|Invalid Date)\b/g;
  let m;
  const tokSeen = new Set();
  while ((m = re.exec(bodyText))) {
    if (tokSeen.has(m[1])) continue;
    tokSeen.add(m[1]);
    const idx = Math.max(0, m.index - 30);
    out.badTokens.push({ token: m[1], ctx: bodyText.slice(idx, m.index + 30).replace(/\s+/g, ' ') });
  }

  // ---- 4. 裂图 ----
  for (const img of document.querySelectorAll('img')) {
    if (!img.complete) continue;
    if (img.naturalWidth === 0 && img.getAttribute('src')) {
      out.brokenImgs.push(String(img.getAttribute('src')).slice(0, 90));
    }
  }

  // ---- 5. 可点元素过小 ----
  for (const el of document.querySelectorAll('button, a[href], [role="button"], input[type="submit"]')) {
    if (!visible(el)) continue;
    if (el.closest('[aria-hidden="true"]')) continue;
    const r = el.getBoundingClientRect();
    if (r.width < 8 || r.height < 8) {
      out.tinyClickables.push({ sel: pathOf(el), w: Math.round(r.width), h: Math.round(r.height), text: (el.innerText || '').trim().slice(0, 20) });
    }
  }

  out.textLen = bodyText.replace(/\s+/g, '').length;
  out.firstPaintText = bodyText.replace(/\s+/g, ' ').slice(0, 160);
  return out;
}

// ---------------- 浏览器驱动 ----------------
fs.mkdirSync(OUT, { recursive: true });

const browser = await chromium.launch({ channel: CHANNEL, headless: true, args: ['--disable-dev-shm-usage'] });

async function makeSession(login, viewport, tag) {
  const ctx = await browser.newContext({ viewport: { width: viewport.w, height: viewport.h }, locale: 'zh-CN', timezoneId: 'Asia/Shanghai' });
  const page = await ctx.newPage();
  page.setDefaultTimeout(45000);
  const rec = { consoleErrors: [], pageErrors: [], api: [] };
  page.on('console', (m) => {
    if (m.type() === 'error') rec.consoleErrors.push(m.text().slice(0, 300));
  });
  page.on('pageerror', (e) => rec.pageErrors.push(String(e).slice(0, 300)));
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
          if (item.bizCode && (j.message || j.msg)) item.bizMsg = String(j.message || j.msg).slice(0, 120);
        }
      } catch {
        /* body 已消费或非 JSON */
      }
    }
    rec.api.push(item);
  });

  if (login) {
    await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
    await page.waitForSelector('input[placeholder="请输入用户名"]', { timeout: 30000 });
    await page.fill('input[placeholder="请输入用户名"]', login.user);
    await page.fill('input[placeholder="请输入密码"]', login.pass);
    await page.click('button[type=submit]');
    await page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
    await page.waitForTimeout(2500);
  }
  return { ctx, page, rec, tag };
}

function pick(rec, sinceIdx) {
  const api = rec.api.slice(sinceIdx);
  const bad = api.filter((c) => c.s >= 400 || c.bizCode);
  return { api, bad };
}

async function auditRoute(session, route, shotName) {
  const { page, rec } = session;
  const since = rec.api.length;
  const errSince = rec.consoleErrors.length;
  const perrSince = rec.pageErrors.length;

  const resp = await page.goto(BASE + route.path, { waitUntil: 'domcontentloaded' }).catch((e) => null);
  await page.waitForTimeout(route.name === 'Dashboard' ? 4000 : 2800);
  // 让懒加载图表/动画走完
  await page.waitForLoadState('networkidle', { timeout: 8000 }).catch(() => {});

  const dom = await page.evaluate(auditInPage).catch((e) => ({ evalError: String(e).slice(0, 200) }));
  const title = await page.title();
  const url = page.url();
  const { api, bad } = pick(rec, since);
  const consoleErrors = rec.consoleErrors.slice(errSince);
  const pageErrors = rec.pageErrors.slice(perrSince);

  if (shotName) {
    const full = !shotName.startsWith('768'); // 窄屏只截首屏，避免超长图
    await page.screenshot({ path: path.join(OUT, shotName + '.png'), fullPage: full }).catch(() => {});
  }

  return {
    route: route.path,
    name: route.name,
    viewport: session.tag,
    url,
    redirected: !url.endsWith(route.path) && !(route.path === '/' && new URL(url).pathname === '/'),
    titleOk: route.expectTitle ? title === route.expectTitle : null,
    title,
    dom,
    apiCount: api.length,
    apiBad: bad,
    consoleErrors,
    pageErrors,
  };
}

// ---------------- 执行 ----------------
console.log('==> 浏览器:', CHANNEL, ' 目标:', BASE);

// A. 未登录页面（1920）
{
  const s = await makeSession(null, VIEWPORTS[0], '1920');
  for (const r of ROUTES.filter((x) => x.guard === 'public')) {
    const res = await auditRoute(s, r, null);
    results.push(res);
    // 登录页也要截一张
    await s.page.goto(BASE + r.path, { waitUntil: 'domcontentloaded' });
    await s.page.waitForTimeout(1200);
    await s.page.screenshot({ path: path.join(OUT, `1920-${r.name}.png`), fullPage: true }).catch(() => {});
    console.log(`  [public] ${r.path}`);
  }
  await s.ctx.close();
}

// B. doctor 会话，三种视口
for (const vp of VIEWPORTS) {
  const s = await makeSession({ user: process.env.E2E_USER || 'doctor', pass: process.env.E2E_PASS || '123456' }, vp, vp.tag);
  const routes = ROUTES.filter((x) => x.guard === 'doctor');
  for (const r of routes) {
    const shot = `${vp.tag}-${r.name}`;
    const res = await auditRoute(s, r, shot);
    results.push(res);
    const flag = [];
    if (res.redirected) flag.push('REDIRECT->' + res.url);
    if (res.dom.overflowX > 2) flag.push('溢出X=' + res.dom.overflowX);
    if (res.dom.overlaps?.length) flag.push('压盖=' + res.dom.overlaps.length);
    if (res.dom.outOfView?.length) flag.push('越界=' + res.dom.outOfView.length);
    if (res.dom.badTokens?.length) flag.push('脏文案=' + res.dom.badTokens.map((b) => b.token).join(','));
    if (res.apiBad.length) flag.push('API坏=' + res.apiBad.length);
    if (res.consoleErrors.length) flag.push('console=' + res.consoleErrors.length);
    if (res.pageErrors.length) flag.push('异常=' + res.pageErrors.length);
    console.log(`  [${vp.tag}][doctor] ${r.path.padEnd(16)} ${flag.length ? '!! ' + flag.join(' ') : 'ok'}  api=${res.apiCount} text=${res.dom.textLen}`);
  }
  await s.ctx.close();
}

// C. admin 会话：权限管理页 + 复用 admin 视角首页
{
  const s = await makeSession({ user: process.env.ADMIN_USER || 'admin', pass: process.env.ADMIN_PASS || '123456' }, VIEWPORTS[0], '1920');
  for (const r of ROUTES.filter((x) => x.guard === 'admin')) {
    const res = await auditRoute(s, r, `1920-${r.name}`);
    results.push(res);
    const flag = [];
    if (res.redirected) flag.push('REDIRECT->' + res.url);
    if (res.dom.overflowX > 2) flag.push('溢出X=' + res.dom.overflowX);
    if (res.dom.overlaps?.length) flag.push('压盖=' + res.dom.overlaps.length);
    if (res.dom.badTokens?.length) flag.push('脏文案');
    if (res.apiBad.length) flag.push('API坏=' + res.apiBad.length);
    if (res.consoleErrors.length) flag.push('console=' + res.consoleErrors.length);
    console.log(`  [1920][admin ] ${r.path.padEnd(16)} ${flag.length ? '!! ' + flag.join(' ') : 'ok'}  api=${res.apiCount} text=${res.dom.textLen}`);
  }
  // admin 看板（数据范围不同）
  const dash = await auditRoute(s, { path: '/', name: 'DashboardAdmin', expectTitle: 'Realtime Diagnostics - MORTIS Clinical' }, '1920-DashboardAdmin');
  results.push(dash);
  console.log(`  [1920][admin ] /                  api=${dash.apiCount} text=${dash.dom.textLen}`);
  await s.ctx.close();
}

await browser.close();

// ---------------- 汇总 ----------------
const problems = [];
for (const r of results) {
  const meta = ROUTES.find((x) => x.path === r.route);
  const dips = [];
  if (r.redirected) dips.push({ kind: 'redirect', detail: r.url });
  if (r.titleOk === false) dips.push({ kind: 'title', detail: `${r.title} != ${meta?.expectTitle}` });
  if (r.dom?.evalError) dips.push({ kind: 'eval', detail: r.dom.evalError });
  if ((r.dom?.overflowX ?? 0) > 2) dips.push({ kind: 'overflowX', detail: r.dom.overflowX });
  if (r.dom?.outOfView?.length) dips.push({ kind: 'outOfView', detail: r.dom.outOfView.slice(0, 5) });
  if (r.dom?.overlaps?.length) dips.push({ kind: 'overlap', detail: r.dom.overlaps.slice(0, 6) });
  if (r.dom?.badTokens?.length) dips.push({ kind: 'badToken', detail: r.dom.badTokens });
  if (r.dom?.brokenImgs?.length) dips.push({ kind: 'brokenImg', detail: r.dom.brokenImgs });
  if (r.dom?.tinyClickables?.length) dips.push({ kind: 'tinyClick', detail: r.dom.tinyClickables.slice(0, 5) });
  if (r.apiBad?.length) dips.push({ kind: 'api', detail: r.apiBad });
  if (r.consoleErrors?.length) dips.push({ kind: 'console', detail: r.consoleErrors.slice(0, 4) });
  if (r.pageErrors?.length) dips.push({ kind: 'pageError', detail: r.pageErrors.slice(0, 4) });
  const minText = meta?.minText ?? 50;
  if ((r.dom?.textLen ?? 0) < minText) dips.push({ kind: 'emptyPage', detail: `textLen=${r.dom?.textLen} < ${minText}` });
  if (dips.length) problems.push({ name: r.name, route: r.route, viewport: r.viewport, dips });
}

fs.writeFileSync(path.join(OUT, 'ui-audit.json'), JSON.stringify({ at: new Date().toISOString(), base: BASE, results, problems }, null, 2), 'utf-8');

console.log('\n===== 汇总 =====');
console.log('审计页面数:', results.length, '（含视口重复）');
console.log('有问题的页面:', problems.length);
for (const p of problems) {
  console.log(`\n!!! ${p.name} ${p.route} @${p.viewport}`);
  for (const d of p.dips) console.log('    -', d.kind, JSON.stringify(d.detail).slice(0, 420));
}
console.log('\n产物:', OUT);
process.exit(problems.length ? 1 : 0);

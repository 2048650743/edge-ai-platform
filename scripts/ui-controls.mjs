/**
 * 控件清单探测：登录后遍历各页面，导出所有可交互元素（不点击），用于设计交互测试。
 * 运行：NODE_PATH=D:\e2e-tmp\node_modules node scripts/ui-controls.mjs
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

const BASE = 'http://localhost:3000';
const OUT = path.join(os.tmpdir(), 'edge-ui-audit');
const ROUTES = ['/', '/worklist', '/history', '/trends', '/alerts', '/patients', '/advice', '/followup', '/self-tests', '/profile', '/patient-memory'];

const browser = await chromium.launch({ channel: 'chrome', headless: true });
const ctx = await browser.newContext({ viewport: { width: 1680, height: 1050 }, locale: 'zh-CN' });
const page = await ctx.newPage();

await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
await page.waitForSelector('input[placeholder="请输入用户名"]');
await page.fill('input[placeholder="请输入用户名"]', 'doctor');
await page.fill('input[placeholder="请输入密码"]', process.env.E2E_PASS || '123456');
await page.click('button[type=submit]');
await page.waitForURL((u) => !u.pathname.includes('login'), { timeout: 60000 });
await page.waitForTimeout(2500);

const all = {};
for (const r of ROUTES) {
  await page.goto(BASE + r, { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(2600);
  const info = await page.evaluate(() => {
    const vis = (el) => {
      const cs = getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || +cs.opacity < 0.1) return false;
      const b = el.getBoundingClientRect();
      return b.width > 0 && b.height > 0;
    };
    const txt = (el) => (el.innerText || el.value || el.getAttribute('placeholder') || el.getAttribute('title') || '').replace(/\s+/g, ' ').trim().slice(0, 40);
    const btns = [...document.querySelectorAll('button, [role="button"]')].filter(vis).map((el) => ({
      t: txt(el), dis: el.disabled || el.getAttribute('aria-disabled') === 'true',
    }));
    const inputs = [...document.querySelectorAll('input, select, textarea')].filter(vis).map((el) => ({
      tag: el.tagName.toLowerCase(), type: el.getAttribute('type') || '', ph: el.getAttribute('placeholder') || '', name: el.getAttribute('name') || '', id: el.id || '', val: (el.value || '').slice(0, 20),
    }));
    const tabs = [...document.querySelectorAll('a[href], [role="tab"]')].filter(vis).map((el) => txt(el)).filter(Boolean).slice(0, 40);
    return { btns, inputs, tabs };
  });
  all[r] = info;
  console.log(`\n===== ${r} =====`);
  console.log('按钮:', info.btns.map((b) => b.t + (b.dis ? '(禁用)' : '')).join(' | ') || '(无)');
  console.log('输入:', info.inputs.map((i) => `${i.tag}${i.type ? ':' + i.type : ''}[${i.ph || i.name || i.id || i.val}]`).join(' | ') || '(无)');
}

fs.writeFileSync(path.join(OUT, 'controls.json'), JSON.stringify(all, null, 2), 'utf-8');
console.log('\n产物:', path.join(OUT, 'controls.json'));
await browser.close();

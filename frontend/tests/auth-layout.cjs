// Requires Playwright and Edge. Run against a local Vite server, no account needed.
const { chromium } = require('playwright');
const assert = require('node:assert/strict');

(async () => {
  const browser = await chromium.launch({ channel: 'msedge' });
  try {
    const page = await browser.newPage();
    for (const path of ['/register', '/login']) {
      await page.setViewportSize({ width: 1366, height: 850 });
      await page.goto('http://127.0.0.1:15173' + path, { waitUntil: 'domcontentloaded' });
      await page.locator('button[type=submit]').waitFor();
      await page.evaluate(() => document.fonts.ready);
      for (const width of [1366, 390, 360]) {
        await page.setViewportSize({ width, height: 850 });
        await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
        const actual = await page.evaluate(() => document.documentElement.scrollWidth);
        assert.equal(actual, width, path + ' overflows at ' + width);
      }
    }
  } finally {
    await browser.close();
  }
})();

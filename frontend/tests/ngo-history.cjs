// Read-only browser regression for a QA NGO with collected and declined offers.
const { chromium } = require('playwright');
const assert = require('node:assert/strict');

(async () => {
  const browser = await chromium.launch({ channel: 'msedge' });
  try {
    const page = await browser.newPage();
    await page.goto('http://127.0.0.1:15173/login', { waitUntil: 'domcontentloaded' });
    await page.fill('input[type=email]', 'qango@example.test');
    await page.fill('input[type=password]', process.env.QAPW);
    await page.click('button[type=submit]');
    await page.getByText('History', { exact: true }).click();
    const collected = page.locator('article').filter({ hasText: 'COLLECTED' }).first();
    const declined = page.locator('article').filter({ hasText: 'DECLINED' }).first();
    await collected.waitFor();
    await declined.waitFor();
    assert.equal(await collected.locator('.privacy-hint,.pickup-code-value').count(), 0);
    assert.equal(await declined.locator('.privacy-hint').count(), 1);
    assert.equal(await declined.locator('a[href^="tel:"],.pickup-code-value').count(), 0);
  } finally {
    await browser.close();
  }
})();

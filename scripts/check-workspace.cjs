// Disposable CI stack only. Block third-party traffic so a CDN outage cannot hide a broken review.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { readFile } = require('node:fs/promises');

async function check() {
  const port = Number(process.env.CHECK_PORT);
  assert(Number.isInteger(port) && port > 0 && port <= 65535);
  const origin = 'http://127.0.0.1:' + port;
  const slug = 'check-' + randomUUID();
  const email = slug + '@example.invalid';
  const password = randomUUID();
  const browser = await chromium.launch({ channel: 'chrome' });
  try {
    const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
    page.setDefaultTimeout(12000);
    const errors = [];
    let briefings = 0;
    page.on('request', req => {
      if (req.url() === origin + '/api/ai/executive-briefing') briefings++;
    });
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.origin === origin) return route.continue();
      errors.push('Unexpected external dependency ' + url.origin);
      return route.abort();
    });
    async function signIn() {
      await page.fill('#email', email);
      await page.fill('#password', password);
      await page.click('#authSubmit');
      await page.locator('#kpis article').first().waitFor();
    }
    await page.goto(origin);
    await page.locator('#authSubmit').waitFor();
    assert.equal(await page.isVisible('#dashboard'), false);
    await page.click('#registerTab');
    await page.fill('#tenantName', 'Isolated cost review');
    await page.fill('#tenantSlug', slug);
    await signIn();
    await page.setInputFiles('#csvFile', 'samples/aws-startup-export.csv');
    const review = page.locator('#findings tr').filter({ hasText: '$231.00' });
    await review.getByRole('button', { name: 'Resolve', exact: true }).waitFor();
    assert.match(await page.innerText('#kpis'), /\$372\.65/);
    assert.equal(await page.locator('#findings tr').count(), 4);
    assert.match(await page.innerText('#ruleChart'), /\$231\.00/);
    assert.equal(briefings, 0, 'Import must not trigger a briefing');
    await page.click('#briefingButton');
    await page.locator('#briefing').getByText('$372.65/month', { exact: true }).waitFor();
    await review.getByRole('button', { name: 'Resolve', exact: true }).click();
    await review.getByText('RESOLVED', { exact: true }).waitFor();
    assert.equal(await page.isVisible('#briefing'), false, 'Previous estimate should disappear');
    await page.click('#briefingButton');
    await page.locator('#briefing').getByText('$141.65/month', { exact: true }).waitFor();
    await page.click('#logout');
    await page.locator('#loginTenantSlug').waitFor();
    await page.fill('#loginTenantSlug', slug);
    await signIn();
    await review.getByText('RESOLVED', { exact: true }).waitFor();
    assert.match(await page.innerText('#kpis'), /\$141\.65/);
    assert.match(await page.innerText('#kpis'), /Resolved estimates\s+\$231\.00/);
    assert.doesNotMatch(await page.innerText('#ruleChart'), /\$231\.00/);
    await page.selectOption('#statusFilter', 'OPEN');
    assert.equal(await page.locator('#findings tr').count(), 3);
    const pending = page.waitForEvent('download');
    await page.click('#export');
    const csv = await readFile(await (await pending).path(), 'utf8');
    assert.equal(csv.trim().split(/\r?\n/).length, 5);
    assert.equal((csv.match(/RESOLVED/g) || []).length, 1);
    assert.deepEqual(errors, []);
    console.log('PASS new workspace, 12-resource import, resolution, new login, open filter and full history export');
  } finally {
    await browser.close();
  }
}
check().catch(error => { console.error(error); process.exitCode = 1; });

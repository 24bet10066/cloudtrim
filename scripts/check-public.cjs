// Anonymous, read-only check. Only the checked-in AWS sample enters the browser.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');

async function check() {
  const browser = await chromium.launch({ channel: 'chrome' });
  try {
    const page = await browser.newPage({ viewport: { width: 390, height: 844 } });
    page.setDefaultTimeout(15000);
    const started = Date.now();
    const response = await page.goto('https://24bet10066.github.io/cloudtrim/');
    assert.equal(response.status(), 200);
    await page.locator('#count').filter({ hasText: /^35 resources$/ }).waitFor();
    assert.equal(await page.innerText('#open'), '14');
    assert.equal(await page.innerText('#waste'), '$2,156.15');
    console.log('Public sample rendered in %d ms from this runner', Date.now() - started);

    await page.selectOption('#dataset', 'azure-nonprod-export');
    await page.locator('#source').filter({ hasText: /AZURE/i }).waitFor();
    assert.equal(await page.innerText('#waste'), '$368.15');
    await page.setInputFiles('#file', 'samples/aws-startup-export.csv');
    await page.locator('#source').filter({ hasText: /Imported inventory.*AWS/i }).waitFor();
    assert.equal(await page.innerText('#waste'), '$372.65');
    assert.equal(await page.innerText('#open'), '4');

    const largest = page.locator('#list details').first();
    assert.match(await largest.locator('summary').innerText(), /analytics-dev-large/);
    await largest.locator('summary').click();
    await largest.getByRole('button', { name: 'Mark resolved' }).click();
    assert.equal(await page.innerText('#waste'), '$141.65');
    assert.equal(await page.innerText('#open'), '3');
    const pending = page.waitForEvent('download');
    await page.click('#export');
    const csv = await fs.readFile(await (await pending).path(), 'utf8');
    assert.equal(csv.trim().split(/\r?\n/).length, 4);
    assert.doesNotMatch(csv, /analytics-dev-large/);
    console.log('PASS Azure sample, AWS upload, review and filtered CSV export');
  } finally {
    await browser.close();
  }

  const origin = process.env.CLOUDTRIM_PUBLIC_URL;
  if (!origin) {
    console.log('Spring Boot host not configured. Only the public browser app was tested.');
    return;
  }
  const url = new URL(origin);
  assert.equal(url.protocol, 'https:');
  assert.equal(url.origin + '/', url.href, 'Configure just the public HTTPS origin');
  const res = await fetch(new URL('/actuator/health', url), {
    signal: AbortSignal.timeout(10000), redirect: 'error'
  });
  assert.equal(res.status, 200);
  assert.equal((await res.json()).status, 'UP');
  console.log('PASS public Spring Boot readiness');
}

check().catch(error => {
  console.error(error);
  process.exitCode = 1;
});

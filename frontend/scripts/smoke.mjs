import { chromium } from 'playwright';
import { readFile, mkdir } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const environment = Object.fromEntries((await readFile(path.join(root, '.env'), 'utf8')).split(/\r?\n/)
  .filter(line => line && !line.startsWith('#') && line.includes('='))
  .map(line => { const separator = line.indexOf('='); return [line.slice(0, separator), line.slice(separator + 1)]; }));
const output = path.join(root, 'target/ui');
await mkdir(output, { recursive: true });
const browser = await chromium.launch({ headless: true,
  executablePath: process.env.CHROME_PATH || (process.platform === 'darwin'
    ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : undefined) });
let page;
try {
  page = await browser.newPage({ viewport: { width: 1440, height: 1080 }, deviceScaleFactor: 1, acceptDownloads: true });
  const failures = [];
  page.on('pageerror', error => failures.push(error.message));
  page.on('requestfailed', request => failures.push(request.failure()?.errorText || 'Network failure'));
  await page.goto(process.env.APP_URL || 'http://127.0.0.1:5173', { waitUntil: 'networkidle' });
  await page.getByLabel('Kullanıcı adı', { exact: true }).fill(environment.AUTH_USER || 'admin');
  await page.getByLabel('Parola', { exact: true }).fill(environment.AUTH_PASSWORD);
  await page.getByRole('button', { name: /Bağlan/ }).click();
  await page.getByText('Canlı takip').waitFor();

  const seed = 900_000_000 + Date.now() % 10_000_000;
  const digits = String(seed).split('').map(Number);
  const odd = digits.filter((_, i) => i % 2 === 0).reduce((a, b) => a + b, 0);
  const even = digits.filter((_, i) => i % 2 === 1).reduce((a, b) => a + b, 0);
  const tenth = ((odd * 7 - even) % 10 + 10) % 10;
  const national = `${seed}${tenth}${(odd + even + tenth) % 10}`;
  const row = `UI-${seed},Synthetic,Customer,${national},ui@example.com,,2000-01-01,2026-01-01\r\n`;
  const csv = 'Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date\r\n'
    + row + row.replace('ui@example.com', 'invalid-email') + row;
  const name = `ui-smoke-${seed}.csv`;
  await page.locator('input[type=file]').setInputFiles({ name, mimeType: 'text/csv', buffer: Buffer.from(csv) });
  await page.getByRole('button', { name: 'Aktarımı başlat' }).click();
  await page.waitForFunction(fileName => document.querySelector('.selected-file h2')?.textContent === fileName
    && document.querySelector('.progress-card .ant-tag')?.textContent === 'Kısmi tamamlandı', name, { timeout: 30000 });
  const counts = await page.locator('.count-grid strong').allTextContents();
  if (counts.join(',') !== '1,1,1') throw new Error('Dashboard counters are incorrect');
  await page.screenshot({ path: path.join(output, 'before-download.png'), fullPage: true });
  const [download] = await Promise.all([
    page.waitForEvent('download'),
    page.getByRole('button', { name: /Hata raporu/ }).click()
  ]);
  const reportPath = path.join(output, 'smoke-errors.csv');
  await download.saveAs(reportPath);
  const report = await readFile(reportPath, 'utf8');
  if (!report.includes('VALIDATION') || !report.includes('DUPLICATE')) throw new Error('Missing errors in downloaded CSV');
  await page.screenshot({ path: path.join(output, 'desktop.png'), fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({ path: path.join(output, 'mobile.png'), fullPage: true });
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth);
  if (overflow) throw new Error('Mobile page overflows horizontally');
  await page.getByRole('button', { name: 'Çıkış' }).click();
  await page.getByRole('button', { name: /Bağlan/ }).waitFor();
  if (failures.length) throw new Error('Browser runtime errors: ' + failures.join('; '));
  console.log('PASS: login, CSV upload, live counters, CSV download, desktop/mobile layout, logout.');
} catch (error) {
  if (page) await page.screenshot({ path: path.join(output, 'failure.png'), fullPage: true });
  throw error;
} finally { await browser.close(); }

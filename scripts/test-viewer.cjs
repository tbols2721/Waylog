// End-to-end browser test. Never contact GitHub or a map provider during CI.
const {chromium} = require('playwright-core');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {spawn} = require('node:child_process');
const sample = JSON.parse(fs.readFileSync('examples/simulated-route.json', 'utf8'));

async function test() {
  const server = spawn('python3', ['viewer/Waylog.py', '--no-browser']);
  let browser;
  try {
    const url = await new Promise((resolve, reject) => {
      server.once('error', reject);
      server.stdout.once('data', data => resolve(data.toString().split(' ')[1]));
      server.once('exit', () => reject(Error('Viewer stopped unexpectedly')));
    });
    assert.equal(new URL(url).hostname, '127.0.0.1');
    assert.equal((await fetch(url+'examples/simulated-route.json')).status, 404);
    browser = await chromium.launch({channel:'chrome', headless:true});
    const page = await browser.newPage({viewport:{width:1440,height:900},timezoneId:'America/Chicago'});
    const errors = [],requests = [];
    const loc = id => page.locator('#'+id);
    page.setDefaultTimeout(8000);
    page.on('pageerror', e => errors.push(e.message));
    let privateRepo = false;
    await page.route('**/*', route => {
      const req = route.request();
      const endpoint = new URL(req.url());
      if (req.url() === url) return route.continue();
      if (endpoint.host === 'tile.openstreetmap.org') return route.fulfill({status:204});
      if (endpoint.host !== 'api.github.com' || req.method() !== 'GET') {
        errors.push('Unexpected network request');
        return route.abort();
      }
      requests.push(endpoint.pathname);
      let json = {private:privateRepo,visibility:privateRepo?'private':'public',full_name:'owner/archive',default_branch:'main',size:10};
      if (endpoint.pathname.includes('/git/trees/')) {
        json = {tree:['25','26','27'].map(day => ({
          path:'waylog/abc/2026-12-'+day+'.json', type:'blob',mode:'100644',size:7000
        }))};
      } else if (endpoint.pathname.includes('/contents/')) json=sample;
      return route.fulfill({json,headers:{'Access-Control-Allow-Origin':'*'}});
    });
    await page.goto(url);
    assert.equal(await loc('points').innerText(), '17');
    await loc('maps').click();
    assert.equal(await page.locator('#tiles img').count(), 0);
    const [picker]=await Promise.all([page.waitForEvent('filechooser'),loc('open').click()]);
    await picker.setFiles(['examples/simulated-route.json','examples/simulated-route.json']);
    await page.getByText('2 local files').waitFor();
    assert.equal(await loc('points').innerText(), '17');
    await page.locator('#list button').nth(4).click();
    assert.equal(await loc('seek').inputValue(), '4');
    const coord=await page.evaluate(()=>({x:points[7].sx,y:points[7].sy}));
    await loc('track').click({position:coord});
    assert.equal(await loc('seek').inputValue(), '7');
    for (const id of ['in','out','fit']) await loc(id).click();
    await loc('rate').selectOption('10');
    await loc('play').click();
    await page.waitForFunction(()=>Number(document.querySelector('#seek').value)>7);
    await loc('play').click();
    await loc('insights').click();
    assert.match(await loc('report').innerText(), /Distance by day/);
    await loc('trips').click();
    assert.equal(await page.locator('#report button').count(),1);
    await page.locator('#report button').click();
    await loc('from').fill('2026-12-26T16:05');
    await loc('from').blur();
    assert.equal(await loc('points').innerText(), '12');
    await loc('download').click();
    const [file] = await Promise.all([page.waitForEvent('download'),loc('json').click()]);
    const selection = JSON.parse(fs.readFileSync(await file.path(), 'utf8'));
    assert.equal(selection.pointCount,12);
    assert.equal(selection.points.length,12);
    assert.equal(selection.points[0].segmentStart,true);
    await loc('reset').click();
    assert.equal(await loc('points').innerText(),'17');

    await loc('github').click();
    await loc('repo').fill('owner/archive');
    await loc('gitFrom').fill('2026-12-26');
    await loc('gitTo').fill('2026-12-26');
    async function openArchive(){
      await loc('token').fill('github_'+'pat_'+'x'.repeat(32));
      await loc('fetch').click();
    }
    await openArchive();
    await page.getByText('Choose your private repository.',{exact:false}).waitFor();
    assert.equal(requests.length,1);
    privateRepo = true;
    await openArchive();
    await loc('connect').waitFor({state:'hidden'});
    assert.equal(await loc('token').inputValue(),'');
    assert.equal(requests.length,4);
    assert.equal(requests.at(-1),'/repos/owner/archive/contents/waylog/abc/2026-12-26.json');
    await page.setViewportSize({width:390,height:844});
    assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    await loc('file').setInputFiles({name:'bad.json',mimeType:'application/json',buffer:Buffer.from('invalid')});
    await page.getByText('Could not open this file.',{exact:false}).waitFor();
    assert.deepEqual(errors,[]);
    console.log('Viewer import, history, playback, filters, reports, exports, GitHub, and mobile checks passed');
  } finally {
    server.kill();
    await browser?.close();
  }
}
test().catch(e=>{console.error(e);process.exitCode=1});

// Local synthetic benchmark. Run against either viewer folder with tiles off.
const {chromium} = require('playwright-core');
const {pathToFileURL} = require('node:url');
const {join} = require('node:path');

async function benchmark() {
  const browser = await chromium.launch({channel:'chrome', headless:true});
  try {
    const file = join(process.argv[2] || 'viewer', 'Waylog.html');
    const page = await browser.newPage({viewport:{width:1440,height:900},timezoneId:'America/Chicago'});
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    await page.goto(pathToFileURL(file).href);
    await page.waitForFunction(() => width > 0);
    const results = await page.evaluate(async () => {
      const rows = Array.from({length:62000}, (_,i) => ({
        sessionId:1, timestampMs:1800000000000+i*1000, intervalSeconds:1,
        latitude:41.9+.025*Math.sin(i*.00082), longitude:-87.7+.06*Math.cos(i*.00093),
        speedMetersPerSecond:4, accuracyMeters:3, id:i+1
      }));
      function flush() {
        for (const layer of map.querySelectorAll('canvas')) layer.getContext('2d').getImageData(0,0,1,1);
      }
      const out = [];
      for (let i=0; i<=5; i++) {
        await new Promise(requestAnimationFrame);
        const start = performance.now();
        load({schemaVersion:1,points:rows}, 'Simulation');
        flush();
        const loaded = performance.now();
        for (let j=1; j<=10; j++) { select(j); flush(); }
        const selectedAt = performance.now();
        for (let j=1; j<=3; j++) { centerX+=.000001; draw(); flush(); }
        const end = performance.now();
        if (selected!==10 || points.length!==62000) throw Error('Unexpected selection');
        if (i>0) out.push({load:loaded-start,select:(selectedAt-loaded)/10,pan:(end-selectedAt)/3});
      }
      return out;
    });
    if (errors.length) throw Error(errors.join(', '));
    console.log('Chrome', browser.version(), 'in milliseconds');
    console.table(results);
    for (const key of ['load','select','pan']) {
      console.log('Median', key, results.map(r=>r[key]).sort((a,b)=>a-b)[2].toFixed(2));
    }
  } finally {
    await browser.close();
  }
}
benchmark().catch(e=>{console.error(e);process.exitCode=1});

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
    let privateRepo = false,atlasLoads=0,tileLoads=0;
    await page.route('**/*', route => {
      const req = route.request();
      const endpoint = new URL(req.url());
      if (req.url()===url+'atlas.js') atlasLoads++;
      if (req.url().startsWith(url)) return route.continue();
      if (endpoint.host === 'tile.openstreetmap.org') {tileLoads++;return route.fulfill({status:204})}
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
    const notesRequests=[];
    // Popup requests are captured at the context before opening, and nonlocal
    // popup traffic fails closed. Existing page-scoped controlled routes remain.
    await page.context().route('**/*',route=>{
      notesRequests.push(route.request().url());
      return route.request().url()===url+'whats-new.html' ? route.continue() : route.abort();
    });
    const popupPromise=page.waitForEvent('popup');
    await page.getByRole('link',{name:"What's new",exact:true}).click();
    const notes=await popupPromise;
    await notes.waitForLoadState('load');
    assert.equal(notes.url(),url+'whats-new.html');
    assert.equal(await notes.getByRole('heading',{level:1}).innerText(),"What's new in Waylog");
    assert.match(await notes.locator('main').innerText(),/Desktop viewer changes/);
    assert(!((await notes.locator('main').innerText()).includes("Spatial & safety")));
    assert.deepEqual(notesRequests,[url+'whats-new.html']);
    await page.context().unroute('**/*');
    await notes.close();
    assert.equal(await loc('points').innerText(), '17');
    // Small synthetic budgets verify exact/off-by-one limits without stressing the browser.
    const bounds=await page.evaluate(async()=>{
      const reject=f=>{try{f();return false}catch{return true}};
      const rejectAsync=async f=>{try{await f();return false}catch{return true}};
      checkFileSelection([{size:2},{size:3}],5,2);
      const rows={schemaVersion:1,pointCount:2,points:[{},{}]};
      const timeline={locations:[1,2].map(n=>({timestampMs:1000*n,latitudeE7:100,longitudeE7:100}))};
      const response=()=>new Response(new Uint8Array([1,2,3]));
      return [
        reject(()=>checkFileSelection([{size:2},{size:4}],5,2)),
        reject(()=>checkFileSelection([{size:0},{size:0}],1,1)),
        normalizeFile(rows,2).points.length===2,reject(()=>normalizeFile(rows,1)),
        normalizeFile(timeline,2).points.length===2,reject(()=>normalizeFile(timeline,1)),
        (await boundedBody(response(),3)).byteLength===3,
        await rejectAsync(()=>boundedBody(response(),2)),
        await rejectAsync(()=>boundedBody(new Response('ab',{headers:{'Content-Length':'1'}}),1))
      ];
    });
    assert(bounds.every(Boolean),'Import boundaries must reject before replacing the journal');

    await loc('maps').click();
    assert.equal(await page.locator('#tiles img').count(), 0);
    await loc('expedition').click();
    const feature=page.getByLabel('Explore features');
    for(const name of ['Fog of War','First visits','’80s mode']){
      const button=page.getByText(name,{exact:true});
      await button.click();
      assert.equal(await button.getAttribute('aria-pressed'),'true');
      await button.click();
    }
    await feature.selectOption('heat');
    await page.getByText('Open 3D heatmap').click();
    assert(await page.locator('#editor canvas').isVisible());
    await page.getByRole('slider',{name:'Rotation'}).press('ArrowRight');
    await page.locator('#editor button:not(.close)').first().click();
    assert(!(await loc('editor').isVisible()));
    await feature.selectOption('year');
    await loc('yearStop').click();
    await page.waitForFunction(()=>Number(document.querySelector('#seek').value)>0);
    await loc('yearStop').click();
    assert.equal(await loc('yearStatus').count(),0);
    const [csvReport]=await Promise.all([page.waitForEvent('download'),page.getByText('Download monthly & annual CSV').click()]);
    const summary=fs.readFileSync(await csvReport.path(),'utf8').trim().split(/\r?\n/);
    assert.equal(summary.length,14);
    assert.match(summary[1],/^2026,798\.\d+,80,17$/);
    await feature.selectOption('photos');
    await page.getByLabel('Select photos').setInputFiles({name:'local.png',mimeType:'image/png',
      buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aT8kAAAAASUVORK5CYII=','base64')});
    await page.locator('#report input[type=datetime-local]').fill('2026-12-26T16:04:53');
    await page.locator('#report input[type=datetime-local]').blur();
    await page.locator('.photo').click();
    assert.equal(await loc('seek').inputValue(),'3');
    await page.getByText('Clear photos').click();
    assert.equal(await page.locator('.photo').count(),0);
    // Report model cuts private circles and never bridges a removed point.
    const masked=await page.evaluate(()=>{
      const rows=Array.from({length:21},(_,i)=>({lat:0,lon:i*.001,t:i*5000,session:1,interval:5,
        x:.5+i*.001/360,y:.5,split:false}));
      const zone={lat:0,lon:.010,radius:150};
      const model=posterModel(rows,100,[zone]);
      return {count:model.count,paths:model.paths.map(p=>p.map(q=>q.lon)),distance:model.distance};
    });
    assert(masked.count<21 && masked.count>0);
    assert(masked.paths.every(path=>path.every(lon=>lon>0&&lon<.020&&Math.abs(lon-.010)>.0013)));
    assert(masked.paths.every(path=>!(Math.min(...path)<.010&&Math.max(...path)>.010)));
    assert(masked.distance>0);
    const prePosterRequests=requests.length,prePosterTiles=tileLoads;
    await feature.selectOption('poster');
    await page.getByText('Preview trip report').click();
    const editor=loc('editor');
    assert(await loc('posterPreview').isVisible());
    assert(await editor.getByText('Download PDF report',{exact:true}).isDisabled());
    await editor.getByLabel('Endpoint masking').selectOption('100');
    await editor.getByText('Additional private zones').click();
    await editor.getByLabel('Latitude',{exact:true}).fill('41.884');
    await editor.getByLabel('Longitude',{exact:true}).fill('-87.6215');
    await editor.getByLabel('Radius (m)').fill('50');
    await editor.getByText('Add private circle').click();
    assert(await editor.getByText('Private circle 1').isVisible());
    await editor.getByLabel('Poster journal note').fill('Synthetic Lakefront note');
    const syntheticPhoto=await page.evaluate(()=>{
      const c=document.createElement('canvas');c.width=240;c.height=160;
      const g=c.getContext('2d');g.fillStyle='#c4d9ea';g.fillRect(0,0,240,160);
      g.fillStyle='#e5bd81';g.beginPath();g.arc(160,55,30,0,2*Math.PI);g.fill();
      g.fillStyle='#608f71';g.fillRect(0,120,240,40);return c.toDataURL('image/png').split(',')[1];
    });
    await editor.getByLabel('Add photos').setInputFiles({name:'not-in-report-location.png',mimeType:'image/png',
      buffer:Buffer.from(syntheticPhoto,'base64')});
    await editor.getByAltText('Photo selected for the poster').waitFor();
    await editor.getByLabel('I reviewed the masked preview').check();
    assert(await editor.getByText('Download PDF report',{exact:true}).isEnabled());
    if(process.env.WAYLOG_POSTER_EVIDENCE) {
      fs.mkdirSync(process.env.WAYLOG_POSTER_EVIDENCE,{recursive:true});
      await loc('posterPreview').screenshot({path:process.env.WAYLOG_POSTER_EVIDENCE+'/preview.png'});
    }
    const [pngPoster]=await Promise.all([page.waitForEvent('download'),editor.getByText('Download PNG poster').click()]);
    const png=fs.readFileSync(await pngPoster.path());
    assert.equal(png.subarray(1,4).toString(),'PNG');
    assert.equal(png.readUInt32BE(16),1530);assert.equal(png.readUInt32BE(20),1980);
    const [pdfReport]=await Promise.all([page.waitForEvent('download'),editor.getByText('Download PDF report').click()]);
    const pdf=fs.readFileSync(await pdfReport.path()),ascii=pdf.toString('latin1');
    assert(ascii.startsWith('%PDF-1.4'));
    assert(ascii.includes('/MediaBox [0 0 612 792]'));
    assert(!ascii.includes('not-in-report-location.png')&&!ascii.includes('41.884')&&!ascii.includes('Synthetic Lakefront note'));
    const xref=Number(ascii.match(/startxref\s+(\d+)/)[1]);
    assert.equal(pdf.subarray(xref,xref+4).toString(),'xref');
    if(process.env.WAYLOG_POSTER_EVIDENCE) {
      fs.writeFileSync(process.env.WAYLOG_POSTER_EVIDENCE+'/report.pdf',pdf);
      fs.writeFileSync(process.env.WAYLOG_POSTER_EVIDENCE+'/poster.png',png);
    }
    // Every edit invalidates preview approval.
    await editor.getByLabel('Poster journal note').fill('Edited synthetic note');
    assert(await editor.getByText('Download PDF report',{exact:true}).isDisabled());
    assert.equal(requests.length,prePosterRequests);assert.equal(tileLoads,prePosterTiles);
    await editor.getByRole('button',{name:'Close'}).click();
    await feature.selectOption('history');
    await page.getByLabel('Historical layer').selectOption('1900');
    await page.getByText(/1893 · World’s Columbian Exposition/).first().click();
    assert.equal(await page.evaluate(()=>era.year),1900);
    await page.getByLabel('Historical layer').selectOption('off');
    await loc('timeline').click();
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
    assert.equal(await page.locator('#report .detail').count(),1);
    await page.locator('#report .detail').click();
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

    await loc('insights').click();
    const insight=page.getByLabel('Insight type');
    assert.equal(atlasLoads,0);
    await insight.selectOption('travel');
    await page.getByText('Cook County, IL',{exact:false}).waitFor();
    assert.match(await loc('report').innerText(),/Chicago/);
    await insight.selectOption('trend');
    assert.match(await loc('report').innerText(),/Year comparison/);
    await insight.selectOption('routes');
    assert.match(await loc('report').innerText(),/Best departure/);
    await loc('find').click();
    await page.getByText('When was I last in Chicago?').click();
    await page.getByText('Last seen',{exact:false}).waitFor();
    assert.equal(atlasLoads,1);
    assert.equal(await page.locator('.days button:enabled').count(),1);
    await loc('trips').click();
    await page.getByText('Edit',{exact:true}).click();
    await loc('editor').getByLabel('Name').fill('Lakefront');
    await loc('editor').getByLabel('Notes').fill('Synthetic note');
    await loc('editor').getByLabel('Photo',{exact:true}).setInputFiles({name:'journal-photo.png',mimeType:'image/png',
      buffer:Buffer.from(syntheticPhoto,'base64')});
    await loc('editor').getByAltText('Saved trip photo').waitFor();
    await loc('editor').locator('button').filter({hasText:'Split at'}).click();
    assert.equal(await page.locator('#report .detail').count(),2);
    await page.getByText('Compare',{exact:true}).first().click();
    await page.getByText('Compare',{exact:true}).first().click();
    assert.equal(await page.evaluate(()=>comparison.length),2);
    await page.getByText('Edit',{exact:true}).first().click();
    await page.getByText('Merge with next segment').click();
    assert.equal(await page.locator('#report .detail').count(),1);
    await loc('saveJournal').click();
    const [journal] = await Promise.all([page.waitForEvent('download'),page.getByText('Download full journal').click()]);
    const saved=fs.readFileSync(await journal.path(),'utf8');
    assert(saved.includes('Synthetic note'));
    await loc('download').click();
    const [shared]=await Promise.all([page.waitForEvent('download'),loc('json').click()]);
    assert(!fs.readFileSync(await shared.path(),'utf8').includes('Synthetic note'));
    await loc('file').setInputFiles({name:'restored.json',mimeType:'application/json',buffer:Buffer.from(saved)});
    await page.getByText('restored.json').waitFor();
    await loc('trips').click();
    assert.match(await loc('report').innerText(),/Lakefront/);
    await loc('report').getByText('Report',{exact:true}).first().click();
    assert.equal(await loc('editor').getByLabel('Poster journal note').inputValue(),'');
    assert.equal(await loc('editor').getByAltText('Photo selected for the poster').count(),0);
    await loc('editor').getByText('Copy saved trip note').click();
    assert.equal(await loc('editor').getByLabel('Poster journal note').inputValue(),'Synthetic note');
    await loc('editor').getByText('Add saved trip photo').click();
    await loc('editor').getByAltText('Photo selected for the poster').waitFor();
    await loc('editor').getByRole('button',{name:'Close'}).click();
    const google={semanticSegments:[{startTime:'2026-12-29T12:00:00Z',timelinePath:[
      {point:'41.88°, -87.63°',time:'2026-12-29T12:00:10Z'},
      {point:'geo:41.88,-87.62',durationMinutesOffsetFromStartTime:'1'}
    ]}]};
    await loc('file').setInputFiles({name:'timeline.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(google))});
    await page.getByText('timeline.json').waitFor();
    assert.equal(await loc('points').innerText(),'2');
    const crypto=require('node:crypto'),header=Buffer.concat([Buffer.from('WAYLOG02'),crypto.randomBytes(28)]);
    const pass='viewer test passphrase';
    const key=crypto.pbkdf2Sync(pass,header.subarray(8,24),600000,32,'sha256');
    const encrypt=crypto.createCipheriv('aes-256-gcm',key,header.subarray(24));
    encrypt.setAAD(header);
    const payload=Buffer.concat([header,encrypt.update(JSON.stringify(sample)),encrypt.final(),encrypt.getAuthTag()]);
    const selectEncrypted=async password=>{
      await loc('file').setInputFiles({name:'day.wlg',mimeType:'application/octet-stream',buffer:payload});
      await loc('localPass').fill(password);await loc('unlock').click();
    };
    await selectEncrypted('wrong password');
    await page.getByText('Could not open this file.',{exact:false}).waitFor();
    assert.equal(await loc('points').innerText(),'2');
    await selectEncrypted(pass);
    await page.getByText('day.wlg').waitFor();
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
    // Opening the unzipped viewer directly must work without a server.
    const local=await browser.newPage({viewport:{width:1440,height:900},timezoneId:'America/Chicago'});
    local.on('pageerror',e=>errors.push(e.message));
    await local.route('https://**/*',route=>{errors.push('Offline request');return route.abort()});
    await local.goto(require('node:url').pathToFileURL('viewer/Waylog.html').href);
    await local.waitForFunction(()=>width>0);
    assert.equal(await local.evaluate(()=>typeof atlasData),'undefined');
    await local.evaluate(()=>setEra('1800'));
    assert.equal(await local.evaluate(()=>era.year),1800);
    await local.evaluate(()=>setEra('off'));
    assert.equal(await local.evaluate(()=>connected(source[0],{...source[1],lat:0})),false);
    assert.equal(await local.evaluate(async()=>(await atlas())(source[0]).city),'Chicago');
    const history=await local.evaluate(()=>{
      const t=1800000000000;
      const rows=Array.from({length:62000},(_,i)=>({sessionId:1,id:i+1,
        timestampMs:t+i*1000,intervalSeconds:1,latitude:41.9+.025*Math.sin(i*.00082),
        longitude:-87.7+.06*Math.cos(i*.00093),breakBefore:i===31000}));
      load({schemaVersion:1,points:rows},'Simulated long history');
      const originalStroke=ctx.stroke;
      let strokes=0;
      ctx.stroke=function(...args){strokes++;return originalStroke.apply(this,args)};
      for(let i=1;i<25;i++) select(i);
      const staticStrokes=strokes;
      ctx.stroke=originalStroke;
      const stats=rangeStats(t+30998000,t+31002000);
      const expected=distanceBetween(source[30998],source[30999])+distanceBetween(source[31000],source[31001]);
      const result={staticStrokes,selected,count:points.length,rows:$('list').children.length,
        connected:points[31000].join,correct:Math.abs(stats.distance-expected)<1e-6,ms:stats.ms};
      $('from').value=dateInput(t+30998000);$('to').value=dateInput(t+31001000);
      filter();
      result.filtered=points.length;
      result.segments=points.map(p=>!!p.join);
      reset();
      result.restored=points[30998].join;
      return result;
    });
    assert(history.rows<100);
    assert.deepEqual({...history,rows:0},{staticStrokes:0,selected:24,count:62000,rows:0,
      connected:false,correct:true,ms:2000,filtered:4,segments:[false,true,false,true],restored:true});
    await local.evaluate(()=>{
      load({schemaVersion:1,points:source.slice(0,205).map(p=>({...p.raw,segmentStart:true}))},'Separate visits');
      changeTab('trips');
    });
    assert.equal(await local.locator('.tripRow').count(),100);
    await local.getByRole('button',{name:'Next',exact:true}).first().click();
    await local.getByRole('button',{name:'Compare',exact:true}).first().click();
    assert.equal(await local.evaluate(()=>comparison[0].a),100);
    await local.getByRole('button',{name:'Next',exact:true}).first().click();
    assert.equal(await local.locator('.tripRow').count(),5);
    assert.deepEqual(errors,[]);
    console.log('Viewer import, history, playback, filters, reports, exports, GitHub, and mobile checks passed');
  } finally {
    server.kill();
    await browser?.close();
  }
}
test().catch(e=>{console.error(e);process.exitCode=1});

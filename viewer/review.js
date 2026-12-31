'use strict';

// All edits belong to the current local file set. Only an explicit journal download persists them.
let workspace=readWorkspace([]), reportMode='overview', comparison=[], calendarMonth=null;
const routeColors=['#244dff','#bf3764','#00865e','#a75900'];
const movement=['Driving','Cycling','Walking','Stationary','Train','Flight','Other'];
function readWorkspace(files){
  const w={names:[],journal:Object.create(null),cuts:[],joins:[]};
  for(const f of files){
    const v=f.waylogJournal;
    if(!v) continue;
    for(const p of v.names||[]) if(typeof p.name==='string'&&Number.isFinite(p.lat)&&Number.isFinite(p.lon)&&p.radius>0&&p.radius<=100000)
      w.names.push({name:p.name,category:String(p.category||''),lat:p.lat,lon:p.lon,radius:p.radius});
    for(const [id,d] of Object.entries(v.journal||{})){
      w.journal[id]={name:String(d.name||''),category:String(d.category||''),note:String(d.note||''),
        mode:movement.includes(d.mode)?d.mode:'',photo:/^data:image\/jpeg;base64,/.test(d.photo)?d.photo:''};
    }
    w.cuts.push(...(v.cuts||[]));w.joins.push(...(v.joins||[]));
  }
  return w;
}
function node(type,label,parent,style=''){
  const el=document.createElement(type);
  el.textContent=label;
  if(style) el.className=style;
  if(parent) parent.append(el);
  return el;
}
function action(parent,label,fn,style=''){
  const b=node('button',label,parent,style);b.onclick=fn;return b;
}
function choice(parent,options,selectedValue,onPick){
  const menu=node('select','',parent);
  for(const [value,label] of options) node('option',label,menu).value=value;
  menu.value=selectedValue;
  menu.onchange=()=>onPick(menu.value);
  return menu;
}
function field(parent,label,value='',type='text'){
  const wrap=node('label',label,parent);
  const input=node('input','',wrap);
  input.type=type;input.value=value;
  return input;
}
function editDialog(title){
  pause();
  const d=$('editor');d.classList.remove('poster-dialog');d.replaceChildren();
  const head=node('div','',d,'dialogTitle');
  node('h2',title,head);
  action(head,'×',()=>d.close(),'close').ariaLabel='Close';
  d.showModal();return d;
}
function pointKey(p){return p.session+'@'+p.t}
function distanceBetween(a,b){
  const k=Math.PI/180;
  const h=Math.sin((a.lat-b.lat)*k/2)**2+Math.cos(a.lat*k)*Math.cos(b.lat*k)*Math.sin((a.lon-b.lon)*k/2)**2;
  return 12742000*Math.asin(Math.sqrt(Math.min(1,h)));
}
function placeAt(p){return workspace.names.find(v=>distanceBetween(p,v)<=v.radius)}
function coords(p){return p.lat.toFixed(4)+', '+p.lon.toFixed(4)}
function locationName(p){return placeAt(p)?.name||coords(p)}
function setPlace(p,suggestion=''){
  const old=placeAt(p),d=editDialog(old?'Edit place':'Save place');
  node('p',coords(old||p)+' · Used for visits, commutes and time totals.',d);
  const name=field(d,'Name',old?.name||suggestion),category=field(d,'Category',old?.category);
  const radius=field(d,'Radius (m)',old?.radius||150,'number');
  const error=node('p','',d,'error');
  action(d,'Save place',()=>{
    if(!name.value.trim()||radius.valueAsNumber<10||radius.valueAsNumber>100000||!Number.isFinite(radius.valueAsNumber)){
      error.textContent='Use a name and a radius between 10 and 100,000 m.';return;
    }
    const patch={name:name.value.trim(),category:category.value,radius:radius.valueAsNumber};
    if(old) Object.assign(old,patch);
    else workspace.names.push({lat:p.lat,lon:p.lon,...patch});
    d.close();changed();
  },'primary');
  if(old) action(d,'Remove place',()=>{workspace.names=workspace.names.filter(v=>v!==old);d.close();changed()});
}
function changed(){
  comparison=[];
  journeys=trips();
  renderReport();paint();
  notice('Changes in memory. Choose Save journal to keep them.');
}
function saveJournal(){
  const all=source.map((p,i)=>({...cleanPoint(p,i),segmentStart:!!p.split,breakBefore:!!p.raw.breakBefore}));
  download(JSON.stringify({schemaVersion:1,waylogJournal:workspace,pointCount:all.length,points:all}),'journal.json');
  notice('Journal saved with all loaded points and edits. Keep this file private.');
}
function applyEdits(rows){
  const cuts=new Set(workspace.cuts), joins=new Set(workspace.joins);
  const out=[];
  for(const row of rows){
    if(!cuts.size){out.push(row);continue}
    let start=row.a,d=0;
    for(let i=row.a+1;i<=row.b;i++){
      d+=points[i].leg;
      if(i<row.b&&cuts.has(pointKey(points[i]))){
        out.push({...row,a:start,b:i,d});start=i;d=0;
      }
    }
    out.push({...row,a:start,d});
  }
  const merged=[];
  for(const j of out){
    const prev=merged.at(-1);
    if(prev&&prev.b===j.a&&joins.has(pointKey(points[j.a]))){
      prev.b=j.b;prev.d+=j.d;prev.stop=false;
    }else merged.push(j);
  }
  for(const j of merged){
    j.key=pointKey(points[j.a]);
    j.ms=points[j.b].t-points[j.a].t;
    const edit=workspace.journal[j.key]||{};
    if(edit.mode){j.mode=edit.mode;j.stop=edit.mode==='Stationary'}
    j.name=edit.name||'';j.category=edit.category||'';
  }
  return merged;
}
function editTrip(j,index){
  const v=workspace.journal[j.key]||{},d=editDialog('Trip journal');
  const name=field(d,'Name',v.name),category=field(d,'Category',v.category);
  const note=node('textarea','',d);
  note.value=v.note||'';note.placeholder='Notes';note.ariaLabel='Notes';
  const mode=choice(d,[['','Automatic activity'],...movement.map(x=>[x,x])],v.mode||'',()=>{});
  mode.ariaLabel='Activity';
  const pic=node('img','',d);pic.alt='Saved trip photo';pic.hidden=!v.photo;
  if(v.photo) pic.src=v.photo;
  const image=field(d,'Photo','','file');image.accept='image/*';
  let photo=v.photo||'';
  action(d,'Remove photo',()=>{pic.hidden=true;photo='';image.value=''});
  const message=node('p','',d);
  const save=action(d,'Save changes',()=>{
    workspace.journal[j.key]={name:name.value,category:category.value,note:note.value,mode:mode.value,photo};
    d.close();changed();
  },'primary');
  image.onchange=async()=>{
    if(!image.files[0]) return;
    save.disabled=true;
    try{
      const bitmap=await createImageBitmap(image.files[0]),c=document.createElement('canvas');
      const ratio=Math.min(1,1024/Math.max(bitmap.width,bitmap.height));
      c.width=Math.round(bitmap.width*ratio);c.height=Math.round(bitmap.height*ratio);
      c.getContext('2d').drawImage(bitmap,0,0,c.width,c.height);bitmap.close();
      photo=c.toDataURL('image/jpeg',.83);pic.src=photo;pic.hidden=false;
    }catch{message.textContent='Unable to open that photo.'}
    finally{save.disabled=false}
  };
  if(j.b-j.a>=2){
    const position=field(d,'Split at',selected>j.a&&selected<j.b?selected:Math.floor((j.a+j.b)/2),'range');
    position.min=j.a+1;position.max=j.b-1;
    position.value=selected>j.a&&selected<j.b?selected:Math.floor((j.a+j.b)/2);
    const split=action(d,'',()=>{
      const k=pointKey(points[+position.value]);
      workspace.cuts.push(k);workspace.joins=workspace.joins.filter(x=>x!==k);
      save.click();
    });
    position.oninput=()=>split.textContent='Split at '+clock.format(points[+position.value].t);
    position.oninput();
  }
  if(journeys[index+1]?.a===j.b) action(d,'Merge with next segment',()=>{
    workspace.joins.push(pointKey(points[j.b]));save.click();
  });
  action(d,'Reset boundaries for this recording',()=>{
    const prefix=points[j.a].session+'@';
    for(const key of ['cuts','joins']) workspace[key]=workspace[key].filter(k=>!String(k).startsWith(prefix));
    d.close();changed();
  });
}
function comparePaint(){
  if(!comparison.length) return;
  for(let i=0;i<comparison.length;i++){
    const j=comparison[i];
    traceRoute(j.a,j.b);
    ctx.strokeStyle=routeColors[i];ctx.lineWidth=9-i*1.8;ctx.stroke();
  }
}
let tripPage=0;
function tripList(parent){
  node('p','Select a trip to focus. Compare up to four routes. Activity is estimated from speed.',parent);
  if(comparison.length) action(parent,'Clear comparison',()=>{comparison=[];renderReport();paint()},'inline');
  // Fragmented imports can have thousands of trips. Keep the controls and
  // closures in the DOM bounded while retaining global edit/compare indices.
  const size=100,last=Math.max(0,Math.ceil(journeys.length/size)-1);
  tripPage=Math.min(tripPage,last);
  function pager(){
    const nav=node('div','',parent,'strip');
    action(nav,'Previous',()=>{tripPage--;renderReport()}).disabled=tripPage===0;
    node('span',(tripPage+1)+' / '+(last+1),nav);
    action(nav,'Next',()=>{tripPage++;renderReport()}).disabled=tripPage===last;
  }
  if(last) pager();
  const end=Math.min(journeys.length,(tripPage+1)*size);
  for(let i=tripPage*size;i<end;i++){
    const j=journeys[i],p=points[j.a],q=points[j.b],panel=node('div','',parent,'tripRow');
    const title=action(panel,'',()=>chooseRange(j.a,j.b),'detail');
    node('b',[j.name||j.mode,j.stop?'':measure(j.d),durationLabel(j.ms)].filter(Boolean).join(' · '),title);
    node('small',date.format(p.t)+' · '+clock.format(p.t)+' – '+clock.format(q.t),title);
    const controls=node('div','',panel,'strip');
    action(controls,'Edit',()=>editTrip(j,i));
    action(controls,'Place',()=>setPlace(p));
    action(controls,'Report',()=>openTripPoster(points.slice(j.a,j.b+1),j));
    const n=comparison.indexOf(j);
    const toggle=action(controls,n<0?'Compare':'Route '+(n+1),()=>{
      if(n<0){if(comparison.length===4) return notice('Select up to four routes.');comparison.push(j)}
      else comparison.splice(n,1);
      const scroll=parent.scrollTop;paint();renderReport();parent.scrollTop=scroll;
    });
    if(n>=0){toggle.style.color=routeColors[n];toggle.style.borderColor=routeColors[n]}
  }
  if(last) pager();
}

let geoIndex;
async function atlas(){
  if(!geoIndex) geoIndex=(async()=>{
    // Load the bundled geographic data only for place searches and milestones.
    if(typeof atlasData==='undefined') await new Promise((resolve,reject)=>{
      const script=document.createElement('script');
      script.src='atlas.js';script.onload=resolve;script.onerror=reject;
      document.head.append(script);
    });
    const compressed=atob(atlasData),bytes=new Uint8Array(compressed.length);
    for(let i=0;i<bytes.length;i++) bytes[i]=compressed.charCodeAt(i);
    const data=await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).json();
    function index(polys){
      const grid=new Map();
      for(const item of polys){
        const outer=item[2];let l=180,r=-180,b=90,t=-90;
        for(let i=0;i<outer.length;i+=2){
          l=Math.min(l,outer[i]);r=Math.max(r,outer[i]);b=Math.min(b,outer[i+1]);t=Math.max(t,outer[i+1]);
        }
        for(let x=Math.floor(l);x<=r;x++) for(let y=Math.floor(b);y<=t;y++){
          const key=x*360+y;
          if(!grid.has(key)) grid.set(key,[]);
          grid.get(key).push(item);
        }
      }
      return p=>{
        const gridKey=Math.floor(p.lon)*360+Math.floor(p.lat);
        return (grid.get(gridKey)||[]).find(poly=>{
          let inside=false;
          for(let n=2;n<poly.length;n++){
            const ring=poly[n];
            for(let i=0,j=ring.length-2;i<ring.length;j=i,i+=2){
              if((ring[i+1]>p.lat)!==(ring[j+1]>p.lat)&&p.lon<(ring[j]-ring[i])*(p.lat-ring[i+1])/(ring[j+1]-ring[i+1])+ring[i]) inside=!inside;
            }
          }
          return inside;
        });
      };
    }
    const region=index(data.areas),county=index(data.counties),cache=new Map();
    const cities=new Map();
    for(const [name,country,lon,lat] of data.cities){
      for(let band=Math.floor(lat-.2);band<=Math.floor(lat+.2);band++){
        if(!cities.has(band)) cities.set(band,[]);
        cities.get(band).push({name,country,lon,lat});
      }
    }
    return p=>{
      const key=Math.round(p.lat*100)+','+Math.round(p.lon*100);
      if(cache.has(key)) return cache.get(key);
      const area=region(p),co=county(p);
      let city='',minimum=20000;
      for(const c of cities.get(Math.floor(p.lat))||[]){
        if(Math.abs(c.lat-p.lat)>.2) continue;
        const d=distanceBetween(p,c);
        if(d<minimum){city=c.name;minimum=d}
      }
      const value={country:area?.[1]||'',state:area?.[0]||'',county:co?co[0]+', '+co[1]:'',city};
      cache.set(key,value);return value;
    };
  })().catch(error=>{geoIndex=null;throw error});
  return geoIndex;
}
async function achievements(parent){
  const result=node('div','',parent);
  result.textContent='Matching locations on this computer…';
  try{
    const reverse=await atlas(),names={country:new Set(),state:new Set(),county:new Set(),city:new Set()};
    const distance=cumulativeMeters.at(-1)||0;
    for(let i=0;i<source.length;i++){
      const p=source[i];
      const location=reverse(p);
      for(const key in names) if(location[key]) names[key].add(location[key]);
    }
    result.replaceChildren();
    node('h3',measure(distance)+' across all files',result);
    node('p','Approximate coverage of all loaded fixes. Cities are mapped centers within 20 km. County coverage is US only.',result);
    for(const [key,label] of [['country','Countries'],['state','States and provinces'],['county','Counties'],['city','Cities nearby']]){
      const list=[...names[key]].sort();
      const d=node('details','',result);d.open=list.length>0&&list.length<8;
      node('summary',label+' · '+list.length,d);
      node('p',list.join(' · ')||'No matches',d);
    }
    node('small','Simplified Natural Earth boundaries and populated places. Border and coastal estimates may vary.',result);
  }catch{result.textContent='Keep atlas.js in the viewer folder and use a recent browser.'}
}
function connected(a,b){
  const gap=b.t-a.t,limit=Math.max(150,gap*.4);
  return !b.split&&b.session===a.session&&gap>=0&&gap<=Math.max(30000,2500*Math.max(a.interval,b.interval))&&
    ((Math.abs(a.lat-b.lat)+Math.abs(a.lon-b.lon))*111200<=limit||distanceBetween(a,b)<=limit);
}
function rangeStats(start,end){
  const a=firstAt(start),b=firstAt(end);
  if(b<=a) return {distance:0,ms:0,n:0};
  return {distance:cumulativeMeters[b-1]-cumulativeMeters[a],
    ms:cumulativeTime[b-1]-cumulativeTime[a],n:b-a};
}
function bounds(t,unit,offset=0){
  const d=new Date(t);d.setHours(0,0,0,0);
  if(unit==='week') d.setDate(d.getDate()-(d.getDay()+6)%7);
  if(unit==='year') d.setMonth(0);
  if(unit==='month'||unit==='year') d.setDate(1);
  function shift(n){
    const v=new Date(d);
    if(unit==='year') v.setFullYear(v.getFullYear()+n);
    else if(unit==='month') v.setMonth(v.getMonth()+n);
    else v.setDate(v.getDate()+n*(unit==='week'?7:1));
    return +v;
  }
  return [shift(offset),shift(offset+1)];
}
function trends(parent){
  const last=points.at(-1).t;
  node('p','Compare periods containing '+date.format(last)+' with the preceding period. Partial periods use available points.',parent);
  for(const unit of ['week','month','year']){
    node('h3',unit[0].toUpperCase()+unit.slice(1)+' comparison',parent);
    const ranges=[bounds(last,unit),bounds(last,unit,-1)];
    const values=ranges.map(span=>rangeStats(...span));
    const max=Math.max(1,...values.map(v=>v.distance));
    values.forEach((v,i)=>{
      const b=action(parent,'',()=>showDates(...ranges[i]));
      node('b',date.format(ranges[i][0]),b);
      node('small',v.n?measure(v.distance)+' · '+durationLabel(v.ms):'No points',b);
      const bar=node('span','',b,'meter');bar.style.width=100*v.distance/max+'%';
      if(i) bar.style.background='#778a9d';
      b.disabled=!v.n;
    });
  }
}
function frequent(){
  const groups=[];
  for(const journey of journeys){
    if(!journey.stop) continue;
    const point=points[journey.a],place=placeAt(point);
    let group=groups.find(g=>place?place===g.place:!g.place&&distanceBetween(g.point,point)<120);
    if(!group){group={point,place,ms:0,visits:[]};groups.push(group)}
    group.ms+=journey.ms;
    group.visits.push(journey);
  }
  return groups.sort((a,b)=>b.ms-a.ms);
}
function allocation(parent){
  const groups=frequent(),totals=new Map();
  node('p','Time during recorded stops, grouped by named places or nearby positions.',parent);
  for(const g of groups){
    const key=g.place?.category||g.place?.name||'Unlabeled';
    totals.set(key,(totals.get(key)||0)+g.ms);
  }
  totals.set('In transit',journeys.filter(j=>!j.stop&&j.mode!=='Stationary').reduce((n,j)=>n+j.ms,0));
  const max=Math.max(...totals.values(),1);
  for(const [label,ms] of totals){
    node('b',label+' · '+durationLabel(ms),parent);
    node('span','',parent,'meter').style.width=100*ms/max+'%';
  }
  node('h3','Places and visits',parent);
  if(!groups.length) node('p','No three-minute stops in this period.',parent);
  for(const g of groups){
    const label=g.place?.name||(g.visits.length>1?'Frequent place':'Stop at '+coords(g.point));
    const row=action(parent,'',()=>setPlace(g.point,label));
    node('b',label,row);node('small',g.visits.length+(g.visits.length===1?' visit · ':' visits · ')+durationLabel(g.ms)+' · Edit place',row);
  }
}
function commutes(){
  const groups=[];
  for(const j of journeys){
    if(j.stop||j.d<100||!j.ms) continue;
    const a=points[j.a],b=points[j.b],mid=points[Math.floor((j.a+j.b)/2)];
    let g=groups.find(g=>distanceBetween(g.a,a)<250&&distanceBetween(g.b,b)<250&&distanceBetween(g.mid,mid)<800);
    if(!g){g={a,b,mid,rows:[],ms:0,times:new Map()};groups.push(g)}
    g.rows.push(j);g.ms+=j.ms;
    const hour=new Date(a.t).getHours(),list=g.times.get(hour)||[];
    list.push(j.ms);g.times.set(hour,list);
  }
  for(const g of groups){
    g.rows.sort((a,b)=>a.ms-b.ms);
    g.mean=g.ms/g.rows.length;
    g.best=[...g.times].map(([hour,list])=>({hour,avg:list.reduce((a,b)=>a+b)/list.length,count:list.length})).sort((a,b)=>a.avg-b.avg)[0];
  }
  return groups.sort((a,b)=>b.rows.length-a.rows.length);
}
function routes(parent){
  node('p','Grouped by direction, nearby endpoints and midpoint. Times reflect past observations and may vary.',parent);
  const groups=commutes();
  if(!groups.length) node('p','Select a longer period with trips of at least 100 m.',parent);
  for(const g of groups){
    const b=action(parent,'',()=>{comparison=g.rows.slice(0,4);paint();renderReport();
      notice(comparison.length===1?'One recorded trip for this route.':'Comparing '+comparison.length+' routes. Blue is fastest.');});
    node('b',locationName(g.a)+' → '+locationName(g.b),b);
    node('small',g.rows.length+(g.rows.length===1?' trip · average ':' trips · average ')+durationLabel(g.mean)+' · fastest '+durationLabel(g.rows[0].ms),b);
    node('small','Best departure '+pad(g.best.hour)+':00 · '+g.best.count+(g.best.count===1?' sample':' samples'),b);
    node('small',g.rows.length===1?'Show route':'Compare fastest routes',b);
  }
  if(comparison.length) action(parent,'Clear comparison',()=>{comparison=[];paint();notice();renderReport()});
}

function showDates(from,to){
  $('from').value=dateInput(from);$('to').value=dateInput(to-1);
  changeTab('timeline');filter();
}
function calendar(parent){
  if(!calendarMonth) calendarMonth=new Date(bounds(source.at(-1).t,'month')[0]);
  const cal=node('div','',parent,'calendar'),bar=node('div','',cal,'strip');
  function shift(delta){calendarMonth.setMonth(calendarMonth.getMonth()+delta);renderReport()}
  action(bar,'‹',()=>shift(-1)).ariaLabel='Previous month';
  node('b',calendarMonth.toLocaleDateString(undefined,{month:'long',year:'numeric'}),bar);
  action(bar,'›',()=>shift(1)).ariaLabel='Next month';
  const days=node('div','',cal,'days');
  for(const day of 'MTWTFSS') node('span',day,days);
  for(let i=0;i<(calendarMonth.getDay()+6)%7;i++) node('span','',days);
  const [start,end]=bounds(+calendarMonth,'month');
  for(let day=1;day<=new Date(end-1).getDate();day++){
    const d=new Date(start);d.setDate(day);
    const span=bounds(+d,'day'),count=firstAt(span[1])-firstAt(span[0]);
    const b=action(days,day,()=>showDates(...span));
    b.disabled=!count;
    b.title=count+' points on '+date.format(d);
  }
}
function searchPanel(parent){
  const box=node('div','',parent,'search');
  const input=node('input','',box);input.placeholder='Ask about your trips';input.ariaLabel='Search history';
  const answer=node('div','',parent,'answer');
  const run=async()=>{
    answer.replaceChildren();
    try{await ask(input.value,answer)}catch{answer.textContent='Unable to search. Check that the viewer folder contains atlas.js.'}
  };
  action(box,'Find',run);
  input.onkeydown=e=>{if(e.key==='Enter') run()};
  node('small','Search loaded history by place, duration, visits or date.',parent);
  for(const q of ['When was I last in Chicago?','How long did I drive last month?','How often did I visit this location?','Which route to work is fastest?'])
    action(parent,q,()=>{input.value=q;run()},'question');
  if(points.length) action(parent,'Save selected point as a place',()=>setPlace(points[selected]||points[0]),'inline');
  calendar(parent);
}
async function ask(input,answer){
  const q=input.trim().toLowerCase().replace(/[?!.]+$/,'');
  if(!q){answer.textContent='Enter a question or choose an example.';return}
  const dateMatch=q.match(/\b(20\d\d)(?:-(\d\d)-(\d\d))?\b/),rel=q.match(/\b(this|last|previous) (week|month|year)\b/);
  let from=-Infinity,to=Infinity;
  if(dateMatch) [from,to]=bounds(new Date(+dateMatch[1],+dateMatch[2]-1||0,+dateMatch[3]||1),dateMatch[3]?'day':'year');
  else if(rel) [from,to]=bounds(Date.now(),rel[2],rel[1]==='this'?0:-1);
  else if(/\b(today|yesterday)\b/.test(q)) [from,to]=bounds(Date.now(),'day',q.includes('yesterday')?-1:0);
  const within=t=>t>=from&&t<to;
  const usable=source.slice(firstAt(from),firstAt(to));
  if(!usable.length){answer.textContent='No loaded points for that period.';return}
  if(/fastest|best route|shortest/.test(q)){
    const dest=q.match(/\bto (.+?)(?: is| was| in |$)/)?.[1];
    const groups=commutes().filter(g=>(!dest||placeAt(g.b)?.name.toLowerCase().includes(dest))&&g.rows.some(j=>within(points[j.a].t)));
    const trips=groups.flatMap(g=>g.rows).filter(j=>within(points[j.a].t)).sort((a,b)=>a.ms-b.ms);
    if(!trips.length){answer.textContent='No matching route in the selected period. Save a destination named Work or reset the dates.';return}
    comparison=trips.slice(0,4);paint();
    const best=trips[0];
    answer.textContent='Fastest of '+trips.length+' selected trips · '+durationLabel(best.ms)+' from '+locationName(points[best.a])+' at '+clock.format(points[best.a].t)+'. Shown in blue.';
    return;
  }
  const mode=/driv|drove|car\b/.test(q)?'Driving':/walk/.test(q)?'Walking':/cycl|bike/.test(q)?'Cycling':'';
  if(mode||/how far|distance|miles|kilometers/.test(q)){
    let ms=0,d=0,start=0;
    // Each uninterrupted segment is classified by average travel speed.
    function tally(end){
      let distance=0;
      for(let i=start+1;i<=end;i++) distance+=distanceBetween(usable[i-1],usable[i]);
      const duration=usable[end].t-usable[start].t;
      const speed=duration?1000*distance/duration:0;
      const detected=workspace.journal[pointKey(usable[start])]?.mode||
        (speed<.5?'Stationary':speed<2.4?'Walking':speed<7.5?'Cycling':'Driving');
      if(!mode||mode===detected){ms+=duration;d+=distance}
    }
    for(let i=1;i<=usable.length;i++) if(i===usable.length||!connected(usable[i-1],usable[i])){tally(i-1);start=i}
    answer.textContent=(mode||'Recorded travel')+' · '+durationLabel(ms)+' · '+measure(d)+' · '+(d/1609.344).toFixed(2)+' mi';
    return;
  }
  const named=workspace.names.find(p=>q.includes(p.name.toLowerCase()));
  const target=named||(/this (location|place)|here\b/.test(q)?points[selected]||points[0]:null);
  const place=q.replace(/\b(last|this|previous) (week|month|year)\b/,'').replace(/\b(in |on )?20\d\d(-\d\d-\d\d)?\b/,'')
    .replace(/^.*\b(?:visited|visit|in|at|to|near)\s+/,'').replace(/\b(today|yesterday)\b/,'').trim();
  if(!target&&!place){answer.textContent=usable.length+' points';return}
  const geo=target?null:await atlas(),hits=[];
  let prior;
  for(const p of usable){
    const match=target?distanceBetween(target,p)<=(target.radius||150):
      Object.values(geo(p)).some(x=>x&&x.toLowerCase().includes(place));
    if(!match){prior=null;continue}
    if(!prior||!connected(prior,p)) hits.push({a:p,b:p});
    else hits.at(-1).b=p;
    prior=p;
  }
  if(!hits.length){answer.textContent='No matching visits. Try a saved place or nearby city.';return}
  const last=hits.at(-1).b;
  node('b',hits.length+(hits.length===1?' visit · ':' visits · ')+durationLabel(hits.reduce((n,h)=>n+h.b.t-h.a.t,0)),answer);
  node('small','Last seen '+date.format(last.t)+' · '+clock.format(last.t),answer);
  for(const h of hits.slice(-5).reverse()) action(answer,date.format(h.a.t)+' · '+clock.format(h.a.t),()=>showDates(h.a.t,h.b.t+1));
}

function insights(parent){
  const select=choice(parent,[['overview','Daily totals'],['trend','Week, month and year'],['places','Time by place'],
    ['routes','Routes and commutes'],['travel','Travel milestones'],['gaps','Recording health']],reportMode,v=>{
      reportMode=v;renderReport();
    });
  select.ariaLabel='Insight type';
  if(reportMode==='overview') return false;
  if(reportMode==='trend') trends(parent);
  if(reportMode==='places') allocation(parent);
  if(reportMode==='routes') routes(parent);
  if(reportMode==='travel') achievements(parent);
  if(reportMode==='gaps'){
    let count=0;
    for(let i=1;i<points.length;i++){
      if(points[i].join) continue;
      const a=points[i-1],b=points[i];
      if(count++<50){
        const label=b.raw.breakBefore?'Route break':a.session!==b.session?'Session change':'GPS gap';
        action(parent,label+' · '+durationLabel(b.t-a.t)+' · '+date.format(a.t)+' '+clock.format(a.t),()=>{
          changeTab('timeline');selectPoint(i);
        });
      }
    }
    node('p',count+' breaks found. Breaks can be intentional, including privacy filtering.',parent);
  }
  return true;
}
function selectPoint(i){select(i)}

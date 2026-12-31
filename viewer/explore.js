// All coordinates and photos remain in memory. Only bundled historical scripts are loaded here.
let fog=false,neon=false,showFirst=false,firstVisits,era=null,yearFrame=0;
let photos=[],view='map',yearChoice,historyRequest=0;
function clearExpedition(){
  stopYear();
  era=firstVisits=yearChoice=null;historyRequest++;
  for(const p of photos) URL.revokeObjectURL(p.url);
  photos=[];
}
function gridId(p){
  const y=Math.floor((p.lat+90)*1000);
  return y*400000+Math.floor((p.lon+180)*1000*Math.cos(((y+.5)/1000-90)*Math.PI/180));
}
function discoveries(){
  if(!firstVisits){
    firstVisits=new Map();
    for(const p of source){
      const key=gridId(p);
      if(!firstVisits.has(key)) firstVisits.set(key,p);
    }
  }
  return firstVisits;
}
function markNew(end){
  const areas=discoveries();
  let prev;
  for(let i=0;i<=end;i++){
    const p=points[i];
    if(p.sx<0||p.sy<0||p.sx>width||p.sy>height||areas.get(gridId(p))!==p) continue;
    if(!prev||Math.hypot(p.sx-prev.sx,p.sy-prev.sy)>10){
      dot(ctx,p,4,'#009668','white');prev=p;
    }
  }
}
function backdrop(end){
  if(!fog){if(era) borders();return}
  // Reveal only the visible prefix, using the same breaks as the route.
  ctx.save();
  ctx.fillStyle=neon?'#110625ed':'#0c233ce0';ctx.fillRect(0,0,width,height);
  ctx.globalCompositeOperation='destination-out';
  traceRoute(0,end);
  ctx.lineCap=ctx.lineJoin='round';
  ctx.strokeStyle=ctx.fillStyle='black';
  for(const r of [65,54,43]){
    ctx.globalAlpha=r===43?1:.33;
    ctx.lineWidth=2*r;ctx.stroke();
  }
  ctx.beginPath();
  for(let i=0;i<=end;i++) if(!points[i].join){
    const p=points[i];ctx.moveTo(p.sx+43,p.sy);ctx.arc(p.sx,p.sy,43,0,Math.PI*2);
  }
  ctx.fill();ctx.restore();
  if(era) borders();
}
function toggle(parent,label,enabled,fn){
  const b=action(parent,label,()=>{enabled=!enabled;fn(enabled);b.setAttribute('aria-pressed',enabled);paint()},'switch');
  b.setAttribute('aria-pressed',enabled);
}
function exploration(parent){
  choice(parent,[['map','Map & exploration'],['history','Historical maps & events'],['year','Year in Review'],['heat','3D time heatmap'],['photos','Photo timeline'],['poster','Trip report & map poster']],view,v=>{
    if(yearFrame) pause();view=v;renderReport();
  }).ariaLabel='Explore features';
  if(!points.length) return node('p','Select a period with recorded points.',parent);
  if(view==='history') return historyPanel(parent);
  if(view==='year') return reports(parent);
  if(view==='photos') return photoTimeline(parent);
  if(view==='poster'){
    node('p','Build a local privacy-masked route poster or PDF from the selected period.',parent);
    return action(parent,'Preview trip report',()=>openTripPoster(points.slice()),'jump');
  }
  if(view==='heat'){
    node('h3','Where you spent time',parent);
    node('p','Rotate the chart and choose a column to jump to its first recorded stop or movement. Gaps are excluded.',parent);
    return action(parent,'Open 3D heatmap',relief,'jump');
  }
  toggle(parent,'Fog of War',fog,on=>fog=on);
  toggle(parent,'First visits',showFirst,on=>showFirst=on);
  toggle(parent,'’80s mode',neon,on=>{neon=on;document.body.classList.toggle('retro',on);document.querySelector('.subtitle').textContent=on?'Waylog ’85':'Desktop viewer'});
  const areas=discoveries(),seen=new Set();
  let newly=0;
  for(const p of points){
    const id=gridId(p);seen.add(id);
    if(areas.get(id)===p) newly++;
  }
  node('h3',seen.size.toLocaleString()+' areas visited',parent);
  node('p',newly.toLocaleString()+' first visits in this selection. Green dots mark the first recorded point in each ~110 m cell across all open files.',parent);
  node('h3','Challenges',parent);
  for(const [goal,name] of [[25,'Scout'],[500,'Trailblazer'],[5000,'Explorer']]){
    node('small',(areas.size>=goal?'✓ ':'')+name+' · '+Math.min(goal,areas.size)+' / '+goal+' areas',parent);
    node('span','',parent,'meter').style.width=Math.min(100,100*areas.size/goal)+'%';
  }
  action(parent,'Travel atlas & milestones',()=>{const d=editDialog('Travel atlas');achievements(d)},'jump');
  node('p','Use the menu above to explore history, view monthly reports, replay a year or match photos.',parent);
}
const eraYears=[1800,1900,1914,1945,1960,2000];
function bundled(name){
  if(window[name]) return Promise.resolve(window[name]);
  return new Promise((resolve,reject)=>{
    const s=document.createElement('script');
    s.src='data/'+name+'.js';s.onerror=reject;s.onload=()=>resolve(window[name]);document.head.append(s);
  });
}
function mercator(lat,lon){
  return [(lon+180)/360,.5-Math.asinh(Math.tan(clamp(lat,-85,85)*Math.PI/180))/(2*Math.PI)];
}
async function setEra(value){
  const request=++historyRequest;
  if(value==='off'){era=null;draw();return renderReport()}
  const year=Number(value);
  if(year&&!eraYears.includes(year)) return;
  const origin=points[selected]||points[0];
  try{
    const [data,events]=await Promise.all([year?bundled('world'+year):[],bundled('historyEvents')]);
    if(request!==historyRequest) return;
    const outline=new Path2D(),labels=[];
    for(const [name,...rings] of data) for(const ring of rings){
      let prev=Infinity,l=1,r=0,t=1,b=0;
      for(let i=0;i<ring.length;i+=2){
        const [x,y]=mercator(ring[i+1],ring[i]);
        if(Math.abs(x-prev)>.5) outline.moveTo(x,y);else outline.lineTo(x,y);
        prev=x;l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
      }
      if(r-l<.5&&r-l>.002) labels.push({name,x:(l+r)/2,y:(t+b)/2,span:Math.min(r-l,(b-t)*3)});
    }
    const pins=events.filter(([y])=>!year||Math.abs(y-year)<=10).map(([y,lat,lon,title])=>{
      const [x,v]=mercator(lat,lon);
      return {name:y+' · '+title,x,y:v,d:distanceBetween(origin,{lat,lon})};
    }).sort((a,b)=>a.d-b.d);
    era={year,pins,outline,labels};
    zoom=Math.min(zoom,3.6);draw();
    if(tab==='expedition'&&view==='history') renderReport();
  }catch{notice('Open the full viewer folder with its data files to use historical maps.')}
}
function historyPanel(parent){
  choice(parent,[['off','Present day'],['0','All events'],...eraYears.map(y=>[y,y+' · World borders'])],era?era.year:'off',setEra).ariaLabel='Historical layer';
  node('p','Approximate borders over the modern map. Zoom out for detail or switch off map tiles for a blank background.',parent);
  node('small','© A. Ourednik & contributors · Historical Basemaps · GPL-3.0. Events include USGS earthquakes and Summer Games. See data/SOURCES.txt.',parent);
  if(!era) return;
  node('h3',era.year?'Events within 10 years':'Selected events',parent);
  node('p','Ordered by distance from the point selected when you opened the layer.',parent);
  if(!era.pins.length) node('small','No events in this era.',parent);
  for(const p of era.pins){
    const b=action(parent,p.name,()=>{pause();era.event=p;centerX=p.x;centerY=p.y;zoom=6;draw()});
    node('small',measure(p.d),b);
  }
}
function borders(){
  const size=256*2**zoom;
  ctx.save();
  ctx.font='bold 12px system-ui';ctx.textAlign='center';ctx.lineJoin='round';
  const top=height/2-centerY*size;
  if(era.year&&zoom<=9){
    ctx.fillStyle='#d59d5f30';ctx.fillRect(0,0,width,height);
    for(let offset=Math.floor(centerX-width/(size*2));offset<=centerX+width/(size*2);offset++){
      const left=width/2+(offset-centerX)*size;
      ctx.save();ctx.translate(left,top);ctx.scale(size,size);
      ctx.lineWidth=3/size;ctx.strokeStyle='#582a0c';ctx.stroke(era.outline);
      ctx.lineWidth=1.5/size;ctx.strokeStyle='#ffce79';ctx.stroke(era.outline);ctx.restore();
      ctx.lineWidth=3;ctx.strokeStyle='#ffe3b5';ctx.fillStyle='#53260d';
      for(const p of era.labels){
        const x=p.x*size+left,y=p.y*size+top;
        if(x<0||x>width||y<0||y>height||p.span*size<ctx.measureText(p.name).width*1.15) continue;
        ctx.strokeText(p.name,x,y);ctx.fillText(p.name,x,y);
      }
    }
  }
  for(const p of era.pins){
    const sx=width/2+(p.x-centerX-Math.round(p.x-centerX))*size,sy=p.y*size+top;
    dot(ctx,{sx,sy},p===era.event?8:3,p===era.event?'#f21461':'#a64515','white');
  }
  const text=era.event?.name||(era.year?era.year+' · A. Ourednik'+(zoom>9?' · Zoom out for borders':''):'Events · USGS & selected history');
  const w=Math.min(ctx.measureText(text).width+26,width-52);
  ctx.fillStyle='#49200e';ctx.fillRect(16,height-152,w,30);
  ctx.fillStyle='#ffedcb';ctx.fillText(text,16+w/2,height-132,w-14);ctx.restore();
}

function yearData(y){
  const start=+new Date(y,0,1),end=+new Date(y+1,0,1);
  const months=Array.from({length:12},(_,i)=>{
    const a=+new Date(y,i,1),b=+new Date(y,i+1,1);
    return {a,b,...rangeStats(a,b)};
  });
  let days=0,record=0,best=start,day;
  for(let i=firstAt(start),stop=firstAt(end);i<stop;){
    day=bounds(source[i].t,'day');
    const stats=rangeStats(...day);
    if(stats.distance>record){record=stats.distance;best=day[0]}
    days++;i+=stats.n;
  }
  return {start,end,months,days,record,best,...rangeStats(start,end)};
}
function reports(parent){
  const years=[];
  for(let i=0;i<source.length;){
    const y=new Date(source[i].t).getFullYear();years.push(y);
    i=firstAt(+new Date(y+1,0,1));
  }
  if(!yearChoice) yearChoice=new Date(points.at(-1).t).getFullYear();
  choice(parent,years.reverse().map(y=>[y,String(y)]),yearChoice,v=>{pause();yearChoice=+v;renderReport()}).ariaLabel='Review year';
  const r=yearData(yearChoice);
  node('strong',measure(r.distance)+' · '+r.days+' active day'+(r.days===1?'':'s'),parent);
  node('p',durationLabel(r.ms)+' recorded across '+r.n.toLocaleString()+' points in the open files. Uses the full calendar year in local time.',parent);
  if(r.record) action(parent,'Longest day · '+date.format(r.best)+' · '+measure(r.record),()=>showDates(...bounds(r.best,'day')));
  const best=r.months.reduce((a,b)=>a.distance>=b.distance?a:b);
  if(best.distance) node('small','Most distance in '+new Date(best.a).toLocaleDateString(undefined,{month:'long'})+' · '+measure(best.distance),parent);
  action(parent,yearFrame?'Stop year replay':'Replay year in 30 seconds',()=>{
    if(yearFrame){pause();return}
    $('from').value=dateInput(r.start);$('to').value=dateInput(r.end-1000);filter();
    if(points.length) playYear();
  },'jump');
  parent.lastElementChild.id='yearStop';parent.lastElementChild.disabled=r.n<2;
  node('small','Replay follows recorded time, skipping gaps. Use the player to stop.',parent);
  action(parent,'Download monthly & annual CSV',()=>{
    const rows=['Period,Distance_m,Recorded_seconds,Points'];
    for(const [key,s] of [[yearChoice,r],...r.months.map((m,i)=>[yearChoice+'-'+pad(i+1),m])])
      rows.push([key,s.distance.toFixed(2),Math.round(s.ms/1000),s.n].join(','));
    download(rows.join('\r\n'),'csv','waylog-review-'+yearChoice);
  },'jump');
  const seen=node('div','',parent);
  for(const month of r.months){
    if(!month.n) continue;
    const b=action(seen,new Date(month.a).toLocaleDateString(undefined,{month:'long'}),()=>showDates(month.a,month.b));
    node('small',measure(month.distance)+' · '+durationLabel(month.ms)+' · '+month.n+' fixes',b);
    node('span','',b,'meter').style.width=(best.distance?100*month.distance/best.distance:0)+'%';
  }
}
function stopYear(){
  if(!yearFrame) return;
  cancelAnimationFrame(yearFrame);yearFrame=0;
  if($('yearStatus')) $('yearStatus').remove();
  if($('yearStop')) $('yearStop').textContent='Replay year in 30 seconds';
  if(points[selected]) $('elapsed').textContent=elapsed(points[selected].elapsed)+' / '+elapsed(points.at(-1).elapsed);
  paint();
}
function playYear(){
  pause();fit();
  const started=performance.now(),last=points.at(-1).elapsed;
  $('play').setAttribute('aria-label','Pause');
  $('playIcon').setAttribute('d','M5 4h5v16H5zM14 4h5v16h-5z');
  const status=node('output','',map);status.id='yearStatus';
  let previous=-1,updated=0;
  function animate(now){
    const t=Math.min(1,(now-started)/30000);
    if(now-updated>=50||t>=1){
      let low=0,high=points.length-1;
      while(low<high){
        const mid=Math.ceil((low+high)/2);
        if(last?points[mid].elapsed<=t*last:mid<=t*(points.length-1)) low=mid;else high=mid-1;
      }
      if(low!==previous){
        previous=selected=low;updated=now;
        const p=points[low];status.textContent=date.format(p.t);
        $('stamp').textContent=clock.format(p.t);$('seek').value=low;
        $('elapsed').textContent=Math.floor(t*100)+'%';
        paint();
      }
    }
    if(t>=1){pause();select(points.length-1);return}
    yearFrame=requestAnimationFrame(animate);
  }
  yearFrame=requestAnimationFrame(animate);
  $('yearStop').textContent='Stop year replay';
}
function relief(){
  const d=editDialog('3D time heatmap');
  const chart=node('canvas','',d,'relief');chart.width=1200;chart.height=760;
  chart.ariaLabel='Time by area. Rotate with the slider or choose a column.';
  const rotate=field(d,'Rotation','32','range');rotate.min=0;rotate.max=360;
  const detail=node('p','',d);
  let minX=Infinity,minY=Infinity,maxX=-Infinity,maxY=-Infinity;
  for(const p of points){
    minX=Math.min(minX,p.x);minY=Math.min(minY,p.y);
    maxX=Math.max(maxX,p.x);maxY=Math.max(maxY,p.y);
  }
  const span=Math.max(maxX-minX,maxY-minY,.00001)/24;
  const cells=new Map();
  let peak=1;
  for(let i=1;i<points.length;i++){
    const p=points[i],dt=p.t-points[i-1].t;
    if(!p.join||dt<=0) continue;
    const x=Math.round((p.x-(maxX+minX)/2)/span),y=Math.round((p.y-(maxY+minY)/2)/span),k=x*100+y;
    if(!cells.has(k)) cells.set(k,{i,x,y,ms:0});
    const cell=cells.get(k);cell.ms+=dt;peak=Math.max(peak,cell.ms);
  }
  if(!cells.size){
    chart.remove();rotate.parentNode.remove();detail.textContent='Choose a period with connected GPS points.';return;
  }
  const layer=chart.getContext('2d');
  const ranked=Array.from(cells.values()).sort((a,b)=>b.ms-a.ms);
  const label=c=>durationLabel(c.ms)+' · '+locationName(points[c.i]);
  detail.textContent='Peak · '+label(ranked[0])+'. Height uses a square root scale. Select a column or a place below.';
  const pick=c=>{d.close();select(c.i)};
  for(const c of ranked.slice(0,5)) action(d,label(c),()=>pick(c));
  let hits=[];
  function render(){
    const turn=+rotate.value*Math.PI/180,s=Math.sin(turn),c=Math.cos(turn);
    const depth=(x,y)=>x*s+y*c;
    function point(x,y,z=0){
      const v=depth(x,y),k=1/(1-v/95);
      return [600+(x*c-y*s)*28*k,473+(v*11-z)*k];
    }
    layer.clearRect(0,0,1200,760);hits=[];
    const poly=(points,fill)=>{
      const path=new Path2D();
      points.forEach(([x,y],i)=>i?path.lineTo(x,y):path.moveTo(x,y));
      if(fill){path.closePath();layer.fillStyle=fill;layer.fill(path)}
      layer.stroke(path);return path;
    };
    layer.strokeStyle='#245067';layer.lineWidth=1.5;
    for(let i=-13;i<=13;i++){
      poly([point(i,-13),point(i,13)]);poly([point(-13,i),point(13,i)]);
    }
    layer.strokeStyle='#0b223a';
    const rows=[...ranked].sort((a,b)=>depth(a.x,a.y)-depth(b.x,b.y));
    for(const cell of rows){
      const {x,y}=cell,t=Math.sqrt(cell.ms/peak),h=12+290*t,light=190-170*t;
      const corners=[[-.46,-.46],[.46,-.46],[.46,.46],[-.46,.46]];
      const base=corners.map(([u,v])=>point(x+u,y+v)),top=corners.map(([u,v])=>point(x+u,y+v,h));
      for(let i=0;i<4;i++){
        const j=(i+1)%4;
        if(depth(...corners[i])+depth(...corners[j])<0) continue;
        hits.push([poly([base[i],base[j],top[j],top[i]],'hsl('+light+' 82% '+(39+13*(i%2))+'%)'),cell]);
      }
      hits.push([poly(top,'hsl('+light+' 94% 75%)'),cell]);
    }
    layer.font='bold 25px system-ui';layer.fillStyle='#c9f3fc';
    layer.fillText(cells.size+' areas  /  peak '+durationLabel(peak),35,48);
  }
  chart.onclick=e=>{
    for(let i=hits.length-1;i>=0;i--){
      const [path,cell]=hits[i];
      if(layer.isPointInPath(path,e.offsetX*1200/chart.clientWidth,e.offsetY*760/chart.clientHeight)) return pick(cell);
    }
  };
  rotate.oninput=render;render();
}
function closestPhoto(t){
  if(!Number.isFinite(t)) return null;
  const i=firstAt(t);
  const p=!i?source[0]:!source[i]||t-source[i-1].t<source[i].t-t?source[i-1]:source[i];
  if(!p||Math.abs(p.t-t)>Math.min(30000,Math.max(5,p.interval)*1000)) return null;
  return p;
}
function photoTimeline(parent){
  node('p','Choose local photos. Times start at file modification time. Correct the time to match the camera. Only nearby measured fixes are linked.',parent);
  const picker=node('input','',parent);picker.type='file';picker.multiple=true;picker.accept='image/jpeg,image/png,image/webp';picker.ariaLabel='Select photos';
  picker.onchange=()=>{
    for(const f of picker.files){
      if(!['image/jpeg','image/png','image/webp'].includes(f.type)) continue;
      photos.push({name:f.name,t:f.lastModified,url:URL.createObjectURL(f)});
    }
    renderReport();
  };
  node('small','Photos stay in memory until removed, another GPS file opens or this page closes. Exports omit them.',parent);
  if(photos.length) action(parent,'Clear photos',()=>{for(const f of photos) URL.revokeObjectURL(f.url);photos=[];renderReport()},'jump');
  photos.sort((a,b)=>a.t-b.t);
  for(const f of photos){
    const p=closestPhoto(f.t);
    const b=action(parent,'',()=>{
      let i=points.indexOf(p);
      if(i<0){reset();i=points.indexOf(p)}
      pause();select(i);
    },'photo');
    b.disabled=!p;
    const img=node('img','',b);img.loading='lazy';img.alt='';img.src=f.url;
    const caption=node('span',f.name,b);
    node('small',p?clock.format(p.t)+' · '+locationName(p):'No nearby GPS time',caption);
    const input=field(parent,'Time',dateInput(f.t),'datetime-local');input.step=1;
    input.onchange=()=>{const t=Date.parse(input.value);if(Number.isFinite(t)){f.t=t;renderReport()}};
  }
}

'use strict';

// Report-only privacy model. Never mutate the loaded history or include raw
// coordinates, absolute timestamps, file names, or zone definitions in output.
function posterModel(rows,endpointRadius,extraZones){
  if(rows.length>100000) throw Error('Select a shorter trip (up to 100,000 points).');
  if(extraZones.some(z=>!Number.isFinite(z.lat)||!Number.isFinite(z.lon)||!Number.isFinite(z.radius)||
      Math.abs(z.lat)>90||Math.abs(z.lon)>180||z.radius<1||z.radius>100000))
    throw Error('Check private circle coordinates and radii.');
  const zones=[...extraZones];
  for(let i=0;i<rows.length;i++){
    if(i===0||!connected(rows[i-1],rows[i])) zones.push({...rows[i],radius:endpointRadius});
    if(i===rows.length-1||!connected(rows[i],rows[i+1])) zones.push({...rows[i],radius:endpointRadius});
    if(zones.length>600) throw Error('Select a shorter trip with fewer recording gaps.');
  }
  const visible=rows.map(p=>!zones.some(z=>distanceBetween(p,z)<=z.radius));
  const paths=[];let distance=0,ms=0,previous;
  for(let i=0;i<rows.length;i++){
    if(!visible[i]) {previous=undefined;continue}
    const p=rows[i];
    const leg=previous?distanceBetween(previous,p):0;
    // Conservative triangle-inequality cut: don't draw a line near a private
    // circle if either endpoint may connect through it. A gap is never bridged.
    const safe=previous&&connected(previous,p)&&!zones.some(z=>
      distanceBetween(previous,z)<=z.radius+leg&&distanceBetween(p,z)<=z.radius+leg);
    if(safe){
      paths.at(-1).push(p);distance+=leg;ms+=p.t-previous.t;
    }else paths.push([p]);
    previous=p;
  }
  return {paths,distance,ms,count:visible.filter(Boolean).length};
}

function posterPDF(jpeg,width,height){
  // One-page letter-size PDF with the preview as a raster image. All byte
  // positions, including the image stream and xref, use byte lengths.
  const enc=new TextEncoder(),parts=[],offsets=[0];let size=0;
  const add=value=>{const b=typeof value==='string'?enc.encode(value):value;parts.push(b);size+=b.length};
  const object=(id,body)=>{offsets[id]=size;add(id+' 0 obj\n'+body+'\nendobj\n')};
  add('%PDF-1.4\n%âãÏÓ\n');
  object(1,'<< /Type /Catalog /Pages 2 0 R >>');
  object(2,'<< /Type /Pages /Count 1 /Kids [3 0 R] >>');
  object(3,'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /XObject << /Im0 4 0 R >> >> /Contents 5 0 R >>');
  offsets[4]=size;
  add('4 0 obj\n<< /Type /XObject /Subtype /Image /Width '+width+' /Height '+height+
      ' /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length '+jpeg.length+' >>\nstream\n');
  add(jpeg);add('\nendstream\nendobj\n');
  const content='q\n612 0 0 792 0 0 cm\n/Im0 Do\nQ\n';
  object(5,'<< /Length '+enc.encode(content).length+' >>\nstream\n'+content+'endstream');
  const xref=size;
  add('xref\n0 6\n0000000000 65535 f \n'+offsets.slice(1).map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+
      'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+xref+'\n%%EOF\n');
  return new Blob(parts,{type:'application/pdf'});
}
const canvasBlob=(canvas,type,quality)=>new Promise((resolve,reject)=>canvas.toBlob(b=>b?resolve(b):reject(Error('Unable to render report.')),type,quality));
function savePoster(blob,name){
  const url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download=name;a.click();
  setTimeout(()=>URL.revokeObjectURL(url),1000);
}
function posterText(ctx,text,x,y,maxWidth,size,color,weight='400'){
  ctx.font=weight+' '+size+'px system-ui,sans-serif';ctx.fillStyle=color;
  ctx.fillText(text,x,y,maxWidth);
}
function posterWrap(ctx,value,x,y,width,maxLines,size,color){
  const words=value.trim().split(/\s+/),lines=[];let line='';
  ctx.font=size+'px system-ui,sans-serif';
  for(const word of words){
    const test=line?line+' '+word:word;
    if(line&&ctx.measureText(test).width>width){lines.push(line);line=word}
    else line=test;
  }
  if(line) lines.push(line);
  if(lines.length>maxLines) lines[maxLines-1]+=' …';
  lines.slice(0,maxLines).forEach((l,i)=>posterText(ctx,l,x,y+i*(size+13),width,size,color));
}
function paintPoster(canvas,model,title,note,images){
  const c=canvas.getContext('2d');canvas.width=1530;canvas.height=1980;
  c.fillStyle='#fbfaf6';c.fillRect(0,0,1530,1980);
  c.fillStyle='#123b39';c.fillRect(0,0,1530,260);
  posterText(c,'W A Y L O G   /   T R I P   J O U R N A L',88,91,1354,27,'#b7ded0','700');
  posterText(c,title||'Trip report',88,183,1354,70,'#ffffff','700');
  const stats=[['VISIBLE DISTANCE',measure(model.distance)],['VISIBLE RECORDED TIME',durationLabel(model.ms)],['VISIBLE FIXES',String(model.count)]];
  stats.forEach(([label,value],i)=>{
    const x=88+i*465;
    posterText(c,label,x,332,420,24,'#53635c','700');
    posterText(c,value,x,400,420,50,'#123b39','700');
  });
  const graph={x:88,y:463,w:1354,h:images.length||note?795:1255};
  c.fillStyle='#eaf0eb';c.fillRect(graph.x,graph.y,graph.w,graph.h);
  c.strokeStyle='#d4ded8';c.lineWidth=2;
  for(let i=graph.x+45;i<graph.x+graph.w;i+=45){c.beginPath();c.moveTo(i,graph.y);c.lineTo(i,graph.y+graph.h);c.stroke()}
  for(let i=graph.y+45;i<graph.y+graph.h;i+=45){c.beginPath();c.moveTo(graph.x,i);c.lineTo(graph.x+graph.w,i);c.stroke()}
  const all=model.paths.flat();
  if(all.length){
    let minX=Infinity,maxX=-Infinity,minY=Infinity,maxY=-Infinity;
    for(const p of all){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minY=Math.min(minY,p.y);maxY=Math.max(maxY,p.y)}
    const scale=Math.min((graph.w-120)/Math.max(1e-9,maxX-minX),(graph.h-120)/Math.max(1e-9,maxY-minY));
    const x=p=>graph.x+graph.w/2+(p.x-(minX+maxX)/2)*scale;
    const y=p=>graph.y+graph.h/2+(p.y-(minY+maxY)/2)*scale;
    c.strokeStyle='#136b59';c.fillStyle='#136b59';c.lineWidth=12;c.lineJoin=c.lineCap='round';
    for(const path of model.paths){
      c.beginPath();c.moveTo(x(path[0]),y(path[0]));
      for(const p of path.slice(1)) c.lineTo(x(p),y(p));
      if(path.length===1){c.arc(x(path[0]),y(path[0]),7,0,Math.PI*2);c.fill()}else c.stroke();
    }
  }else{
    posterText(c,'No route remains after privacy masking.',graph.x+50,graph.y+graph.h/2,graph.w-100,37,'#53635c','600');
  }
  posterText(c,'OFFLINE ROUTE SHAPE  ·  NO STREET MAP OR LOCATION LABELS',88,graph.y+graph.h+48,1354,23,'#53635c','700');
  if(images.length||note){
    let y=graph.y+graph.h+112;
    if(note){posterWrap(c,note,88,y,1354,3,34,'#263b34');y+=160}
    if(images.length){
      const width=(1354-(images.length-1)*22)/images.length,height=Math.min(320,1740-y);
      images.forEach((image,i)=>{
        const x=88+i*(width+22),ratio=Math.min(width/image.width,height/image.height),w=image.width*ratio,h=image.height*ratio;
        c.fillStyle='#e1e8e1';c.fillRect(x,y,width,height);
        c.drawImage(image,x+(width-w)/2,y+(height-h)/2,w,h);
      });
    }
  }
  c.fillStyle='#d3ded7';c.fillRect(88,1835,1354,2);
  posterText(c,'Privacy-masked preview. Nearby route shape or chosen photos may still reveal a location.',88,1890,1354,25,'#53635c');
  posterText(c,'Distance and time count only displayed, connected fixes.',88,1932,1354,25,'#53635c');
}
async function posterPhoto(file){
  const bitmap=await createImageBitmap(file);
  try{
    const c=document.createElement('canvas'),ratio=Math.min(1,1024/Math.max(bitmap.width,bitmap.height));
    c.width=Math.max(1,Math.round(bitmap.width*ratio));c.height=Math.max(1,Math.round(bitmap.height*ratio));
    c.getContext('2d').drawImage(bitmap,0,0,c.width,c.height);
    return c; // pixel data only; no EXIF, filename, capture time, or original file
  }finally{bitmap.close()}
}
function openTripPoster(rows,trip=null){
  if(tilesOn){tilesOn=false;maps();draw()}
  const d=editDialog('Trip report & map poster');d.classList.add('poster-dialog');
  let closed=false;
  const controls=node('section','',d,'poster-controls');
  node('p','Create a local PNG poster or one-page PDF. No map provider is used. The first and last fixes of each recorded segment and all named places are masked by default.',controls);
  node('p','Phone-only Home and privacy zones are not in ordinary files. Use an already-redacted phone export or add circles here. Nearby route shapes and chosen photos can still disclose a location.',controls);
  const title=field(controls,'Title','Trip report');title.maxLength=80;
  const endpoint=choice(controls,[[100,'Hide endpoints · 100 m'],[250,'Hide endpoints · 250 m'],[500,'Hide endpoints · 500 m'],[1000,'Hide endpoints · 1 km']],250,()=>refresh());
  endpoint.ariaLabel='Endpoint masking';
  const details=node('details','',controls);node('summary','Additional private zones',details);
  const zoneLat=field(details,'Latitude','','number');zoneLat.step='any';
  const zoneLon=field(details,'Longitude','','number');zoneLon.step='any';
  const zoneRadius=field(details,'Radius (m)',250,'number');
  const zones=[],zoneList=node('div','',details),status=node('p','',controls,'error');
  const addZone=(lat,lon,radius)=>{
    if(!Number.isFinite(lat)||!Number.isFinite(lon)||!Number.isFinite(radius)||Math.abs(lat)>90||Math.abs(lon)>180||radius<10||radius>100000){
      status.textContent='Use valid coordinates and radius 10–100,000 m.';return;
    }
    if(zones.length>=50){status.textContent='Use at most 50 extra circles.';return}
    const zone={lat,lon,radius};zones.push(zone);
    const row=node('div','',zoneList,'strip');node('small','Private circle '+zones.length,row);
    action(row,'Remove circle',()=>{zones.splice(zones.indexOf(zone),1);row.remove();refresh()});
    zoneLat.value=zoneLon.value='';refresh();
  };
  action(details,'Add private circle',()=>addZone(zoneLat.valueAsNumber,zoneLon.valueAsNumber,zoneRadius.valueAsNumber));
  action(details,'Mask selected map point',()=>{
    const p=points[selected];if(!p){status.textContent='Select a measured point on the map first.';return}
    addZone(p.lat,p.lon,zoneRadius.valueAsNumber);
  });
  const note=node('textarea','',controls);note.ariaLabel='Poster journal note';note.placeholder='Optional journal note (printed in the report)';note.maxLength=240;
  const saved=trip?workspace.journal[trip.key]:null;
  if(saved?.note) action(controls,'Copy saved trip note',()=>{note.value=saved.note.slice(0,240);refresh()});
  const imageField=field(controls,'Add photos','','file');imageField.multiple=true;imageField.accept='image/jpeg,image/png,image/webp';
  const images=[],photoList=node('div','',controls,'poster-photos');
  let loading=false;
  async function addPhoto(file){
    if(images.length>=4) throw Error('Choose up to four photos.');
    const image=await posterPhoto(file);
    if(closed) return;
    images.push(image);
    const row=node('div','',photoList,'strip');
    const thumbnail=node('img','',row);thumbnail.alt='Photo selected for the poster';thumbnail.src=image.toDataURL('image/jpeg',.75);
    action(row,'Remove photo',()=>{images.splice(images.indexOf(image),1);row.remove();refresh()});
  }
  imageField.onchange=async()=>{
    loading=true;refresh();
    try{
      for(const f of [...imageField.files].slice(0,4-images.length)){
        if(!['image/jpeg','image/png','image/webp'].includes(f.type)) continue;
        await addPhoto(f);
      }
    }catch{loading=false;imageField.value='';refresh();status.textContent='Unable to read one of the chosen photos.';return}
    finally{if(loading){loading=false;imageField.value='';refresh()}}
  };
  if(saved?.photo) action(controls,'Add saved trip photo',async()=>{
    loading=true;refresh();
    try{
      // The saved journal already contains a data URI. Decode locally only.
      const base64=saved.photo.split(',')[1],bytes=Uint8Array.from(atob(base64),c=>c.charCodeAt(0));
      await addPhoto(new Blob([bytes],{type:'image/jpeg'}))
    }
    catch{loading=false;refresh();status.textContent='Unable to add that photo.';return}
    finally{if(loading){loading=false;refresh()}}
  });
  node('small','Photos and notes are omitted unless you add them. Image metadata is stripped, but the visible photo contents are not masked.',controls);
  const canvas=node('canvas','',d,'poster-preview');canvas.ariaLabel='Privacy-masked report preview';canvas.id='posterPreview';
  const summary=node('p','',d);
  const label=node('label','',d,'poster-confirm'),confirm=node('input','',label);confirm.type='checkbox';
  confirm.ariaLabel='I reviewed the masked preview';node('span','I reviewed the masked preview and selected photos.',label);
  const png=action(d,'Download PNG poster',async()=>{try{savePoster(await canvasBlob(canvas,'image/png'),'waylog-trip-poster.png')}catch(e){status.textContent=e.message}},'primary');
  const pdf=action(d,'Download PDF report',async()=>{
    try{const jpeg=new Uint8Array(await (await canvasBlob(canvas,'image/jpeg',.92)).arrayBuffer());
      savePoster(posterPDF(jpeg,canvas.width,canvas.height),'waylog-trip-report.pdf');
    }catch(e){status.textContent=e.message}
  },'primary');
  let valid=false;
  function buttons(){png.disabled=pdf.disabled=!valid||!confirm.checked||loading}
  confirm.onchange=buttons;title.oninput=note.oninput=refresh;
  function refresh(){
    if(closed) return;
    confirm.checked=false;valid=false;status.textContent='';
    try{
      const model=posterModel(rows,Number(endpoint.value),[...workspace.names,...zones]);
      paintPoster(canvas,model,title.value,note.value,images);
      summary.textContent=model.count+' visible fixes · '+measure(model.distance)+' of visible connected route. All named and added zones are masked.';
      valid=model.count>0||images.length>0||!!note.value.trim();
    }catch(e){status.textContent=e.message;summary.textContent='Select a shorter trip.';canvas.width=1;canvas.height=1}
    buttons();
  }
  d.addEventListener('close',()=>{
    closed=true;images.length=zones.length=0;canvas.width=canvas.height=1;
    if(d.contains(canvas)){d.replaceChildren();d.classList.remove('poster-dialog')}
  },{once:true});
  refresh();
}

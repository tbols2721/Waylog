'use strict';

// Keep the passphrase separate from GitHub credentials. Only Web Crypto receives it.
async function readDaily(buffer,password){
  const text=new TextDecoder(),bytes=new Uint8Array(buffer);
  if(bytes.byteLength<52||text.decode(bytes.slice(0,8))!=='WAYLOG02') throw Error('Invalid file');
  const material=await crypto.subtle.importKey('raw',new TextEncoder().encode(password),'PBKDF2',false,['deriveKey']);
  const key=await crypto.subtle.deriveKey({name:'PBKDF2',salt:bytes.slice(8,24),iterations:600000,hash:'SHA-256'},
    material,{name:'AES-GCM',length:256},false,['decrypt']);
  const plain=await crypto.subtle.decrypt({name:'AES-GCM',iv:bytes.slice(24,36),additionalData:bytes.slice(0,36)},key,bytes.slice(36));
  return JSON.parse(text.decode(plain));
}

function timelineImport(doc){
  const rows=[];
  const stamp=x=>typeof x==='number'||/^\d+$/.test(x)?Number(x):Date.parse(x);
  function record(loc,t,session){
    if(!loc||!Number.isFinite(t)||t<=0) return;
    if(loc.latLng) loc=loc.latLng;
    let latitude,longitude;
    if(typeof loc==='string'){
      const pair=loc.replace(/^geo:/,'').replaceAll('°','').split(',');
      if(pair.length<2) return;
      latitude=parseFloat(pair[0]);longitude=parseFloat(pair[1]);
    }else{
      latitude=(loc.latitudeE7??loc.latE7)/1e7;
      longitude=(loc.longitudeE7??loc.lngE7)/1e7;
      if(latitude>180) latitude-=429.4967296;
      if(longitude>180) longitude-=429.4967296;
    }
    if(!(Math.abs(latitude)<=90&&Math.abs(longitude)<=180)) return;
    const iso=new Date(t).toISOString();
    rows.push({timestampMs:t,timestampUtc:iso,timestampLocal:iso,latitude,longitude,sessionId:session,
      accuracyMeters:Number.isFinite(loc.accuracy)?loc.accuracy:null,intervalSeconds:60,
      speedMetersPerSecond:Number.isFinite(loc.velocity)?loc.velocity:null});
  }
  const raw=doc.locations||doc.rawSignals||[];
  for(const r of raw){
    const loc=r.position||r;
    record(loc,stamp(loc.timestamp??loc.timestampMs??r.timestamp??r.timestampMs??r.time),1);
  }
  // Prefer timestamped GPS observations over overlapping semantic summaries.
  if(!rows.length){
    const segments=Array.isArray(doc)?doc:doc.semanticSegments||doc.timelineObjects||[];
    for(const raw of segments){
      const seg=raw.activitySegment||raw.placeVisit||raw;
      const start=stamp(seg.startTime??seg.duration?.startTimestamp??seg.duration?.startTimestampMs);
      const end=stamp(seg.endTime??seg.duration?.endTimestamp??seg.duration?.endTimestampMs);
      const place=seg.visit?.topCandidate?.placeLocation??seg.location;
      const activity=seg.activity||seg;
      const n=rows.length;
      for(const p of seg.timelinePath||seg.simplifiedRawPath?.points||[]){
        record(p.point??p,stamp(p.time??p.timestamp??p.timestampMs??(start+Number(p.durationMinutesOffsetFromStartTime)*60000)),start||1);
      }
      if(n===rows.length){
        record(place||activity.start||activity.startLocation,start,start||1);
        record(place||activity.end||activity.endLocation,end,start||1);
      }
    }
  }
  if(!rows.length) throw Error('No dated positions');
  rows.sort((a,b)=>a.timestampMs-b.timestampMs);
  rows.forEach((p,i)=>{p.id=i+1});
  return {schemaVersion:1,pointCount:rows.length,points:rows,google:true};
}

function normalizeFile(file){
  if(file.schemaVersion===1&&Array.isArray(file.points)&&file.pointCount===file.points.length) return file;
  if('schemaVersion' in file) throw Error('Invalid Waylog file');
  return timelineImport(file);
}
function cleanPoint(p,index){
  const r=p.raw;
  return {
    id:Number.isSafeInteger(r.id)?r.id:index+1,sessionId:Number.isSafeInteger(r.sessionId)?r.sessionId:1,
    timestampMs:p.t,timestampUtc:new Date(p.t).toISOString(),
    timestampLocal:typeof r.timestampLocal==='string'&&Date.parse(r.timestampLocal)===p.t?r.timestampLocal:new Date(p.t).toISOString(),
    latitude:p.lat,longitude:p.lon,intervalSeconds:p.interval,
    segmentStart:!p.join,breakBefore:!!r.breakBefore||!!(index&&!p.join),
    ...Object.fromEntries(['accuracyMeters','altitudeMeters','speedMetersPerSecond','bearingDegrees'].map(k=>[k,Number.isFinite(r[k])?r[k]:null]))
  };
}

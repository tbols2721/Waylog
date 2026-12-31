package app.waylog.tracker;

import android.os.Build;
import android.telephony.*;
import org.json.*;
import java.util.*;

/** Allowlisted cell measurements only: no device, subscriber, message or call identifiers. */
final class CellularAndroid {
    static CellularReading.Cell convert(CellInfo info,long now){
        String rat="Other",mcc=null,mnc=null;
        Long id=null;Integer tac=null,pci=null,channel=null,dbm=null,rssi=null,rsrp=null,rsrq=null,sinr=null,csiRsrp=null,csiRsrq=null,csiSinr=null,lteTa=null,nrTa=null;
        List<Integer> bands=null;
        if(info instanceof CellInfoLte lte){
            rat="LTE";CellIdentityLte i=lte.getCellIdentity();CellSignalStrengthLte s=lte.getCellSignalStrength();
            if(Build.VERSION.SDK_INT>=28){mcc=CellularReading.plmn(i.getMccString(),3,3);mnc=CellularReading.plmn(i.getMncString(),2,3);}
            Integer ci=CellularReading.unsigned(i.getCi());id=ci==null?null:ci.longValue();tac=CellularReading.unsigned(i.getTac());pci=CellularReading.unsigned(i.getPci());channel=CellularReading.unsigned(i.getEarfcn());
            if(Build.VERSION.SDK_INT>=30)bands=CellularReading.bands(i.getBands());
            dbm=CellularReading.number(s.getDbm());rsrp=CellularReading.number(s.getRsrp());rsrq=CellularReading.number(s.getRsrq());sinr=CellularReading.number(s.getRssnr());
            if(Build.VERSION.SDK_INT>=29)rssi=CellularReading.number(s.getRssi());
            lteTa=CellularReading.bounded(s.getTimingAdvance(),0,1282);
        }else if(Build.VERSION.SDK_INT>=29&&info instanceof CellInfoNr nr){
            rat="NR";CellIdentityNr i=(CellIdentityNr)nr.getCellIdentity();CellSignalStrengthNr s=(CellSignalStrengthNr)nr.getCellSignalStrength();
            mcc=CellularReading.plmn(i.getMccString(),3,3);mnc=CellularReading.plmn(i.getMncString(),2,3);
            id=CellularReading.identity(i.getNci());tac=CellularReading.unsigned(i.getTac());pci=CellularReading.unsigned(i.getPci());channel=CellularReading.unsigned(i.getNrarfcn());
            if(Build.VERSION.SDK_INT>=30)bands=CellularReading.bands(i.getBands());
            dbm=CellularReading.number(s.getDbm());rsrp=CellularReading.number(s.getSsRsrp());rsrq=CellularReading.number(s.getSsRsrq());sinr=CellularReading.number(s.getSsSinr());
            csiRsrp=CellularReading.number(s.getCsiRsrp());csiRsrq=CellularReading.number(s.getCsiRsrq());csiSinr=CellularReading.number(s.getCsiSinr());
            // Despite the Android method name, the documented return value is a raw
            // 3GPP TS 38.213 T_A index, NOT physical microseconds or distance.
            if(Build.VERSION.SDK_INT>=34)nrTa=CellularReading.bounded(s.getTimingAdvanceMicros(),0,3846);
        }else if(info instanceof CellInfoGsm gsm){rat="GSM";dbm=CellularReading.number(gsm.getCellSignalStrength().getDbm());}
        else if(info instanceof CellInfoWcdma wcdma){rat="WCDMA";dbm=CellularReading.number(wcdma.getCellSignalStrength().getDbm());}
        else if(info instanceof CellInfoCdma cdma){rat="CDMA";dbm=CellularReading.number(cdma.getCellSignalStrength().getDbm());}
        else if(Build.VERSION.SDK_INT>=29&&info instanceof CellInfoTdscdma td){rat="TD-SCDMA";dbm=CellularReading.number(td.getCellSignalStrength().getDbm());}
        long stamp=Build.VERSION.SDK_INT>=30?info.getTimestampMillis():info.getTimeStamp()/1_000_000L;
        Integer connection=Build.VERSION.SDK_INT>=28?CellularReading.bounded(info.getCellConnectionStatus(),0,2):null;
        return new CellularReading.Cell(rat,info.isRegistered(),connection,CellularReading.stamp(stamp,now),mcc,mnc,id,tac,pci,channel,bands,
                dbm,rssi,rsrp,rsrq,sinr,csiRsrp,csiRsrq,csiSinr,lteTa,nrTa);
    }
    static CellularReading.Snapshot snapshot(CellularReading.Source source,long now,List<CellInfo> raw){
        if(raw==null)return new CellularReading.Snapshot(source,now,Collections.emptyList(),0,true);
        ArrayList<CellularReading.Cell> entries=new ArrayList<>();
        int omitted=0;
        // Bound both inspected and retained cell objects. Prioritize known serving
        // cells in the first 128 platform entries without keeping raw objects.
        for(int index=0;index<raw.size();index++){
            if(index>=128){omitted+=raw.size()-index;break;}
            try {if(raw.get(index)!=null)entries.add(convert(raw.get(index),now));else omitted++;}
            catch(RuntimeException unavailable){omitted++;}
        }
        entries.sort(Comparator.comparingInt(CellularReading::priority).thenComparing(CellularReading.Cell::technology)
                .thenComparing(c->c.identity()==null?"":c.identity())
                .thenComparing(c->c.modemElapsedMs()==null?0L:c.modemElapsedMs())
                .thenComparing(c->c.pci()==null?-1:c.pci()).thenComparing(c->c.channel()==null?-1:c.channel()));
        if(entries.size()>CellularReading.MAX_CELLS){omitted+=entries.size()-CellularReading.MAX_CELLS;entries.subList(CellularReading.MAX_CELLS,entries.size()).clear();}
        return new CellularReading.Snapshot(source,now,Collections.unmodifiableList(entries),omitted,false);
    }
    static Object nullable(Object value){return value==null?JSONObject.NULL:value;}
    static JSONObject row(CellularReading.Cell c,long now)throws JSONException {
        return new JSONObject().put("technology",c.technology()).put("registered",c.registered())
                .put("connectionStatus",nullable(c.connectionStatus())).put("classification",c.classification())
                .put("modemElapsedRealtimeMs",nullable(c.modemElapsedMs())).put("ageMs",nullable(c.age(now))).put("freshness",c.freshness(now))
                .put("mcc",nullable(c.mcc())).put("mnc",nullable(c.mnc())).put("cellId",nullable(c.cellId())).put("tac",nullable(c.tac())).put("pci",nullable(c.pci()))
                .put("channel",nullable(c.channel())).put("channelKind",c.technology().equals("LTE")?"EARFCN":c.technology().equals("NR")?"NRARFCN":JSONObject.NULL)
                .put("bands",c.bands()==null?JSONObject.NULL:new JSONArray(c.bands())).put("reportedDbm",nullable(c.reportedDbm()))
                .put("rssiDbm",nullable(c.rssiDbm())).put("rsrpDbm",nullable(c.rsrpDbm())).put("rsrqDb",nullable(c.rsrqDb())).put("sinrDb",nullable(c.sinrDb()))
                .put("signalKind",c.technology().equals("LTE")?"LTE RSRP/RSRQ/RSSNR":c.technology().equals("NR")?"NR SS RSRP/RSRQ/SINR":JSONObject.NULL)
                .put("nrCsiRsrpDbm",nullable(c.csiRsrpDbm())).put("nrCsiRsrqDb",nullable(c.csiRsrqDb())).put("nrCsiSinrDb",nullable(c.csiSinrDb()))
                .put("lteTimingAdvanceRaw",nullable(c.lteTimingAdvanceRaw())).put("nrTimingAdvanceIndexRaw",nullable(c.nrTimingAdvanceIndex()));
    }
    static JSONObject document(CellularReading.Snapshot s,CellularReading.Outcome outcome)throws JSONException {
        JSONArray cells=new JSONArray();for(CellularReading.Cell c:s.cells())cells.put(row(c,s.arrivalElapsedMs()));
        return new JSONObject().put("kind","cellSnapshot").put("source",s.source().name()).put("arrivalElapsedRealtimeMs",s.arrivalElapsedMs())
                .put("unavailable",s.unavailable()).put("omittedCells",s.omitted()).put("observedPrimaryChanged",outcome.primaryChanged())
                .put("observedPrimaryChangesThisSource",outcome.primaryChanges()).put("cells",cells);
    }
}

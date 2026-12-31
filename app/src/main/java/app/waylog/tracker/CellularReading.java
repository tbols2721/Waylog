package app.waylog.tracker;

import java.util.*;

/** Honest reporting of Android modem observations; no location/geometry inference. */
final class CellularReading {
    static final int MAX_CELLS=32;
    static final long FRESH_MS=20_000;
    static final int CONNECTION_NONE=0, CONNECTION_PRIMARY=1, CONNECTION_SECONDARY=2;
    enum Source { CACHE_ALL_RADIOS_UNATTRIBUTED, DEFAULT_SUBSCRIPTION_REFRESH, LEGACY_EXPLICIT_ALL_RADIOS_UNATTRIBUTED }
    record Cell(String technology,boolean registered,Integer connectionStatus,Long modemElapsedMs,
                String mcc,String mnc,Long cellId,Integer tac,Integer pci,Integer channel,List<Integer> bands,
                Integer reportedDbm,Integer rssiDbm,Integer rsrpDbm,Integer rsrqDb,Integer sinrDb,
                Integer csiRsrpDbm,Integer csiRsrqDb,Integer csiSinrDb,Integer lteTimingAdvanceRaw,Integer nrTimingAdvanceIndex) {
        String classification(){
            if(connectionStatus==null)return registered?"registered; serving role unreported":"observed; serving role unreported";
            return switch(connectionStatus){
                case CONNECTION_PRIMARY -> "primary serving reported";
                case CONNECTION_SECONDARY -> "secondary serving reported";
                case CONNECTION_NONE -> registered?"registered; no serving connection reported":"observed non-serving / neighbor";
                default -> registered?"registered; serving role unreported":"observed; serving role unreported";
            };
        }
        Long age(long now){return modemElapsedMs==null||modemElapsedMs<=0||modemElapsedMs>now?null:now-modemElapsedMs;}
        String freshness(long now){Long age=age(now);return age==null?"unknown":age<=FRESH_MS?"fresh":"stale";}
        String identity(){
            return mcc==null||mnc==null||cellId==null?null:technology+":"+mcc+":"+mnc+":"+cellId;
        }
    }
    record Snapshot(Source source,long arrivalElapsedMs,List<Cell> cells,int omitted,boolean unavailable){}
    record Outcome(boolean changed,boolean primaryChanged,int primaryChanges){}
    static Integer number(int value){return value==Integer.MAX_VALUE||value==Integer.MIN_VALUE?null:value;}
    static Integer unsigned(int value){return value<0?null:number(value);}
    static Long identity(long value){return value<0||value==Long.MAX_VALUE?null:value;}
    static Integer bounded(int value,int low,int high){return value>=low&&value<=high?value:null;}
    static String plmn(String value,int min,int max){
        if(value==null||value.length()<min||value.length()>max||!value.matches("[0-9]+"))return null;return value;
    }
    static Long stamp(long ms,long now){return ms<=0||ms==Long.MAX_VALUE||ms>now?null:ms;}
    static List<Integer> bands(int[] values){
        if(values==null||values.length==0)return null;
        ArrayList<Integer> valid=new ArrayList<>();
        for(int v:values){if(valid.size()>=16)break;if(v>0&&v!=Integer.MAX_VALUE&&!valid.contains(v))valid.add(v);}
        return valid.isEmpty()?null:Collections.unmodifiableList(valid);
    }
    static int priority(Cell cell){
        if(cell.connectionStatus!=null&&cell.connectionStatus==CONNECTION_PRIMARY)return 0;
        if(cell.connectionStatus!=null&&cell.connectionStatus==CONNECTION_SECONDARY)return 1;
        return cell.registered?2:3;
    }
    static final class Tracker {
        private final EnumMap<Source,List<Cell>> last=new EnumMap<>(Source.class);
        private final EnumMap<Source,String> previousPrimary=new EnumMap<>(Source.class);
        private final EnumMap<Source,Long> previousTimestamp=new EnumMap<>(Source.class);
        private final EnumMap<Source,Boolean> lastUnavailable=new EnumMap<>(Source.class);
        private final EnumMap<Source,Integer> previousOmitted=new EnumMap<>(Source.class);
        private final EnumMap<Source,Integer> primaryChanges=new EnumMap<>(Source.class);
        Outcome observe(Snapshot snapshot){
            List<Cell> previous=last.put(snapshot.source,snapshot.cells);
            Boolean unavailable=lastUnavailable.put(snapshot.source,snapshot.unavailable);
            Integer omitted=previousOmitted.put(snapshot.source,snapshot.omitted);
            int changes=primaryChanges.getOrDefault(snapshot.source,0);
            boolean newObservation=!Objects.equals(previous,snapshot.cells)||!Objects.equals(unavailable,snapshot.unavailable)||!Objects.equals(omitted,snapshot.omitted);
            // Never count a cached copy, ambiguous primary set or unknown cell as a handover.
            // Separate source histories avoid attributing all-radio cache data to the default SIM.
            Cell primary=null;boolean ambiguous=false;
            for(Cell c:snapshot.cells)if(c.connectionStatus!=null&&c.connectionStatus==CONNECTION_PRIMARY){
                if(primary!=null){ambiguous=true;break;}primary=c;
            }
            if(snapshot.unavailable||snapshot.omitted>0||ambiguous||primary==null||
                    primary.identity()==null||!"fresh".equals(primary.freshness(snapshot.arrivalElapsedMs))){
                previousPrimary.remove(snapshot.source);previousTimestamp.remove(snapshot.source);
                return new Outcome(newObservation,false,changes);
            }
            Long stamp=primary.modemElapsedMs,oldStamp=previousTimestamp.get(snapshot.source);
            if(oldStamp!=null&&stamp<=oldStamp)return new Outcome(newObservation,false,changes);
            previousTimestamp.put(snapshot.source,stamp);
            String key=primary.identity(),old=previousPrimary.put(snapshot.source,key);
            boolean change=old!=null&&!old.equals(key);
            if(change)primaryChanges.put(snapshot.source,++changes);
            return new Outcome(newObservation,change,changes);
        }
    }
}

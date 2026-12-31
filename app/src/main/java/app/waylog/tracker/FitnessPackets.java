package app.waylog.tracker;

/** Bluetooth SIG Heart Rate and Cycling Speed/Cadence measurements, no fabricated first sample. */
final class FitnessPackets {
    static int heart(byte[] p) {
        if(p==null||p.length<2) return -1;
        if((p[0]&4)!=0&&(p[0]&2)==0)return -1; // Supported contact detection reports no contact.
        int flags=u8(p,0),end=(flags&1)==0?2:3;
        if((flags&8)!=0)end+=2;
        if((flags&0xe0)!=0||p.length<end||((flags&16)==0?p.length!=end:p.length-end<2||(p.length-end)%2!=0))return -1;
        int rate=(flags&1)==0?u8(p,1):u16(p,1);
        return rate>=20&&rate<=250?rate:-1;
    }
    static int u8(byte[] p,int at){return p[at]&255;}
    static int u16(byte[] p,int at){return u8(p,at)|(u8(p,at+1)<<8);}
    static long u32(byte[] p,int at){return (long)u16(p,at)|((long)u16(p,at+2)<<16);}
    static final class Cycling {
        private long priorWheel=-1, priorCrank=-1;
        private int wheelTime,crankTime;
        double speed=Double.NaN,cadence=Double.NaN;
        boolean wheelUpdated,crankUpdated;
        boolean accept(byte[] p,double circumferenceMeters) {
            wheelUpdated=crankUpdated=false;
            if(p==null||p.length<1) return false;
            int flags=u8(p,0);
            if((flags&3)==0||(flags&~3)!=0||p.length!=1+((flags&1)!=0?6:0)+((flags&2)!=0?4:0))return false;
            int at=1;
            if((flags&1)!=0) {
                long rev=u32(p,at);int ticks=u16(p,at+4);
                if(priorWheel!=-1) {
                    int dt=(ticks-wheelTime)&65535;
                    long dr=(rev-priorWheel)&0xffffffffL;
                    if(dt>0) {
                        double sample=dr*circumferenceMeters*1024/dt;
                        if(Double.isFinite(sample)&&sample>=0&&sample<=40){speed=sample;wheelUpdated=true;}
                        else speed=Double.NaN;
                    }
                }
                priorWheel=rev;wheelTime=ticks;at+=6;
            }
            if((flags&2)!=0) {
                int rev=u16(p,at),ticks=u16(p,at+2);
                if(priorCrank!=-1) {
                    int dt=(ticks-crankTime)&65535,dr=(int)(rev-priorCrank)&65535;
                    if(dt>0) {
                        double sample=dr*60*1024.0/dt;
                        if(Double.isFinite(sample)&&sample>=0&&sample<=250){cadence=sample;crankUpdated=true;}
                        else cadence=Double.NaN;
                    }
                }
                priorCrank=rev;crankTime=ticks;
            }
            return true;
        }
    }
}

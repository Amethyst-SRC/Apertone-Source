package com.nbrecorder.audio;

import java.util.*;

/** Parses the actual USB descriptor bytes, including UAC2 entity-to-clock links. */
public final class UacDescriptors {
    public static final class RateRange {
        public final int low, high, step;
        public RateRange(int low, int high, int step) {
            this.low = low;
            this.high = high;
            this.step = step;
        }
        boolean contains(int rate) {
            return rate >= low && rate <= high && (step == 0 || (rate - low) % step == 0);
        }
    }

    public static final class Mode {
        public int config, controlInterface = -1, iface, alt, endpoint, packetBytes, interval;
        public int attributes, rawMaxPacket, ticksPerSecond;
        public String key() {
            return config+"/"+controlInterface+"/"+iface+"/"+alt+"/"+endpoint+"/"+version+"/"+terminal+"/"+
                    clockEntity+"/"+channels+"/"+channelConfig+"/"+bits+"/"+subslot;
        }
        public long channelConfig=-1;
        public int version, channels, subslot, bits, terminal, clockEntity;
        public boolean rateControl, pcm;
        public int rateMin, rateMax;
        public final List<Integer> rates = new ArrayList<>();
        public final List<RateRange> ranges = new ArrayList<>();
        public boolean currentRateOnly, cachedClock;
        public int maxTransportRate = Integer.MAX_VALUE;

        public void limitBandwidth(int ticksPerSecond) {
            this.ticksPerSecond=ticksPerSecond;
            if (ticksPerSecond > 0) {
                int frames = packetBytes / (channels * subslot);
                maxTransportRate = frames * ticksPerSecond / (1 << (interval - 1));
            }
        }

        public boolean matches(int bits, int channels, int rate) {
            return (bits == 0 || this.bits == bits) && (channels == 0 || this.channels == channels)
                    && (rate == 0 || accepts(rate));
        }

        public boolean accepts(int rate) {
            if (rate <= 0 || rate > maxTransportRate) return false;
            if (rates.contains(rate) || (rateMin > 0 && rate >= rateMin && rate <= rateMax)) return true;
            for (RateRange range : ranges) if (range.contains(rate)) return true;
            return false;
        }

        /** Discrete rates plus useful choices for continuous or stepped clocks. */
        public SortedSet<Integer> selectableRates() {
            SortedSet<Integer> result = new TreeSet<>();
            for (int rate : rates) if (accepts(rate)) result.add(rate);
            if (rateMin > 0) addBounds(result, new RateRange(rateMin, rateMax, 0));
            for (RateRange range : ranges) addBounds(result, range);
            for (int rate : new int[]{8000,11025,12000,16000,22050,24000,32000,44100,
                    48000,64000,88200,96000,176400,192000}) if (accepts(rate)) result.add(rate);
            return result;
        }

        private void addBounds(Set<Integer> result, RateRange range) {
            int upper = Math.min(range.high, maxTransportRate);
            if (upper < range.low) return;
            result.add(range.low);
            if (range.step > 0) upper -= (upper - range.low) % range.step;
            result.add(upper);
        }
        public String label() { return channels + " ch · " + bits + " bit"; }
    }
    public static final class Entity {
        public int id, kind, controls, source;
        public int[] sources = new int[0];
    }
    public final List<Mode> modes = new ArrayList<>();
    public final Map<Integer, Entity> entities = new HashMap<>();
    private final Map<Integer, Integer> terminalClocks = new HashMap<>();
    private final Map<Integer, Integer> controlsByStream = new HashMap<>();
    public Entity entity(int controlInterface, int id) { return entities.get((controlInterface << 8) | id); }
    private static int u(byte[] b, int i) { return b[i] & 255; }
    private static int le16(byte[] b, int i) { return u(b,i) | u(b,i+1) << 8; }
    private static int le24(byte[] b, int i) { return le16(b,i) | u(b,i+2) << 16; }

    public static UacDescriptors parse(byte[] raw) {
        return parse(raw, -1);
    }

    public static UacDescriptors parse(byte[] raw, int activeConfig) {
        if (raw == null) throw new IllegalArgumentException("设备未提供 USB 描述符");
        UacDescriptors out = new UacDescriptors();
        // UAC1 exposes the channel cluster in the control topology, not AS_GENERAL.
        Map<Integer,Integer> sources=new HashMap<>(),clusters=new HashMap<>(),headers=new HashMap<>();
        Mode current = null;
        int cls = -1, sub = -1, protocol = 0, iface = -1, ac = -1, config = 0, currentEndpoint=0;
        for (int p = 0; p + 2 <= raw.length;) {
            int n = u(raw,p), type = u(raw,p+1);
            if (n < 2 || p+n > raw.length) throw new IllegalArgumentException("USB 描述符损坏：偏移 " + p);
            if (type == 2 && n >= 9) { config = u(raw,p+5); ac = -1; current = null; cls = -1; }
            if (activeConfig >= 0 && config != activeConfig) { p += n; continue; }
            if (type == 11 && n >= 8 && u(raw,p+4) == 1) {
                int first = u(raw,p+2), count = u(raw,p+3);
                for (int i=0;i<count;i++) out.controlsByStream.put((config<<16)|(first+i), first);
            }
            if (type == 4 && n >= 9) {
                iface = u(raw,p+2); cls = u(raw,p+5); sub = u(raw,p+6); protocol = u(raw,p+7);
                current = null; currentEndpoint=0;
                if (cls == 1 && sub == 1) ac = iface;
                if (cls == 1 && sub == 2 && (protocol == 0 || protocol == 0x20)) {
                    current = new Mode(); current.config = config; current.iface = iface;
                    current.alt = u(raw,p+3); current.version = protocol == 0x20 ? 2 : 1;
                    Integer controls = out.controlsByStream.get((config<<16)|iface);
                    current.controlInterface = controls == null ? ac : controls;
                    out.modes.add(current);
                }
            }
            if (type == 0x24 && n >= 3 && cls == 1) {
                int subtype = u(raw,p+2);
                if(sub==1&&subtype==1&&n>=5)headers.put((config<<16)|iface,u(raw,p+4));
                if(sub==1 && protocol==0 && n>=4){
                    int key=(config<<16)|(iface<<8)|u(raw,p+3);
                    if(subtype==1&&n>=8+u(raw,p+7))for(int i=0;i<u(raw,p+7);i++)
                        out.controlsByStream.put((config<<16)|u(raw,p+8+i),iface);
                    if(subtype==2&&n>=12)clusters.put(key,(u(raw,p+7)<<16)|le16(raw,p+8));
                    if(subtype==3&&n>=9)sources.put(key,u(raw,p+7));
                    if(subtype==6&&n>=7)sources.put(key,u(raw,p+4));
                }
                if (sub == 1 && protocol == 0x20 && n >= 4) {
                    int id = u(raw,p+3), key = (config << 16) | (iface << 8) | id;
                    if (subtype == 2 && n >= 17) out.terminalClocks.put(key, u(raw,p+7));
                    if (subtype == 3 && n >= 12) out.terminalClocks.put(key, u(raw,p+8));
                    if (subtype == 0x0a && n >= 8) {
                        Entity e = new Entity(); e.id=id; e.kind=subtype; e.controls=u(raw,p+5); out.entities.put(key&0xffff,e);
                    }
                    if (subtype == 0x0b && n >= 7 && n >= 7+u(raw,p+4)) {
                        Entity e = new Entity(); e.id=id; e.kind=subtype; e.sources=new int[u(raw,p+4)];
                        for (int i=0;i<e.sources.length;i++) e.sources[i]=u(raw,p+5+i);
                        out.entities.put(key&0xffff,e);
                    }
                    if (subtype == 0x0c && n >= 7) {
                        Entity e = new Entity(); e.id=id; e.kind=subtype; e.source=u(raw,p+4); out.entities.put(key&0xffff,e);
                    }
                }
                if (sub == 2 && current != null) {
                    if (subtype == 1 && n >= 7) {
                        current.terminal=u(raw,p+3);
                        if (current.version==1) current.pcm=le16(raw,p+5)==1;
                        else if(n>=16) { current.channels=u(raw,p+10); current.channelConfig=le16(raw,p+11)|((long)le16(raw,p+13)<<16); current.pcm=u(raw,p+5)==1 && (u(raw,p+6)&1)!=0; }
                    }
                    if (subtype == 2 && n>=4 && u(raw,p+3)==1) {
                        if (current.version==1 && n>=8) {
                            current.channels=u(raw,p+4); current.subslot=u(raw,p+5); current.bits=u(raw,p+6);
                            int count=u(raw,p+7);
                            if(count==0 && n>=14) { current.rateMin=le24(raw,p+8); current.rateMax=le24(raw,p+11); }
                            else if(n>=8+count*3) for(int i=0;i<count;i++) current.rates.add(le24(raw,p+8+3*i));
                        } else if(current.version==2 && n>=6) { current.subslot=u(raw,p+4); current.bits=u(raw,p+5); }
                    }
                }
            }
            if (type == 5 && n >= 7 && current != null) {
                int attr=u(raw,p+3), address=u(raw,p+2);
                currentEndpoint=address;
                // Feedback endpoints are not PCM input, even when their direction is IN.
                if((address&0x80)!=0 && (attr&3)==1 && (((attr>>4)&3)==0 || ((attr>>4)&3)==2)) {
                    current.endpoint=address; int packet=le16(raw,p+4);
                    current.attributes=attr; current.rawMaxPacket=packet;
                    current.packetBytes=(packet&0x7ff)*(1+((packet>>11)&3)); current.interval=u(raw,p+6);
                }
            }
            if (type == 0x25 && n>=4 && current!=null && current.version==1 && currentEndpoint!=0 && currentEndpoint==current.endpoint && u(raw,p+2)==1)
                current.rateControl=(u(raw,p+3)&1)!=0;
            p+=n;
        }
        for (Mode m : out.modes) {
            Integer header=headers.get((m.config<<16)|m.controlInterface);
            if(header!=null&&header!=m.version)m.pcm=false;
            if(m.version==1&&m.controlInterface>=0){
                int base=(m.config<<16)|(m.controlInterface<<8),unit=base|m.terminal;
                for(int i=0;i<16 && sources.containsKey(unit);i++)unit=base|sources.get(unit);
                Integer cluster=clusters.get(unit);
                if(cluster!=null && (cluster>>>16)==m.channels)m.channelConfig=cluster&0xffff;
            }
            Integer clock = out.terminalClocks.get((m.config << 16) | (m.controlInterface << 8) | m.terminal);
            m.clockEntity = clock == null ? 0 : clock;
        }
        Set<String> distinct=new HashSet<>();
        Iterator<Mode> modes = out.modes.iterator();
        while (modes.hasNext()) {
            Mode m = modes.next();
            if (        m.alt==0 || m.endpoint==0 || !m.pcm || m.channels<1 || m.channels>8 ||
                m.subslot<2 || m.subslot>4 || m.bits<16 || m.bits>m.subslot*8 || m.packetBytes<=0 || m.interval<1 || m.interval>16 || ((m.rawMaxPacket>>11)&3)==3 || !distinct.add(m.key()+"/"+m.rates+"/"+m.rateMin+"/"+m.rateMax)) modes.remove();
        }
        return out;
    }
}

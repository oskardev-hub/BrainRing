package com.quizbuzzer.kolyademo;

/** Strict codec for the dedicated V2 characteristic. No authority is granted by decoding. */
final class ManagedWire {
    static final int VERSION=2, MODE_OP=0x5a, DISCOVERY_OP=0x5b, MODE_SIZE=38, DISCOVERY_SIZE=19, MIN_MTU=64;
    static final java.util.UUID DISCOVERY_UUID=java.util.UUID.fromString("91510018-19aa-4410-b503-74da6065c010");
    static int crc16(byte[] p,int n){
        int c=0xffff;
        for(int i=0;i<n;i++){c^=(p[i]&255)<<8;for(int b=0;b<8;b++)c=((c<<1)^((c&0x8000)!=0?0x1021:0))&0xffff;}
        return c;
    }
    static long get(byte[] p,int at,int n){long v=0;for(int i=0;i<n;i++)v|=(long)(p[at+i]&255)<<(8*i);return v;}
    static void put(byte[] p,int at,long v,int n){for(int i=0;i<n;i++)p[at+i]=(byte)(v>>>(8*i));}
    static boolean valid(byte[] p,int op,int size){
        return p!=null&&p.length==size&&(p[0]&255)==op&&(p[1]&255)==VERSION&&(p[2]&255)==size-5&&get(p,size-2,2)==crc16(p,size-2);
    }
    static void seal(byte[] p){put(p,p.length-2,crc16(p,p.length-2),2);}
    static final class Discovery {
        final long boot,features;
        Discovery(long boot,long features){this.boot=boot;this.features=features;}
    }
    static Discovery discovery(byte[] p){
        if(!valid(p,DISCOVERY_OP,DISCOVERY_SIZE)||(p[3]&255)!=VERSION||(p[4]&255)!=VERSION)return null;
        long boot=get(p,5,8),features=get(p,13,4);
        return boot==0||features!=0?null:new Discovery(boot,features);
    }
    static final class Mode {
        final int action; final long boot,master,epoch,nextMaster,sequence;
        Mode(int action,long boot,long master,long epoch,long nextMaster,long sequence){
            this.action=action;this.boot=boot;this.master=master;this.epoch=epoch;this.nextMaster=nextMaster;this.sequence=sequence;
        }
        boolean valid(){return action>=1&&action<=4&&boot!=0&&epoch>=0&&epoch<=0xffffffffL&&sequence>0&&sequence<=0xffffffffL&&(master==0||epoch!=0)&&((action==1||action==3)==(nextMaster!=0));}
        byte[] encode(){
            if(!valid())throw new IllegalArgumentException("mode control");
            byte[] p=new byte[MODE_SIZE];p[0]=MODE_OP;p[1]=VERSION;p[2]=MODE_SIZE-5;p[3]=(byte)action;
            put(p,4,boot,8);put(p,12,master,8);put(p,20,epoch,4);put(p,24,nextMaster,8);put(p,32,sequence,4);seal(p);return p;
        }
    }
    static Mode mode(byte[] p){
        if(!valid(p,MODE_OP,MODE_SIZE))return null;
        Mode m=new Mode(p[3]&255,get(p,4,8),get(p,12,8),get(p,20,4),get(p,24,8),get(p,32,4));
        return m.valid()?m:null;
    }
    private ManagedWire(){}
}

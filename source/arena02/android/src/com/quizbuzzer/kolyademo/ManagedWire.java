package com.quizbuzzer.kolyademo;

/** Strict codec for the dedicated V2 characteristic. No authority is granted by decoding. */
final class ManagedWire {
    static final int VERSION=ManagedRegistry.VERSION, MODE_OP=ManagedRegistry.MODE_OP, DISCOVERY_OP=ManagedRegistry.DISCOVERY_OP, MODE_SIZE=ManagedRegistry.MODE_SIZE, DISCOVERY_SIZE=ManagedRegistry.DISCOVERY_SIZE, MIN_MTU=ManagedRegistry.MIN_MTU;
    static final int LEASE_STATUS_OP=ManagedRegistry.LEASE_STATUS_OP, LEASE_STATUS_SIZE=ManagedRegistry.LEASE_STATUS_SIZE;
    static final java.util.UUID DISCOVERY_UUID=ManagedRegistry.DISCOVERY_UUID, LEASE_STATUS_UUID=ManagedRegistry.LEASE_STATUS_UUID;
    static int crc16(byte[] p,int n){
        int c=0xffff;
        for(int i=0;i<n;i++){c^=(p[i]&255)<<8;for(int b=0;b<8;b++)c=((c<<1)^((c&0x8000)!=0?0x1021:0))&0xffff;}
        return c;
    }
    static long get(byte[] p,int at,int n){long v=0;for(int i=0;i<n;i++)v|=(long)(p[at+i]&255)<<(8*i);return v;}
    static void put(byte[] p,int at,long v,int n){for(int i=0;i<n;i++)p[at+i]=(byte)(v>>>(8*i));}
    static boolean valid(byte[] p,int op,int size){
        return p!=null&&p.length==size&&(p[0]&255)==op&&(p[1]&255)==VERSION&&(p[2]&255)==size-ManagedRegistry.OVERHEAD&&get(p,size-2,2)==crc16(p,size-2);
    }
    static void seal(byte[] p){put(p,p.length-2,crc16(p,p.length-2),2);}
    static final class Discovery {
        final long boot,features;
        Discovery(long boot,long features){this.boot=boot;this.features=features;}
    }
    static Discovery discovery(byte[] p){
        if(!valid(p,DISCOVERY_OP,DISCOVERY_SIZE)||(p[ManagedRegistry.DISCOVERY_MIN_VERSION_OFFSET]&255)!=VERSION||(p[ManagedRegistry.DISCOVERY_MAX_VERSION_OFFSET]&255)!=VERSION)return null;
        long boot=get(p,ManagedRegistry.DISCOVERY_BOOT_OFFSET,8),features=get(p,ManagedRegistry.DISCOVERY_FEATURES_OFFSET,4);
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
            byte[] p=new byte[MODE_SIZE];p[0]=MODE_OP;p[1]=VERSION;p[2]=MODE_SIZE-ManagedRegistry.OVERHEAD;p[ManagedRegistry.MODE_ACTION_OFFSET]=(byte)action;
            put(p,ManagedRegistry.MODE_BOOT_OFFSET,boot,8);put(p,ManagedRegistry.MODE_MASTER_OFFSET,master,8);put(p,ManagedRegistry.MODE_EPOCH_OFFSET,epoch,4);put(p,ManagedRegistry.MODE_NEXT_MASTER_OFFSET,nextMaster,8);put(p,ManagedRegistry.MODE_SEQUENCE_OFFSET,sequence,4);seal(p);return p;
        }
    }
    static Mode mode(byte[] p){
        if(!valid(p,MODE_OP,MODE_SIZE))return null;
        Mode m=new Mode(p[ManagedRegistry.MODE_ACTION_OFFSET]&255,get(p,ManagedRegistry.MODE_BOOT_OFFSET,8),get(p,ManagedRegistry.MODE_MASTER_OFFSET,8),get(p,ManagedRegistry.MODE_EPOCH_OFFSET,4),get(p,ManagedRegistry.MODE_NEXT_MASTER_OFFSET,8),get(p,ManagedRegistry.MODE_SEQUENCE_OFFSET,4));
        return m.valid()?m:null;
    }
    static final class LeaseStatus {
        final long boot,master,epoch;
        final int state;
        LeaseStatus(long boot,long master,long epoch,int state){
            this.boot=boot;this.master=master;this.epoch=epoch;this.state=state;
        }
        boolean valid(){
            if(boot==0||epoch<0||epoch>0xffffffffL||(master!=0&&epoch==0))return false;
            switch(state){
                case ManagedRegistry.STATE_AUTONOMOUS:return master==0;
                case ManagedRegistry.STATE_LINK_HOLD:
                case ManagedRegistry.STATE_RUNNING:return master!=0;
                case ManagedRegistry.STATE_STORAGE_FAULT:return master==0&&epoch==0;
                case ManagedRegistry.STATE_COMMIT_PENDING:return true;
                default:return false;
            }
        }
        byte[] encode(){
            if(!valid())throw new IllegalArgumentException("lease status");
            byte[] p=new byte[LEASE_STATUS_SIZE];
            p[0]=(byte)LEASE_STATUS_OP;p[1]=VERSION;p[2]=LEASE_STATUS_SIZE-ManagedRegistry.OVERHEAD;
            put(p,ManagedRegistry.LEASE_STATUS_BOOT_OFFSET,boot,8);
            put(p,ManagedRegistry.LEASE_STATUS_MASTER_OFFSET,master,8);
            put(p,ManagedRegistry.LEASE_STATUS_EPOCH_OFFSET,epoch,4);
            p[ManagedRegistry.LEASE_STATUS_STATE_OFFSET]=(byte)state;seal(p);return p;
        }
    }
    static LeaseStatus leaseStatus(byte[] p){
        if(!valid(p,LEASE_STATUS_OP,LEASE_STATUS_SIZE))return null;
        LeaseStatus s=new LeaseStatus(get(p,ManagedRegistry.LEASE_STATUS_BOOT_OFFSET,8),
            get(p,ManagedRegistry.LEASE_STATUS_MASTER_OFFSET,8),
            get(p,ManagedRegistry.LEASE_STATUS_EPOCH_OFFSET,4),p[ManagedRegistry.LEASE_STATUS_STATE_OFFSET]&255);
        return s.valid()?s:null;
    }
    private ManagedWire(){}
}

package com.quizbuzzer.kolyademo;

import java.util.Arrays;
import java.util.TreeMap;

/** K05 consumer contract. Caller is the single ShowEngine actor.
 * The durable backend must atomically append the exact fact and commit its
 * cursor with scenario state. This class never acknowledges an unsuccessful
 * or ambiguous commit. Production ShowStore adapter is not yet connected.
 */
final class HardwareFactStream {
    static final int WINDOW=64;
    enum Result { SAVED, BUFFERED, DUPLICATE, INVALID, WRONG_SCOPE, CONFLICT, GAP, STORAGE_FAULT }
    interface Store {
        boolean append(long expectedCursor, long sequence, byte[] canonicalFrame);
        /** Read the exact already committed frame; null means cannot verify. */
        byte[] committed(long sequence);
    }
    final long boot,master,epoch;
    private long cursor;
    private boolean fault;
    private final Store store;
    private final TreeMap<Long,byte[]> pending=new TreeMap<>();
    HardwareFactStream(long boot,long master,long epoch,long durableCursor,Store store){
        if(boot==0||master==0||epoch<=0||epoch>0xffffffffL||
                durableCursor<0||durableCursor>0xffffffffL||store==null)throw new IllegalArgumentException("fact scope");
        this.boot=boot;this.master=master;this.epoch=epoch;cursor=durableCursor;this.store=store;
    }
    long cursor(){return cursor;}
    boolean fault(){return fault;}
    private static long get(byte[] p,int offset,int n){return ManagedWire.get(p,offset,n);}
    private static boolean valid(byte[] p){
        if(!ManagedWire.valid(p,ManagedRegistry.HARDWARE_FACT_OP,ManagedRegistry.HARDWARE_FACT_SIZE))return false;
        long round=get(p,ManagedRegistry.HARDWARE_FACT_ROUND_OFFSET,4),
            attempt=get(p,ManagedRegistry.HARDWARE_FACT_ATTEMPT_OFFSET,4),revision=get(p,ManagedRegistry.HARDWARE_FACT_REVISION_OFFSET,4);
        int type=p[ManagedRegistry.HARDWARE_FACT_TYPE_OFFSET]&255,source=p[ManagedRegistry.HARDWARE_FACT_SOURCE_OFFSET]&255,
            actor=p[ManagedRegistry.HARDWARE_FACT_ACTOR_OFFSET]&255,phase=p[ManagedRegistry.HARDWARE_FACT_PHASE_OFFSET]&255;
        return get(p,ManagedRegistry.HARDWARE_FACT_BOOT_OFFSET,8)!=0&&get(p,ManagedRegistry.HARDWARE_FACT_MASTER_OFFSET,8)!=0&&
            get(p,ManagedRegistry.HARDWARE_FACT_EPOCH_OFFSET,4)!=0&&get(p,ManagedRegistry.HARDWARE_FACT_EVENT_SEQ_OFFSET,4)!=0&&
            get(p,ManagedRegistry.HARDWARE_FACT_STATE_REVISION_OFFSET,4)==get(p,ManagedRegistry.HARDWARE_FACT_EVENT_SEQ_OFFSET,4)&&
            ((round!=0&&attempt!=0&&revision!=0)||(round==0&&attempt==0&&revision==0&&(type==ManagedRegistry.FACT_LINK_HOLD||type==ManagedRegistry.FACT_RX_OVERFLOW_CANCEL)))&&
            get(p,ManagedRegistry.HARDWARE_FACT_REMAINING_MS_OFFSET,4)<=600000&&type>=ManagedRegistry.FACT_BUZZ_CAPTURED&&type<=ManagedRegistry.FACT_ACTION_APPLIED&&source<=ManagedRegistry.SOURCE_QUEUED_PROMOTION&&(actor<=31||actor==255)&&
            (phase==0||phase==1||phase==2||phase==3||phase==5||phase==6||phase==8);
    }
    Result accept(byte[] frame){
        if(fault)return Result.STORAGE_FAULT;
        if(!valid(frame))return Result.INVALID;
        if(get(frame,ManagedRegistry.HARDWARE_FACT_BOOT_OFFSET,8)!=boot||
            get(frame,ManagedRegistry.HARDWARE_FACT_MASTER_OFFSET,8)!=master||
            get(frame,ManagedRegistry.HARDWARE_FACT_EPOCH_OFFSET,4)!=epoch)return Result.WRONG_SCOPE;
        long seq=get(frame,ManagedRegistry.HARDWARE_FACT_EVENT_SEQ_OFFSET,4);
        if(seq<=cursor){
            byte[] prior;
            try{prior=store.committed(seq);}catch(RuntimeException e){fault=true;return Result.STORAGE_FAULT;}
            if(!Arrays.equals(prior,frame)){fault=true;return Result.CONFLICT;}
            return Result.DUPLICATE;
        }
        if(seq-cursor>WINDOW)return Result.GAP;
        byte[] prior=pending.get(seq);
        if(prior!=null&&!Arrays.equals(prior,frame)){fault=true;return Result.CONFLICT;}
        pending.put(seq,frame.clone());
        long before=cursor;
        while(cursor<0xffffffffL){
            long next=cursor+1;
            byte[] data=pending.get(next);
            if(data==null)break;
            boolean saved;
            try{saved=store.append(cursor,next,data.clone());}
            catch(RuntimeException e){saved=false;}
            if(!saved){fault=true;return Result.STORAGE_FAULT;}
            pending.remove(next);
            cursor=next;
        }
        return cursor==before?Result.BUFFERED:Result.SAVED;
    }
}

package com.quizbuzzer.kolyademo;

final class RoundWire {
    private RoundWire(){}
    static final int REQUIRED_MTU=ManagedRegistry.ROUND_POLICY_SIZE+3;
    static boolean fits(int mtu){return mtu>=REQUIRED_MTU;}
    static boolean u32(long n){return n>=0&&n<=0xffffffffL;}
    static boolean phase(int p){return p==0||p==1||p==2||p==3||p==5||p==6||p==8;}
    static final class Scope {
        final long boot,master,epoch;
        Scope(long boot,long master,long epoch){
            if(boot==0||master==0||epoch<=0||!u32(epoch))throw new IllegalArgumentException("scope");
            this.boot=boot;this.master=master;this.epoch=epoch;
        }
    }
    static final class Context {
        final long round,attempt,revision,stateRevision;
        final int phase;
        Context(long round,long attempt,long revision,long stateRevision,int phase){
            if(!u32(round)||!u32(attempt)||!u32(revision)||!u32(stateRevision)||!phase(phase)||
                    ((round==0||attempt==0||revision==0)&&(round!=0||attempt!=0||revision!=0)))
                throw new IllegalArgumentException("context");
            this.round=round;this.attempt=attempt;this.revision=revision;this.stateRevision=stateRevision;this.phase=phase;
        }
    }
    static void put(byte[] p,int offset,long value,int n){ManagedWire.put(p,offset,value,n);}
    static long get(byte[] p,int offset,int n){return ManagedWire.get(p,offset,n);}
    private static byte[] command(Scope s,long seq,Context c,int op,int size){
        if(!u32(seq)||seq==0||s==null||c==null)throw new IllegalArgumentException("command");
        byte[] p=new byte[size];p[0]=(byte)op;p[1]=ManagedRegistry.VERSION;p[2]=(byte)(size-ManagedRegistry.OVERHEAD);
        put(p,ManagedRegistry.ROUND_POLICY_BOOT_OFFSET,s.boot,8);
        put(p,ManagedRegistry.ROUND_POLICY_MASTER_OFFSET,s.master,8);
        put(p,ManagedRegistry.ROUND_POLICY_EPOCH_OFFSET,s.epoch,4);
        put(p,ManagedRegistry.ROUND_POLICY_SEQUENCE_OFFSET,seq,4);
        put(p,ManagedRegistry.ROUND_POLICY_ROUND_OFFSET,c.round,4);
        put(p,ManagedRegistry.ROUND_POLICY_ATTEMPT_OFFSET,c.attempt,4);
        put(p,ManagedRegistry.ROUND_POLICY_REVISION_OFFSET,c.revision,4);
        put(p,ManagedRegistry.ROUND_POLICY_STATE_REVISION_OFFSET,c.stateRevision,4);
        p[ManagedRegistry.ROUND_POLICY_PHASE_OFFSET]=(byte)c.phase;
        return p;
    }
    static byte[] policy(Scope scope,long seq,Context expected,long round,long attempt,long revision,long mask,
                         int waitDs,int answerDs,int limit,int mode,int falseStart,int flags){
        if(!u32(round)||!u32(attempt)||!u32(revision)||!u32(mask)||round==0||attempt==0||revision==0||
            waitDs<0||waitDs>6000||answerDs<0||answerDs>6000||limit<0||limit>255||
            mode<0||mode>3||falseStart<0||falseStart>2||flags<0||flags>7)
            throw new IllegalArgumentException("policy");
        byte[] p=command(scope,seq,expected,ManagedRegistry.ROUND_POLICY_OP,ManagedRegistry.ROUND_POLICY_SIZE);
        put(p,ManagedRegistry.ROUND_POLICY_NEXT_ROUND_OFFSET,round,4);
        put(p,ManagedRegistry.ROUND_POLICY_NEXT_ATTEMPT_OFFSET,attempt,4);
        put(p,ManagedRegistry.ROUND_POLICY_NEXT_REVISION_OFFSET,revision,4);
        put(p,ManagedRegistry.ROUND_POLICY_ELIGIBLE_OFFSET,mask,4);
        put(p,ManagedRegistry.ROUND_POLICY_WAIT_DS_OFFSET,waitDs,2);
        put(p,ManagedRegistry.ROUND_POLICY_ANSWER_DS_OFFSET,answerDs,2);
        p[ManagedRegistry.ROUND_POLICY_LIMIT_OFFSET]=(byte)limit;
        p[ManagedRegistry.ROUND_POLICY_MODE_OFFSET]=(byte)mode;
        p[ManagedRegistry.ROUND_POLICY_FALSE_START_OFFSET]=(byte)falseStart;
        p[ManagedRegistry.ROUND_POLICY_FLAGS_OFFSET]=(byte)flags;
        ManagedWire.seal(p);return p;
    }
    static byte[] action(Scope scope,long seq,Context expected,int action,int actor,long arg,long nextAttempt){
        if(action<0||action>11||(actor<0||(actor>31&&actor!=255))||!u32(arg)||!u32(nextAttempt))
            throw new IllegalArgumentException("action");
        byte[] p=command(scope,seq,expected,ManagedRegistry.SHOW_ACTION_OP,ManagedRegistry.SHOW_ACTION_SIZE);
        p[ManagedRegistry.SHOW_ACTION_ACTION_OFFSET]=(byte)action;
        p[ManagedRegistry.SHOW_ACTION_ACTOR_OFFSET]=(byte)actor;
        put(p,ManagedRegistry.SHOW_ACTION_ARG_OFFSET,arg,4);
        put(p,ManagedRegistry.SHOW_ACTION_NEXT_ATTEMPT_OFFSET,nextAttempt,4);
        ManagedWire.seal(p);return p;
    }
    static final class Ack {
        final Context context;
        final long sequence,remainingMs,watermark,effective;
        final int result,operation,timerKind,actor;
        Ack(byte[] p){
            context=new Context(get(p,ManagedRegistry.ROUND_ACK_ROUND_OFFSET,4),get(p,ManagedRegistry.ROUND_ACK_ATTEMPT_OFFSET,4),
                get(p,ManagedRegistry.ROUND_ACK_REVISION_OFFSET,4),get(p,ManagedRegistry.ROUND_ACK_STATE_REVISION_OFFSET,4),p[ManagedRegistry.ROUND_ACK_PHASE_OFFSET]&255);
            sequence=get(p,ManagedRegistry.ROUND_ACK_SEQUENCE_OFFSET,4);
            remainingMs=get(p,ManagedRegistry.ROUND_ACK_REMAINING_MS_OFFSET,4);
            watermark=get(p,ManagedRegistry.ROUND_ACK_WATERMARK_OFFSET,4);
            effective=get(p,ManagedRegistry.ROUND_ACK_EFFECTIVE_OFFSET,4);
            result=p[ManagedRegistry.ROUND_ACK_RESULT_OFFSET]&255;
            operation=p[ManagedRegistry.ROUND_ACK_OPERATION_OFFSET]&255;
            timerKind=p[ManagedRegistry.ROUND_ACK_TIMER_KIND_OFFSET]&255;actor=p[ManagedRegistry.ROUND_ACK_ACTOR_OFFSET]&255;
        }
    }
    /** Receipt is correlated to the original exact pending command. It is not
     * an unsolicited current snapshot, especially after a replay. */
    static Ack receipt(Scope scope,byte[] pending,byte[] frame){
        if(scope==null||pending==null||pending.length==0||!ManagedWire.valid(frame,ManagedRegistry.ROUND_ACK_OP,ManagedRegistry.ROUND_ACK_SIZE))return null;
        int op=pending[0]&255;
        if(op!=ManagedRegistry.ROUND_POLICY_OP&&op!=ManagedRegistry.SHOW_ACTION_OP)return null;
        if(!ManagedWire.valid(pending,op,op==ManagedRegistry.ROUND_POLICY_OP?ManagedRegistry.ROUND_POLICY_SIZE:ManagedRegistry.SHOW_ACTION_SIZE))return null;
        if(get(frame,ManagedRegistry.ROUND_ACK_BOOT_OFFSET,8)!=scope.boot||
            get(frame,ManagedRegistry.ROUND_ACK_MASTER_OFFSET,8)!=scope.master||
            get(frame,ManagedRegistry.ROUND_ACK_EPOCH_OFFSET,4)!=scope.epoch||
            get(pending,ManagedRegistry.ROUND_POLICY_BOOT_OFFSET,8)!=scope.boot||
            get(pending,ManagedRegistry.ROUND_POLICY_MASTER_OFFSET,8)!=scope.master||
            get(pending,ManagedRegistry.ROUND_POLICY_EPOCH_OFFSET,4)!=scope.epoch)return null;
        try{
            Ack a=new Ack(frame);
            if(a.operation!=op||a.sequence==0||a.sequence!=get(pending,ManagedRegistry.ROUND_POLICY_SEQUENCE_OFFSET,4)||
                a.result>ManagedRegistry.RESULT_UNSUPPORTED||a.remainingMs>600000||a.context.stateRevision>a.watermark||
                a.timerKind>ManagedRegistry.TIMER_EXPIRED||(a.actor>31&&a.actor!=255))return null;
            if(a.result==ManagedRegistry.RESULT_APPLIED){
                if(a.context.stateRevision<=get(pending,ManagedRegistry.ROUND_POLICY_STATE_REVISION_OFFSET,4))return null;
                if(op==ManagedRegistry.ROUND_POLICY_OP){
                    if(a.context.round!=get(pending,ManagedRegistry.ROUND_POLICY_NEXT_ROUND_OFFSET,4)||
                       a.context.attempt!=get(pending,ManagedRegistry.ROUND_POLICY_NEXT_ATTEMPT_OFFSET,4)||
                       a.context.revision!=get(pending,ManagedRegistry.ROUND_POLICY_NEXT_REVISION_OFFSET,4))return null;
                }else{
                    if(a.context.round!=get(pending,ManagedRegistry.SHOW_ACTION_ROUND_OFFSET,4)||
                       a.context.revision!=get(pending,ManagedRegistry.SHOW_ACTION_REVISION_OFFSET,4))return null;
                    long attempt=get(pending,(pending[ManagedRegistry.SHOW_ACTION_ACTION_OFFSET]&255)==ManagedRegistry.ACTION_PROMOTE_QUEUE?
                       ManagedRegistry.SHOW_ACTION_NEXT_ATTEMPT_OFFSET:ManagedRegistry.SHOW_ACTION_ATTEMPT_OFFSET,4);
                    if(a.context.attempt!=attempt)return null;
                }
            }
            return a;
        }catch(IllegalArgumentException e){return null;}
    }
}

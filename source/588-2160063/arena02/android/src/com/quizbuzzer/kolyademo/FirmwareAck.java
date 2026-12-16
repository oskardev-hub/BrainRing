package com.quizbuzzer.kolyademo;
/** Reading of the 20-byte acknowledgement of the firmware lane (pure: no Android). */
final class FirmwareAck {
 private FirmwareAck(){}
 static final int FACTORY_RESET=30;
 /** Accepted: the lamp did the operation (or a managed operation reports its own code). */
 static final int OK=0;
 /** Not ours yet (an older ACK, another lane or still busy): read again. */
 static final int WAIT=1;
 /** Matched our nonce and sequence and the lamp refused: the ATT lane itself is healthy. */
 static final int REJECTED=2;
 /** Not an acknowledgement frame at all: the link can not be trusted. */
 static final int MALFORMED=3;
 static int classify(byte[] b,int nonce,int seq,int op){
  if(b==null||b.length!=20||(b[0]&255)!=0xb8||b[1]!=1)return MALFORMED;
  if(word(b,15)!=nonce||b[14]==0||((b[2]&255)|((b[3]&255)<<8))!=seq)return WAIT;
  int error=b[4]&255;
  boolean managed=op==FACTORY_RESET||(op>=16&&op<=27)||(op>=32&&op<=41);
  return error!=0&&error!=11&&!managed?REJECTED:OK;
 }
 static int word(byte[]b,int at){return (b[at]&255)|((b[at+1]&255)<<8)|((b[at+2]&255)<<16)|((b[at+3]&255)<<24);}
}

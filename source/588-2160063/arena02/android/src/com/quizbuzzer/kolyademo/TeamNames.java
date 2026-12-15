package com.quizbuzzer.kolyademo;

import java.nio.*;
import java.nio.charset.*;
import java.util.*;

public final class TeamNames {
  public static final int MAX_CODEPOINTS=40,MAX_BYTES=96;

  public static String decode(byte[] bytes) {
    try {
      String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
      if (s.trim().isEmpty() || s.codePointCount(0, s.length()) > MAX_CODEPOINTS || bytes.length > MAX_BYTES)
        return null;
      for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 32 || s.charAt(i) == 127)
        return null;
      return s;
    } catch (Exception e) {
      return null;
    }
  }

  static byte[] encode(String name) {
    try {
      ByteBuffer encoded=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(name));
      byte[] bytes=new byte[encoded.remaining()];encoded.get(bytes);
      if(decode(bytes)==null)throw new IllegalArgumentException("Invalid team name");
      return bytes;
    } catch(CharacterCodingException|NullPointerException error){throw new IllegalArgumentException("Invalid team name",error);}
  }

  /** Bounded recovery of a stored legacy label without splitting UTF-8 characters. */
  static String prefix(String text,int maxCodepoints) {
    if(text==null)return "";
    int end=0,count=0,bytes=0;
    while(end<text.length()&&count<maxCodepoints){
      int cp=text.codePointAt(end),size=cp<0x80?1:cp<0x800?2:cp<0x10000?3:4;
      if(cp<32||cp==127||cp>=0xd800&&cp<=0xdfff||bytes+size>MAX_BYTES)break;
      bytes+=size;count++;end+=Character.charCount(cp);
    }
    return text.substring(0,end);
  }

  public static List<byte[]> packets(int team, String name) {
    byte[] value = encode(name);
    if (team < 0 || team >= Game.MAX_TEAMS || decode(value) == null)
      throw new IllegalArgumentException("Invalid team name");
    List<byte[]> out = new ArrayList<byte[]>();
    for (int offset = 0; offset < value.length; offset += 12) {
      byte[] p = new byte[20];
      p[0] = 0x4e;
      p[1] = 4;
      p[2] = (byte) team;
      p[3] = (byte) offset;
      p[4] = (byte) value.length;
      System.arraycopy(value, offset, p, 5, Math.min(12, value.length - offset));
      MiniPacket.checksum(p);
      out.add(p);
    }
    return out;
  }
}

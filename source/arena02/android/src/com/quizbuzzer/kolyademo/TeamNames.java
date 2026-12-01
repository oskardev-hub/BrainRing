package com.quizbuzzer.kolyademo;

import java.nio.*;
import java.nio.charset.*;
import java.util.*;

public final class TeamNames {

  public static String decode(byte[] bytes) {
    try {
      String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
      if (s.trim().isEmpty() || s.codePointCount(0, s.length()) > 24 || bytes.length > 96)
        return null;
      for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 32 || s.charAt(i) == 127)
        return null;
      return s;
    } catch (Exception e) {
      return null;
    }
  }

  public static List<byte[]> packets(int team, String name) {
    byte[] value = name.getBytes(StandardCharsets.UTF_8);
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

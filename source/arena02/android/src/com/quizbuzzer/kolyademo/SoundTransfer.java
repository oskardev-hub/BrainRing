package com.quizbuzzer.kolyademo;

import java.util.zip.CRC32;

/**
 * One immutable audio packet in flight, advanced only by its application ACK.
 */
public final class SoundTransfer {

  private final byte[] pcm;

  private final int event;

  private final long crc;

  private int stage, offset;

  public boolean cancel, done;

  public SoundTransfer(int event, byte[] pcm) {
    if (event < 0 || event >= 16 || pcm == null || pcm.length < 1 || pcm.length > 24000)
      throw new IllegalArgumentException("Audio must contain 1–24000 PCM samples");
    this.event = event;
    this.pcm = pcm.clone();
    CRC32 c = new CRC32();
    c.update(this.pcm);
    crc = c.getValue();
  }

  public byte[] packet() {
    if (done)
      return null;
    byte[] p = SoundSettings.packet(cancel ? 4 : stage == 0 ? 1 : offset < pcm.length ? 2 : 3);
    if (cancel)
      return p;
    if (stage == 0) {
      p[3] = (byte) event;
      p[4] = (byte) pcm.length;
      p[5] = (byte) (pcm.length >> 8);
      for (int i = 0; i < 4; i++) p[6 + i] = (byte) (crc >> (8 * i));
    } else if (offset < pcm.length) {
      p[3] = (byte) offset;
      p[4] = (byte) (offset >> 8);
      System.arraycopy(pcm, offset, p, 5, Math.min(12, pcm.length - offset));
    }
    MiniPacket.checksum(p);
    return p;
  }

  public void acknowledged(byte[] p) {
    int command = p[2] & 255;
    if (command == 4) {
      done = true;
      return;
    }
    if (command == 1) {
      stage = 1;
      return;
    }
    if (command == 2) {
      int at = (p[3] & 255) | ((p[4] & 255) << 8);
      if (at != offset)
        throw new IllegalStateException("Audio ACK offset");
      offset += Math.min(12, pcm.length - offset);
      return;
    }
    if (command == 3)
      done = true;
  }

  public int progress() {
    return done ? 100 : Math.min(99, offset * 100 / pcm.length);
  }
}

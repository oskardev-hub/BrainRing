package com.quizbuzzer.kolyademo;

/**
 * Prepare controller PCM: bounded duration, DC removal, peak level and click-free edges.
 */
public final class SoundPcm {

  public static byte[] prepare(byte[] input, int millis) {
    if (input == null || input.length == 0)
      throw new IllegalArgumentException("Empty audio");
    int n = Math.min(input.length, Math.max(100, Math.min(3000, millis)) * 8);
    byte[] data = new byte[n];
    long sum = 0;
    for (int i = 0; i < n; i++) sum += input[i] & 255;
    double mean = (double) sum / n, peak = 0;
    for (int i = 0; i < n; i++) peak = Math.max(peak, Math.abs((input[i] & 255) - mean));
    // Do not amplify near-silence/noise; useful audio receives 2 dB of headroom.
    double gain = peak >= 4 ? 100 / peak : 1;
    int fade = Math.min(80, n / 2);
    for (int i = 0; i < n; i++) {
      double edge = fade == 0 ? 1 : Math.min(1, Math.min((double) i / fade, (double) (n - 1 - i) / fade));
      int value = 128 + (int) Math.round(((input[i] & 255) - mean) * gain * edge);
      data[i] = (byte) Math.max(0, Math.min(255, value));
    }
    return data;
  }

  private SoundPcm() {
  }
}

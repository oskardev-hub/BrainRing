package com.quizbuzzer.kolyademo;

/**
 * Prints the exact BLE host-command frame the Android app sends (MiniPacket.command)
 * for the lamp simulator's end-to-end scenario.
 * Args: kind team phase currentTeam token generation question serial
 * serial is stamped into bytes 17..18 exactly as BleTransactions does before a write.
 * kind: 0 short press (open/correct/next), 1 long press (wrong), 5 finish, 6 skip, 7 undo.
 */
public final class AndroidRemoteFrame {
  public static void main(String[] a) {
    int[] board = new int[19];
    board[0] = Integer.parseInt(a[2]); board[1] = Integer.parseInt(a[3]); board[2] = Integer.parseInt(a[4]);
    board[17] = Integer.parseInt(a[5]); board[18] = Integer.parseInt(a[6]);
    byte[] f = MiniPacket.command(Integer.parseInt(a[0]), Integer.parseInt(a[1]), board, true);
    int serial = Integer.parseInt(a[7]) & 65535;
    f[17] = (byte) serial; f[18] = (byte) (serial >> 8);
    MiniPacket.checksum(f);
    StringBuilder s = new StringBuilder();
    for (byte b : f) s.append(String.format("%02x", b & 255));
    System.out.println(s);
  }
}

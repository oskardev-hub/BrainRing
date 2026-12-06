package com.quizbuzzer.kolyademo;

public final class ScopedBlePacketTest {
  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    require(args.length == 1 && args[0].length() == 40, "firmware snapshot");
    byte[] bytes = new byte[20];
    for (int i = 0; i < bytes.length; ++i)
      bytes[i] = (byte) Integer.parseInt(args[0].substring(i * 2, i * 2 + 2), 16);
    int[] board = MiniPacket.snapshot(bytes, true);
    require(board != null && board.length == 19 && MiniPacket.snapshot(bytes, false) == null, "negotiated format");
    require(board[0] == 3 && board[1] == 2 && board[2] == 65 && board[3] == 10, "phase and actor");
    require(board[4] == 4700 && board[5] == 90 && board[6] == 2048 && board[7] == 1 && board[8] == 63, "timer and layout");
    require(board[9] == 3 && board[10] == 0 && board[11] == 255 && board[12] == 255, "queue");
    require(board[16] == 9 && board[17] == 0xa7654321 && board[18] == 321, "attempt, revision and question");
    byte[] knownLegacy = new byte[] {0x54, 4, 3, 2, 65, 15, 10, 47, 0, 90, 0, 8, 1, 63, 3, 0, -1, -1, (byte)0x92, 0};
    int[] legacy = MiniPacket.snapshot(knownLegacy, false);
    require(legacy != null && legacy.length == 17 && MiniPacket.snapshot(knownLegacy, true) == null, "legacy fallback");
    require(MiniPacket.command(0, 0, legacy, true) == null, "negotiated command requires scoped state");
    require(MiniPacket.command(0, 0, legacy, false)[13] == 0, "legacy command");
    require(MiniPacket.command(4, 1, null, true)[13] == 0, "control flag is not a verdict");

    byte[] command = MiniPacket.command(0, 0, board, true);
    command[17] = 42;
    MiniPacket.checksum(command);
    for (byte value : command) System.out.printf("%02x", value & 255);
    System.out.println();
  }
}

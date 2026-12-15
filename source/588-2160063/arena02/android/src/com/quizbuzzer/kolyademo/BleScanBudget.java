package com.quizbuzzer.kolyademo;

import java.util.ArrayDeque;

/**
 * Conservative local rate limit; a platform throttle extends the cooldown.
 */
public final class BleScanBudget {

  private final ArrayDeque<Long> starts = new ArrayDeque<Long>();

  private long blockedUntil;

  public long delay(long now) {
    while (!starts.isEmpty() && now - starts.peekFirst() >= 30000) starts.removeFirst();
    long wait = Math.max(0, blockedUntil - now);
    if (starts.size() >= 4)
      wait = Math.max(wait, 30000 - (now - starts.peekFirst()));
    return wait;
  }

  public void started(long now) {
    starts.addLast(now);
  }

  public void throttled(long now) {
    blockedUntil = now + 30000;
  }
}

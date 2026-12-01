package com.quizbuzzer.kolyademo;

import java.util.UUID;

/**
 * Matches completion to the single outstanding read; notifications never advance it.
 */
public final class BleReadGate {

  private UUID expected;

  public void begin(UUID id) {
    if (expected != null)
      throw new IllegalStateException("Read already pending");
    expected = id;
  }

  public boolean complete(UUID id) {
    if (expected == null || !expected.equals(id))
      return false;
    expected = null;
    return true;
  }

  boolean pending(){return expected!=null;}

  public void cancel() {
    expected = null;
  }
}

package com.quizbuzzer.kolyademo;

import org.junit.Test;

/** Opt in explicitly; the owner's materials are not distributed with the tests. */
public class LiveOwnerJourneyTest extends LiveLampBridgeTest {
  @Test public void originalAndTournamentFromOwnerMaterials() throws Exception {
    misha("MISHA1"); misha("MISHA2");
  }
}

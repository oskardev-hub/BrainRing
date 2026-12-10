package com.quizbuzzer.kolyademo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Base64;

/** Immutable historical public artifacts, never a generated test signing key. */
final class PublicUpdateFixtures {
  static final String SIGNED_SHA256 = "afd2338d88d24858b2a3044ced40f95ba0b7e44a5df8c41f68aa0ed68fe45fd6";
  private PublicUpdateFixtures() {}

  static byte[] signedPackage() throws Exception {
    String value = System.getProperty("br.signed.fixture", System.getenv("BR_SIGNED_FIXTURE"));
    if (value == null || value.trim().isEmpty())
      throw new java.io.IOException("Set BR_SIGNED_FIXTURE to the exact historical BrainRing_2160037_SIGNED_ARCHIVE.brota; see android/test-fixtures/README.md");
    byte[] bytes = Files.readAllBytes(Paths.get(value));
    requireHash(bytes, SIGNED_SHA256);
    return bytes;
  }

  static byte[] transitionCertificate() throws Exception {
    String override = System.getProperty("br.public.cert", System.getenv("BR_PUBLIC_CERT"));
    byte[] bytes;
    if (override != null && !override.trim().isEmpty()) bytes = Files.readAllBytes(Paths.get(override));
    else {
      Path file = Paths.get("test-fixtures", "brainring-transition-public.der.b64");
      bytes = Base64.getMimeDecoder().decode(new String(Files.readAllBytes(file), StandardCharsets.US_ASCII));
    }
    requireHash(bytes, LegacyBrainRing.TRANSITION_CERT);
    return bytes;
  }

  private static void requireHash(byte[] value, String expected) throws Exception {
    String actual = AppInstaller.hex(MessageDigest.getInstance("SHA-256").digest(value));
    if (!expected.equals(actual)) throw new java.io.IOException("Historical public fixture SHA256 differs: " + actual);
  }
}

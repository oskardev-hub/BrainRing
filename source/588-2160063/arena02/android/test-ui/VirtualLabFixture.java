package com.quizbuzzer.kolyademo;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** External native integration fixtures; never replaced with an Android model. */
final class VirtualLabFixture {
  static String executable(String name) throws IOException {
    String configured=System.getenv("BR_VIRTUAL_LAB");
    Path root=configured==null||configured.isEmpty()
        ?Path.of(System.getProperty("user.home"),"work","brainring-virtual-lab-20261128")
        :Path.of(configured);
    Path path=root.resolve("tests").resolve(name);
    if(!Files.isRegularFile(path)||!Files.isExecutable(path))
      throw new IOException("Missing native integration fixture: "+path+
          ". Set BR_VIRTUAL_LAB to the built native lab root containing tests/lamp_bridge and tests/sender. This integration test has not run.");
    return path.toString();
  }

  static void stop(Process process,PrintWriter input) throws InterruptedException {
    if(process==null)return;
    if(input!=null)input.println("QUIT");
    if(!process.waitFor(3,TimeUnit.SECONDS))process.destroyForcibly();
  }
}

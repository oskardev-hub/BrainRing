package com.quizbuzzer.kolyademo;
/** Main-thread capability for asynchronous work. Retiring a job invalidates all its callbacks. */
final class OperationEpoch {
 private long generation;
 long renew(){return ++generation;}
 long capture(){return generation;}
 boolean current(long ticket){return ticket==generation;}
}

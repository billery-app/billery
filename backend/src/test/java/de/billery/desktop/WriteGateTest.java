package de.billery.desktop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Choosing a restore waits for the writes already under way. */
class WriteGateTest {

  @Test
  void waitsUntilTheWritesInProgressHaveFinished() throws Exception {
    WriteGate gate = new WriteGate();
    assertTrue(gate.awaitIdle(Duration.ZERO), "nothing in progress");

    gate.enter();
    assertFalse(gate.awaitIdle(Duration.ofMillis(50)), "a write is still running");

    java.util.concurrent.atomic.AtomicBoolean idle =
        new java.util.concurrent.atomic.AtomicBoolean();
    Thread waiter =
        new Thread(
            () -> {
              try {
                idle.set(gate.awaitIdle(Duration.ofSeconds(5)));
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
    waiter.start();
    de.billery.TestThreads.awaitBlocked(waiter);
    assertTrue(waiter.isAlive(), "waits while the write runs");
    gate.leave();
    waiter.join(5000);
    assertTrue(idle.get(), "returns once the write has left");
  }

  @Test
  void aBackupPausesNewWritesAndWaitsForThoseUnderWay() throws Exception {
    WriteGate gate = new WriteGate();
    gate.enter(); // a write under way
    assertFalse(gate.beginExclusive(Duration.ofMillis(50)), "waits for it, then gives up");
    gate.leave();

    assertTrue(gate.beginExclusive(Duration.ofSeconds(1)));
    boolean[] entered = {false};
    Thread write =
        new Thread(
            () -> {
              try {
                gate.enter(); // paused while the backup copies
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
              }
              entered[0] = true;
              gate.leave();
            });
    write.start();
    de.billery.TestThreads.awaitBlocked(write);
    assertFalse(entered[0], "a new write waits for the backup");
    gate.endExclusive();
    write.join(5000);
    assertTrue(entered[0], "and continues afterwards");
  }
}

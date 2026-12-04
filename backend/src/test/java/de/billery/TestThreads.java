package de.billery;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

/**
 * Waits for another thread to block instead of sleeping a fixed time and hoping it got there: a
 * test that checks "this still waits" asks the thread's state, so it is neither slow nor flaky.
 */
public final class TestThreads {

  private TestThreads() {}

  /**
   * Returns once the thread waits (for a monitor, a condition or a timed wait), at most 5 s.
   *
   * @param thread the started thread
   * @throws AssertionError if it does not block in time
   */
  public static void awaitBlocked(Thread thread) {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (true) {
      Thread.State state = thread.getState();
      if (state == Thread.State.WAITING
          || state == Thread.State.TIMED_WAITING
          || state == Thread.State.BLOCKED) {
        return;
      }
      if (System.nanoTime() > deadline) {
        throw new AssertionError(thread.getName() + " did not block, state " + state);
      }
      LockSupport.parkNanos(Duration.ofMillis(1).toNanos());
    }
  }
}

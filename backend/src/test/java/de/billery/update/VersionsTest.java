package de.billery.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link Versions}: the project's release versions and their order. */
class VersionsTest {

  @Test
  void ordersByMajorMinorPatchAsNumbers() {
    assertTrue(Versions.newer("0.4.0", "0.3.9"));
    assertTrue(Versions.newer("0.10.0", "0.9.0"), "10 after 9, not as text");
    assertTrue(Versions.newer("1.0.0", "0.99.99"));
    assertFalse(Versions.newer("0.3.0", "0.3.0"));
    assertFalse(Versions.newer("0.2.9", "0.3.0"));
  }

  @Test
  void aReleaseComesAfterItsPreRelease() {
    assertTrue(Versions.newer("0.3.0", "0.3.0-rc1"));
    assertFalse(Versions.newer("0.3.0-rc1", "0.3.0"));
    assertTrue(Versions.newer("0.3.0-rc2", "0.3.0-rc1"));
  }

  @Test
  void aTagMayStartWithV() {
    assertTrue(Versions.isVersion("v0.3.0"));
    assertEquals("0.3.0", Versions.strip("v0.3.0"));
    assertTrue(Versions.newer("v0.4.0", "0.3.0"));
  }

  @Test
  void somethingThatIsNoVersionIsNeverNewerOrOlder() {
    assertFalse(Versions.isVersion("dev"));
    assertFalse(Versions.isVersion("0.3"));
    assertFalse(Versions.newer("0.4.0", "dev"));
    assertFalse(Versions.newer("nightly", "0.3.0"));
    assertFalse(Versions.newer(null, "0.3.0"));
  }
}

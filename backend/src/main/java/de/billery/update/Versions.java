package de.billery.update;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Release versions as the project tags them: {@code <major>.<minor>.<patch>}, optionally with a
 * pre-release part ({@code 0.3.0-rc1}) and a leading {@code v}, compared by the rules of semantic
 * versioning (a pre-release comes before its release; pre-release parts are compared as a whole,
 * which is enough for the project's tags).
 */
final class Versions {

  private static final Pattern VERSION =
      Pattern.compile("v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z][0-9A-Za-z.-]*))?");

  private Versions() {}

  /**
   * @param text a tag or version
   * @return whether it is a version in the project's format
   */
  static boolean isVersion(String text) {
    return text != null && VERSION.matcher(text.trim()).matches();
  }

  /**
   * @param tag a tag such as {@code v0.3.0}
   * @return the version without the leading {@code v}
   */
  static String strip(String tag) {
    String trimmed = tag.trim();
    return trimmed.startsWith("v") ? trimmed.substring(1) : trimmed;
  }

  /**
   * Whether {@code candidate} is a newer version than {@code current}. A current version that is no
   * version ({@code dev}) is never compared: nothing is newer than it.
   *
   * @param candidate the newest release
   * @param current this build
   * @return true if the candidate is newer
   */
  static boolean newer(String candidate, String current) {
    Matcher a = VERSION.matcher(candidate == null ? "" : candidate.trim());
    Matcher b = VERSION.matcher(current == null ? "" : current.trim());
    if (!a.matches() || !b.matches()) {
      return false;
    }
    for (int group = 1; group <= 3; group++) {
      int order = new BigInteger(a.group(group)).compareTo(new BigInteger(b.group(group)));
      if (order != 0) {
        return order > 0;
      }
    }
    String preA = a.group(4);
    String preB = b.group(4);
    if (preA == null || preB == null) {
      // a release is newer than its pre-release, never the other way round
      return preA == null && preB != null;
    }
    return preA.compareTo(preB) > 0;
  }
}

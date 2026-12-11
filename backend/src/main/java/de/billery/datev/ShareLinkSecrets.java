package de.billery.datev;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The secrets of a share link (#73). The token is 256 random bits; only its SHA-256 hash is stored
 * (a token is as strong as a key, a fast hash suffices). The optional PIN has six digits; it is
 * stored salted and stretched (PBKDF2-HMAC-SHA256) and compared in constant time. Its weakness
 * against guessing is covered by the lock after {@link DatevShareLinkService#MAX_FAILED_PINS} wrong
 * tries, not by the hash.
 */
final class ShareLinkSecrets {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int ITERATIONS = 210_000;
  private static final String PREFIX = "pbkdf2-sha256";

  private ShareLinkSecrets() {}

  /** A new token: 32 random bytes, URL-safe Base64 without padding (43 characters). */
  static String newToken() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  /** The stored form of a token: SHA-256, hex. */
  static String tokenHash(String token) {
    return HexFormat.of().formatHex(sha256(token.getBytes(StandardCharsets.UTF_8)));
  }

  /** A new PIN of six digits (leading zeros allowed). */
  static String newPin() {
    return String.format("%06d", RANDOM.nextInt(1_000_000));
  }

  /** The stored form of a PIN: {@code pbkdf2-sha256$iterations$salt$hash}, Base64. */
  static String pinHash(String pin) {
    byte[] salt = new byte[16];
    RANDOM.nextBytes(salt);
    Base64.Encoder b64 = Base64.getEncoder();
    return PREFIX
        + "$"
        + ITERATIONS
        + "$"
        + b64.encodeToString(salt)
        + "$"
        + b64.encodeToString(stretch(pin, salt, ITERATIONS));
  }

  /**
   * Whether a PIN matches its stored form, compared in constant time.
   *
   * @param pin what was entered, may be null
   * @param stored the stored form
   * @return true for the right PIN
   */
  static boolean pinMatches(String pin, String stored) {
    String[] parts = stored.split("\\$");
    if (pin == null || parts.length != 4 || !PREFIX.equals(parts[0])) {
      return false;
    }
    Base64.Decoder b64 = Base64.getDecoder();
    byte[] expected = b64.decode(parts[3]);
    byte[] actual = stretch(pin.strip(), b64.decode(parts[2]), Integer.parseInt(parts[1]));
    return MessageDigest.isEqual(expected, actual);
  }

  private static byte[] stretch(String pin, byte[] salt, int iterations) {
    try {
      PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, iterations, 256);
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("PBKDF2WithHmacSHA256 is missing", e);
    }
  }

  private static byte[] sha256(byte[] data) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(data);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is missing", e);
    }
  }
}

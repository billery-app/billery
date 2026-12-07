package de.billery.portability;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The optional encryption of the company export (#17): whole, or not at all. */
class ExportCipherTest {

  private static final char[] PASSWORD = "Sommer 2026!".toCharArray();

  /** Two full chunks and a part: every chunk kind is exercised. */
  private static byte[] plain;

  private static byte[] sealed;

  @BeforeAll
  static void encryptOnce() throws IOException {
    plain = new byte[2 * ExportCipher.CHUNK + 12_345];
    new SecureRandom().nextBytes(plain);
    sealed = encrypt(plain);
  }

  private static byte[] encrypt(byte[] content) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ExportCipher.Sealing sealing = ExportCipher.encrypting(out, PASSWORD);
    sealing.write(content);
    sealing.finish();
    return out.toByteArray();
  }

  private static byte[] decrypt(byte[] content, char[] password) throws IOException {
    return ExportCipher.decrypting(new ByteArrayInputStream(content), password).readAllBytes();
  }

  @Test
  void opensWithThePasswordAndIsRecognised() throws IOException {
    assertTrue(ExportCipher.isEncrypted(Arrays.copyOf(sealed, 8)));
    assertFalse(ExportCipher.isEncrypted("PK\u0003\u0004zip!".getBytes()));
    assertArrayEquals(plain, decrypt(sealed, PASSWORD));
  }

  @Test
  void anEmptyExportStillSealsItsEnd() throws IOException {
    assertArrayEquals(new byte[0], decrypt(encrypt(new byte[0]), PASSWORD));
  }

  @Test
  void aWrongPasswordIsRefused() {
    assertThrows(
        ExportCipher.WrongPasswordException.class,
        () -> decrypt(sealed, "sommer 2026!".toCharArray()));
  }

  @Test
  void aCutOffFileIsRefusedNotReadInPart() {
    // without the last chunk (its flag, its 4-byte length, the 12 345 bytes and the 16-byte tag)
    byte[] cut = Arrays.copyOf(sealed, sealed.length - (1 + 4 + 12_345 + 16));
    assertThrows(IOException.class, () -> decrypt(cut, PASSWORD));
    byte[] torn = Arrays.copyOf(sealed, sealed.length - 100);
    assertThrows(IOException.class, () -> decrypt(torn, PASSWORD));
  }

  @Test
  void anInnerChunkCannotBePassedOffAsTheLastOne() {
    // header: magic 8, salt 16, iterations 4, nonce prefix 4; then the first chunk's flag
    byte[] shortened = Arrays.copyOf(sealed, 32 + 1 + 4 + ExportCipher.CHUNK + 16);
    shortened[32] = 1; // claim the first chunk was the last one
    assertThrows(ExportCipher.WrongPasswordException.class, () -> decrypt(shortened, PASSWORD));
  }

  @Test
  void aHeaderAskingForTooManyRoundsIsRefusedBeforeDerivingAKey() {
    // the iteration count follows the magic (8 bytes) and the salt (16 bytes)
    byte[] costly = sealed.clone();
    java.nio.ByteBuffer.wrap(costly, 24, 4).putInt(1_200_001); // twice today's rounds, plus one
    IOException refused = assertThrows(IOException.class, () -> decrypt(costly, PASSWORD));
    assertFalse(refused instanceof ExportCipher.WrongPasswordException, refused.toString());
  }

  @Test
  void anAlteredByteIsRefused() {
    byte[] altered = sealed.clone();
    altered[altered.length / 2] ^= 1;
    assertThrows(IOException.class, () -> decrypt(altered, PASSWORD));
  }

  @Test
  void anEncryptionWithoutItsEndIsCutOff() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ExportCipher.Sealing sealing = ExportCipher.encrypting(out, PASSWORD);
    sealing.write(plain);
    // no finish(): the export broke off
    assertThrows(IOException.class, () -> decrypt(out.toByteArray(), PASSWORD));
  }
}

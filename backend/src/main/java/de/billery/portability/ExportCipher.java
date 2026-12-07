package de.billery.portability;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The optional encryption of a company export (#17): a password, no key file, so the export can be
 * opened on any installation. The ZIP is cut into chunks of {@link #CHUNK} bytes, each sealed with
 * AES-256-GCM under a key derived from the password (PBKDF2-HMAC-SHA256, {@link #ITERATIONS}
 * rounds, a random salt per export). The nonce counts the chunks and the last chunk is marked in
 * its associated data, so a reordered, altered or cut-off file is refused instead of read in part.
 * Neither direction holds more than one chunk in memory.
 *
 * <p>Layout: the magic {@code BLRYENC1}, salt (16 bytes), iterations (int), nonce prefix (4 bytes),
 * then for each chunk its length (int) and its ciphertext with tag. Documented in {@code
 * docs/reference/company-export.md}.
 */
public final class ExportCipher {

  /** The first bytes of an encrypted export. */
  static final byte[] MAGIC = "BLRYENC1".getBytes(StandardCharsets.US_ASCII);

  /** Plaintext bytes per chunk. */
  static final int CHUNK = 1024 * 1024;

  /** PBKDF2 rounds for a new export (OWASP 2023 for HMAC-SHA256). */
  static final int ITERATIONS = 600_000;

  private static final int TAG_BITS = 128;
  private static final int SALT_BYTES = 16;

  /**
   * The most rounds a header may ask for. The count is read before anything is authenticated, so a
   * crafted header must not make one import cost much more than a real one; twice today's count
   * leaves room for a later raise.
   */
  static final int MAX_ITERATIONS = 2 * ITERATIONS;

  private static final SecureRandom RANDOM = new SecureRandom();

  private ExportCipher() {}

  /**
   * @param head the first bytes of a file
   * @return whether it is an encrypted export
   */
  public static boolean isEncrypted(byte[] head) {
    return head.length >= MAGIC.length
        && Arrays.equals(head, 0, MAGIC.length, MAGIC, 0, MAGIC.length);
  }

  /**
   * Encrypts what is written to the returned stream; {@link Sealing#finish()} seals the last chunk
   * (without it the file is incomplete and refused when read). Closing does not close {@code out}.
   *
   * @param out where the encrypted export goes
   * @param password the password
   * @return the stream to write the ZIP into
   * @throws IOException if the header cannot be written
   */
  @SuppressWarnings("PMD.UseVarargs") // a password, not a list of arguments
  public static Sealing encrypting(OutputStream out, char[] password) throws IOException {
    byte[] salt = new byte[SALT_BYTES];
    byte[] prefix = new byte[4];
    RANDOM.nextBytes(salt);
    RANDOM.nextBytes(prefix);
    out.write(MAGIC);
    out.write(salt);
    out.write(ByteBuffer.allocate(4).putInt(ITERATIONS).array());
    out.write(prefix);
    out.flush();
    return new Sealing(out, key(password, salt, ITERATIONS), prefix);
  }

  /**
   * Decrypts an encrypted export. A wrong password, an altered or a cut-off file throws {@link
   * WrongPasswordException} or an {@link IOException} instead of returning a part.
   *
   * @param in the encrypted export, from its first byte
   * @param password the password
   * @return the ZIP
   * @throws IOException if the file is not an encrypted export
   */
  @SuppressWarnings("PMD.UseVarargs") // a password, not a list of arguments
  public static InputStream decrypting(InputStream in, char[] password) throws IOException {
    DataInputStream data = new DataInputStream(in);
    byte[] magic = new byte[MAGIC.length];
    data.readFully(magic);
    if (!isEncrypted(magic)) {
      throw new IOException("not an encrypted Billery export");
    }
    byte[] salt = new byte[SALT_BYTES];
    data.readFully(salt);
    int iterations = data.readInt();
    if (iterations < 1 || iterations > MAX_ITERATIONS) {
      throw new IOException("implausible key derivation in the header");
    }
    byte[] prefix = new byte[4];
    data.readFully(prefix);
    return new Opening(data, key(password, salt, iterations), prefix);
  }

  private static SecretKeySpec key(char[] password, byte[] salt, int iterations) {
    try {
      PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
      byte[] key =
          SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
      spec.clearPassword();
      return new SecretKeySpec(key, "AES");
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("PBKDF2 and AES are part of every Java runtime", e);
    }
  }

  private static Cipher cipher(int mode, SecretKeySpec key, byte[] prefix, long index, boolean last)
      throws GeneralSecurityException {
    byte[] nonce = ByteBuffer.allocate(12).put(prefix).putLong(index).array();
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
    cipher.updateAAD(new byte[] {(byte) (last ? 1 : 0)});
    return cipher;
  }

  /** The wrong password (or an altered file: GCM cannot tell them apart). */
  public static final class WrongPasswordException extends IOException {
    private static final long serialVersionUID = 1L;

    WrongPasswordException(Throwable cause) {
      super("wrong password or altered file", cause);
    }
  }

  /** The encrypting stream; {@link #finish()} seals the last chunk. */
  public static final class Sealing extends FilterOutputStream {
    private final SecretKeySpec key;
    private final byte[] prefix;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream(CHUNK);
    private long index;
    private boolean finished;

    private Sealing(OutputStream out, SecretKeySpec key, byte[] prefix) {
      super(out);
      this.key = key;
      this.prefix = prefix.clone();
    }

    @Override
    public void write(int b) throws IOException {
      write(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      int done = 0;
      while (done < len) {
        int take = Math.min(len - done, CHUNK - buffer.size());
        buffer.write(b, off + done, take);
        done += take;
        if (buffer.size() == CHUNK) {
          seal(false);
        }
      }
    }

    /**
     * Seals the last chunk (once).
     *
     * @throws IOException if writing fails
     */
    public void finish() throws IOException {
      if (!finished) {
        finished = true;
        seal(true);
        out.flush();
      }
    }

    private void seal(boolean last) throws IOException {
      try {
        byte[] sealed =
            cipher(Cipher.ENCRYPT_MODE, key, prefix, index, last).doFinal(buffer.toByteArray());
        index++;
        out.write(last ? 1 : 0);
        out.write(ByteBuffer.allocate(4).putInt(sealed.length).array());
        out.write(sealed);
        buffer.reset();
      } catch (GeneralSecurityException e) {
        throw new IOException("encrypting the export failed", e);
      }
    }

    @Override
    public void close() {
      // finish() seals; the caller owns out
    }
  }

  /** The decrypting stream: one chunk at a time, the last one must be marked. */
  private static final class Opening extends InputStream {
    private final DataInputStream in;
    private final SecretKeySpec key;
    private final byte[] prefix;
    private byte[] plain = new byte[0];
    private int position;
    private long index;
    private boolean ended;

    Opening(DataInputStream in, SecretKeySpec key, byte[] prefix) {
      super();
      this.in = in;
      this.key = key;
      this.prefix = prefix.clone();
    }

    @Override
    public int read() throws IOException {
      byte[] one = new byte[1];
      return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      while (position == plain.length) {
        if (ended) {
          return -1;
        }
        next();
      }
      int take = Math.min(len, plain.length - position);
      System.arraycopy(plain, position, b, off, take);
      position += take;
      return take;
    }

    private void next() throws IOException {
      int flag = in.read();
      if (flag < 0) {
        throw new IOException("the encrypted export is cut off");
      }
      if (flag > 1) {
        throw new IOException("implausible chunk marker in the encrypted export");
      }
      int length;
      try {
        length = in.readInt();
      } catch (EOFException e) {
        throw new IOException("the encrypted export is cut off", e);
      }
      if (length < 16 || length > CHUNK + 16) {
        throw new IOException("implausible chunk length in the encrypted export");
      }
      byte[] sealed = new byte[length];
      in.readFully(sealed);
      boolean last = flag == 1;
      try {
        plain = cipher(Cipher.DECRYPT_MODE, key, prefix, index, last).doFinal(sealed);
      } catch (GeneralSecurityException e) {
        throw new WrongPasswordException(e);
      }
      index++;
      position = 0;
      if (last) {
        ended = true;
        if (in.read() >= 0) {
          throw new IOException("data after the last chunk of the encrypted export");
        }
      }
    }
  }
}

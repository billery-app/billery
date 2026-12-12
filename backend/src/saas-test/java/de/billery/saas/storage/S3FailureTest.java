package de.billery.saas.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.storage.StorageException;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Whose problem a failed object store call is: a refusal (502) or a store out of reach (503). */
class S3FailureTest {

  private static S3Exception answered(int status) {
    return (S3Exception)
        S3Exception.builder().statusCode(status).message("answer " + status).build();
  }

  @Test
  void anErrorAnswerSuchAsAWrongSecretKeyIsARefusal() {
    for (int status : new int[] {400, 403, 404}) {
      StorageException e = S3ObjectStore.failure("Upload", answered(status));
      assertEquals(StorageException.Kind.REFUSED, e.kind(), "status " + status);
      assertEquals("Upload (the store answered " + status + ")", e.getMessage());
    }
  }

  @Test
  void anOverloadedOrBrokenStoreIsUnavailable() {
    for (int status : new int[] {429, 500, 503}) {
      assertEquals(
          StorageException.Kind.UNAVAILABLE,
          S3ObjectStore.failure("Upload", answered(status)).kind(),
          "status " + status);
    }
  }

  @Test
  void noAnswerAtAllIsUnavailable() {
    StorageException e =
        S3ObjectStore.failure("Upload", SdkClientException.create("Unable to connect"));
    assertEquals(StorageException.Kind.UNAVAILABLE, e.kind());
    assertEquals("Upload (no answer)", e.getMessage());
  }
}

package de.billery.export;

import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorCode;

/** The small editable document, shared by standalone and packaged exports. */
public record ProcedureDocument(String extension, byte[] content) {
  /** Reject arbitrary extensions before starting an export or creating a file. */
  public static String format(String requested) {
    if (requested == null || "docx".equals(requested)) {
      return "docx";
    }
    if ("odt".equals(requested)) {
      return "odt";
    }
    throw ApiException.badRequest(ErrorCode.EXCHANGE_FORMAT_UNKNOWN);
  }

  /** Attachment and archive entry name. */
  public String filename() {
    return "Verfahrensdokumentation." + extension;
  }

  /** MIME type for a direct download. */
  public String mediaType() {
    return "docx".equals(extension)
        ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        : "application/vnd.oasis.opendocument.text";
  }
}

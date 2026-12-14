package de.billery.data;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.tax.VatBreakdown;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Immutable billing terms. Root positions are one-based in the locked offer's insertion order, so
 * they survive a company transfer with new database IDs. Advance taxes are the amounts actually
 * invoiced and received, including each installment's own rounding.
 */
public record BillingSnapshot(
    Kind kind,
    UUID requestId,
    List<Integer> positions,
    List<VatBreakdown.Group> advances,
    String statement) {
  private static final ObjectMapper JSON = new ObjectMapper();

  /** Advance payment, separately completed work, or settlement of all remaining work. */
  public enum Kind {
    ADVANCE,
    PARTIAL,
    FINAL
  }

  /** German document title used in the PDF and export. */
  public String title() {
    return switch (kind) {
      case ADVANCE -> "Abschlagsrechnung";
      case PARTIAL -> "Teilrechnung";
      case FINAL -> "Schlussrechnung";
    };
  }

  /** Make clear that the positive amounts on a credit note describe the cancelled document. */
  public BillingSnapshot reversed() {
    return new BillingSnapshot(
        kind, requestId, positions, advances, "Stornierte Abrechnung – " + statement);
  }

  /** BT-113 for both e-invoice syntaxes. */
  public static BigDecimal prepaid(Invoice invoice) {
    if (invoice.getBilling() == null) {
      return BigDecimal.ZERO;
    }
    return invoice.getBilling().advances().stream()
        .map(g -> g.net().add(g.tax()))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /** BT-22 also carries the settlement statement on a reversal. */
  public static String note(Invoice invoice) {
    return invoice.getBilling() == null
        ? invoice.getNotes()
        : (invoice.getNotes() + "\n" + invoice.getBilling().statement()).strip();
  }

  /** Serialises the details when inserting the document. */
  public String toJson() {
    try {
      return JSON.writeValueAsString(this);
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Missing on regular and pre-migration invoices. */
  public static BillingSnapshot fromJson(String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return JSON.readValue(json, BillingSnapshot.class);
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(e);
    }
  }
}

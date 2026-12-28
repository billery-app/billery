package de.billery.pdf;

import de.billery.api.error.RequestErrorCode;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.data.PartySnapshot;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.InvoiceTemplateRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.commons.validator.routines.IBANValidator;

/** Resolves the payment account on a render-local seller. Never writes the company profile. */
public final class DocumentIban {
  private static final Pattern PROFILE = Pattern.compile("\\{\\{\\s*iban\\s*}}");

  private DocumentIban() {}

  /** Drafts may still contain unfinished fields. Only issuing requires valid, matching accounts. */
  public static void apply(Owner owner, InvoiceTemplate template, boolean issuing) {
    if (template != null) {
      resolve(owner, TemplateBlockPreparation.parseBlocks(template.getBlocks()), issuing);
    }
  }

  /** The mail text reads the same account as the page, for every document type. */
  static void forMail(Owner owner, Invoice invoice, InvoiceTemplateRepository templates) {
    if (!useSnapshot(owner, invoice) && followsLayout(invoice)) {
      apply(owner, templates.findForDocument(invoice), false);
    }
  }

  /**
   * Payment lines and all other variables read the same account, including on follow-up pages. An
   * issued document from before the party snapshot keeps its page as it was.
   */
  static void forPage(Owner owner, Invoice invoice, List<Map<String, Object>> blocks) {
    if (!useSnapshot(owner, invoice)) {
      if (!followsLayout(invoice)) {
        return;
      }
      resolve(owner, blocks, false);
    }
    for (Map<String, Object> block : blocks) {
      if ("payment".equals(block.get("type"))) {
        Map<String, Object> data = new HashMap<>();
        if (block.get("data") instanceof Map<?, ?> fields) {
          fields.forEach((key, value) -> data.put(String.valueOf(key), value));
        }
        data.put("iban", "{{iban}}");
        block.put("data", data);
      }
    }
  }

  /** Whether the layout still decides: offers, drafts and previews, never an issued document. */
  private static boolean followsLayout(Invoice invoice) {
    return !DocumentType.isFrozenOnceIssued(invoice.getDocumentTypeId())
        || invoice.getDocumentStatusId() == DocumentStatus.DRAFT
        || invoice.getId() == 0;
  }

  private static boolean useSnapshot(Owner owner, Invoice invoice) {
    PartySnapshot snapshot = PartySnapshot.fromJson(invoice.getPartySnapshot());
    if (snapshot == null || snapshot.seller() == null) {
      return false;
    }
    if (owner != null) {
      owner.setIban(snapshot.seller().iban());
    }
    return true;
  }

  private static void resolve(Owner owner, List<Map<String, Object>> blocks, boolean issuing) {
    String profile = owner == null || owner.getIban() == null ? "" : owner.getIban();
    String chosen = null;
    for (Map<String, Object> block : blocks) {
      if (!"payment".equals(block.get("type"))) {
        continue;
      }
      Object raw = block.get("data") instanceof Map<?, ?> data ? data.get("iban") : null;
      String field = raw == null ? "" : raw.toString().strip();
      boolean inherited = field.isEmpty() || PROFILE.matcher(field).matches();
      String account = inherited ? profile : compact(field);
      if (issuing && !inherited && !IBANValidator.getInstance().isValid(account)) {
        throw new DocumentStateException(RequestErrorCode.INVOICE_IBAN_INVALID.with());
      }
      if (issuing && chosen != null && !compact(chosen).equals(compact(account))) {
        throw new DocumentStateException(RequestErrorCode.INVOICE_IBAN_CONFLICT.with());
      }
      if (chosen == null || !inherited) {
        chosen = account;
      }
    }
    if (owner != null && chosen != null) {
      owner.setIban(chosen);
    }
  }

  private static String compact(String field) {
    return field.replace(" ", "").toUpperCase(Locale.ROOT);
  }
}

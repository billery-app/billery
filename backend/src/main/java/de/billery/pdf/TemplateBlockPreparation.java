package de.billery.pdf;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.document.DocumentType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** Prepares a fresh list of template blocks for one render without changing the stored template. */
final class TemplateBlockPreparation {
  private static final Logger LOGGER = Logger.getLogger(TemplateBasedPdfGenerator.class.getName());

  private static final ObjectMapper JSON = new ObjectMapper();
  private final DocumentStrategyRegistry strategies;

  TemplateBlockPreparation(DocumentStrategyRegistry strategies) {
    this.strategies = strategies;
  }

  /** Orders blocks and migrates legacy titles before applying document-specific titles. */
  List<Map<String, Object>> prepare(InvoiceTemplate template, Invoice invoice) {
    String blocksJson = template.getBlocks() != null ? template.getBlocks() : "[]";

    LOGGER.fine("PDF Generator: Parsing blocks, JSON length: " + blocksJson.length());
    List<Map<String, Object>> blocks = parseBlocks(blocksJson);
    LOGGER.fine("PDF Generator: Parsed " + blocks.size() + " blocks");
    blocks.sort(Comparator.comparingInt(b -> ((Number) b.getOrDefault("order", 0)).intValue()));
    migrateInvoiceTitle(blocks);
    if (invoice.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      overrideInvoiceTitle(
          blocks, strategies.getStrategy(DocumentType.CREDIT_NOTE).getDisplayName());
    }

    if (invoice.getBilling() != null && invoice.getDocumentTypeId() != DocumentType.CREDIT_NOTE) {
      overrideInvoiceTitle(blocks, invoice.getBilling().title());
    }
    return blocks;
  }

  /**
   * Replaces the title of the invoice-meta block. A credit note borrows the cancelled invoice's
   * template, whose title says "Rechnung"; it must say "Stornorechnung".
   */
  private static void overrideInvoiceTitle(List<Map<String, Object>> blocks, String title) {
    for (Map<String, Object> block : blocks) {
      if ("invoice-meta".equals(block.get("type")) && block.get("data") instanceof Map<?, ?>) {
        ((Map<String, Object>) block.get("data")).put("invoiceTitle", title);
      }
    }
  }

  /** Uses the last header and meta block in page order, preserving an explicit meta title. */
  private static void migrateInvoiceTitle(List<Map<String, Object>> blocks) {
    Map<String, Object> header = null;
    Map<String, Object> meta = null;
    for (Map<String, Object> block : blocks) {
      String type = (String) block.get("type");
      if ("header".equals(type)) {
        header = block;
      } else if ("invoice-meta".equals(type)) {
        meta = block;
      }
    }
    if (header != null && meta != null) {
      Map<String, Object> headerData = (Map<String, Object>) header.get("data");
      Map<String, Object> metaData = (Map<String, Object>) meta.get("data");
      if (headerData != null && metaData != null) {
        if (headerData.containsKey("invoiceTitle") && !metaData.containsKey("invoiceTitle")) {
          metaData.put("invoiceTitle", headerData.get("invoiceTitle"));
          headerData.remove("invoiceTitle");
        }
      }
      Map<String, Object> headerConfig = (Map<String, Object>) header.get("config");
      if (headerConfig != null) {
        headerConfig.remove("layout");
      }
    }
  }

  /** Reads the same payment fields for issue checks and rendering. */
  static List<Map<String, Object>> parseBlocks(String blocksJson) {
    if (blocksJson == null || blocksJson.isEmpty()) {
      return new ArrayList<>();
    }

    try {
      return JSON.readValue(blocksJson, new TypeReference<>() {});
    } catch (Exception e) {
      LOGGER.warning("Error parsing blocks JSON: " + e.getMessage());
      return new ArrayList<>();
    }
  }
}

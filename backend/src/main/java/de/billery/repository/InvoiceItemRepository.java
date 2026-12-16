package de.billery.repository;

import static de.billery.db.DatabaseUtils.emptyToNull;
import static de.billery.db.DatabaseUtils.nullToEmpty;

import de.billery.data.InvoiceItem;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * The line items of documents ({@code invoice_item}), a tree via {@code parent_item_id}: a group
 * holds its items, a note ({@code CUSTOM}) carries only text. Out of {@link InvoiceRepository}
 * (#84), which keeps the document itself.
 *
 * <p>Reads return the roots of the tree in insertion order, each with its children. The list
 * endpoints load the items of a whole page in one query ({@link #findGroupedByInvoiceIds}), never
 * one query per document.
 */
@Repository
public class InvoiceItemRepository extends BaseRepository {

  private static final String OPERATION = "invoice items";

  /**
   * Items with display fallbacks: a missing unit, name or description comes from the referenced
   * article or service. Callers append a {@code WHERE} clause and {@code ORDER BY ii.id}.
   */
  private static final String ITEM_DISPLAY_SELECT =
      """
      SELECT ii.id, ii.invoice_id, ii.item_type, ii.item_id, ii.parent_item_id, ii.unbilled_item_id,
             ii.quantity, ii.unit_price, ii.total_price, ii.tax_rate_percent,
             COALESCE(ii.unit, a.unit, s.unit) as unit,
             COALESCE(ii.item_name, a.article_name, s.servicename) as item_name,
             COALESCE(ii.item_description, a.article_description, s.service_description)
               as item_description
      FROM invoice_item ii
      LEFT JOIN article a ON UPPER(ii.item_type) = 'ARTICLE' AND ii.item_id = a.id
      LEFT JOIN service s ON UPPER(ii.item_type) = 'SERVICE' AND ii.item_id = s.id
      """;

  /** Maps an {@code invoice_item} row ({@code SELECT *}), using the item's own stored texts. */
  private static final RowMapper<InvoiceItem> ITEM_MAPPER =
      (rs, rowNum) -> {
        InvoiceItem item =
            new InvoiceItem(
                rs.getInt("id"),
                rs.getInt("invoice_id"),
                rs.getString("item_type"),
                rs.getInt("item_id"),
                decimalOrZero(rs, "quantity"),
                decimalOrZero(rs, "unit_price"),
                decimalOrZero(rs, "total_price"));
        item.setParentItemId(rs.getInt("parent_item_id"));
        item.setItemName(nullToEmpty(rs.getString("item_name")));
        item.setItemDescription(nullToEmpty(rs.getString("item_description")));
        item.setUnit(nullToEmpty(rs.getString("unit")));
        item.setTaxRatePercent(decimalOrZero(rs, "tax_rate_percent"));
        item.setUnbilledItemId(rs.getInt("unbilled_item_id"));
        return item;
      };

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public InvoiceItemRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * Returns a document's items as a tree (roots with their children). Missing unit, name and
   * description fall back to the referenced article or service.
   *
   * @param invoiceId the document id
   * @return the root items, in insertion order
   */
  public List<InvoiceItem> findByInvoiceId(int invoiceId) {
    return nest(
        run(
            OPERATION,
            () ->
                jdbc.sql(ITEM_DISPLAY_SELECT + " WHERE ii.invoice_id = :invoiceId ORDER BY ii.id")
                    .param("invoiceId", invoiceId)
                    .query(ITEM_MAPPER)
                    .list()));
  }

  /**
   * Loads the items of the given documents (one page) in one query, grouped by document and nested
   * like {@link #findByInvoiceId}. Used by list endpoints instead of one query per document.
   *
   * @param invoiceIds the document ids
   * @return document id → root items; documents without items are absent
   */
  public Map<Integer, List<InvoiceItem>> findGroupedByInvoiceIds(Collection<Integer> invoiceIds) {
    if (invoiceIds.isEmpty()) {
      return new HashMap<>();
    }
    return groupAndNest(
        run(
            OPERATION,
            () ->
                jdbc.sql(ITEM_DISPLAY_SELECT + " WHERE ii.invoice_id IN (:ids) ORDER BY ii.id")
                    .param("ids", invoiceIds)
                    .query(ITEM_MAPPER)
                    .list()));
  }

  /** Splits a flat, id-ordered item list by document and nests each document's items. */
  private Map<Integer, List<InvoiceItem>> groupAndNest(List<InvoiceItem> flat) {
    Map<Integer, List<InvoiceItem>> byInvoice = new HashMap<>();
    for (InvoiceItem item : flat) {
      byInvoice.computeIfAbsent(item.getInvoiceId(), id -> new ArrayList<>()).add(item);
    }
    byInvoice.replaceAll((id, items) -> nest(items));
    return byInvoice;
  }

  /**
   * Inserts an item; the generated id is set on the passed object. CUSTOM notes are forced to
   * quantity 1, price 0 and no unit.
   *
   * @param item the item to insert
   */
  public void save(InvoiceItem item) {
    boolean isNote = isCustomType(item.getItemType());
    if (isNote) {
      item.setUnit("");
    }
    run(
        OPERATION,
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          bindItem(
                  jdbc.sql(
                      """
                      INSERT INTO invoice_item (invoice_id, item_type, item_id, item_name,
                                               item_description, quantity, unit_price,
                                               total_price, parent_item_id, unit,
                                               tax_rate_percent, unbilled_item_id)
                      VALUES (:invoiceId, :itemType, :itemId, :itemName, :itemDescription,
                              :quantity, :unitPrice, :totalPrice, :parentItemId, :unit,
                              :taxRatePercent, :unbilledItemId)
                      """),
                  item,
                  isNote)
              .param("parentItemId", item.getParentItemId() > 0 ? item.getParentItemId() : null)
              .param("unit", emptyToNull(item.getUnit()))
              .param("taxRatePercent", item.getTaxRatePercent())
              .param(
                  "unbilledItemId",
                  item.getUnbilledItemId() > 0 && !isNote ? item.getUnbilledItemId() : null)
              .update(keys);
          item.setId(generatedId(keys));
          return null;
        });
  }

  /**
   * Copies a document's item tree into another document (a duplicate, a period's draft, a credit
   * note): every line with its texts, unit and rate, each sub-item under its copied parent. {@code
   * adjust} may change a copy before it is saved (texts, rate); a note stays a note ({@link
   * #save}).
   *
   * @param sourceInvoiceId the document copied from
   * @param targetInvoiceId the document copied to
   * @param adjust changes a copied line before it is saved
   */
  public void copyTree(int sourceInvoiceId, int targetInvoiceId, Consumer<InvoiceItem> adjust) {
    copyRoots(findByInvoiceId(sourceInvoiceId), targetInvoiceId, adjust);
  }

  /** Copies chosen roots with all their descendants, keeping both order and rates. */
  public void copyRoots(
      List<InvoiceItem> roots, int targetInvoiceId, Consumer<InvoiceItem> adjust) {
    for (InvoiceItem root : roots) {
      copyNode(root, targetInvoiceId, 0, adjust);
    }
  }

  private void copyNode(
      InvoiceItem source, int targetInvoiceId, int parentId, Consumer<InvoiceItem> adjust) {
    InvoiceItem copy =
        new InvoiceItem(
            0,
            targetInvoiceId,
            source.getItemType(),
            source.getItemId(),
            source.getQuantity(),
            source.getUnitPrice(),
            source.getTotalPrice());
    copy.setParentItemId(parentId);
    copy.setItemName(source.getItemName());
    copy.setItemDescription(source.getItemDescription());
    copy.setUnit(source.getUnit());
    copy.setTaxRatePercent(source.getTaxRatePercent());
    adjust.accept(copy);
    save(copy);
    if (source.getChildren() != null) {
      for (InvoiceItem child : source.getChildren()) {
        copyNode(child, targetInvoiceId, copy.getId(), adjust);
      }
    }
  }

  private static boolean isCustomType(String itemType) {
    return itemType != null && InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(itemType);
  }

  /**
   * Whether a line may bill a row of unbilled work: the document is an invoice (types 1, 4, 5; an
   * offer or cost calculation bills nothing), the row exists, belongs to the document's customer,
   * its timer is stopped, and no other line bills it. The document's own old lines are deleted
   * before its lines are saved again, so they do not count.
   *
   * @param unbilledItemId the row
   * @param invoiceId the document the line is on
   * @return whether it is open
   */
  public boolean isUnbilledOpen(int unbilledItemId, int invoiceId) {
    return run(
            OPERATION,
            () ->
                jdbc.sql(
                        "SELECT COUNT(*) FROM unbilled_item u WHERE u.id = :id"
                            + " AND u.customer_id = (SELECT i.customer_id FROM invoice i"
                            + " WHERE i.id = :invoice AND i.document_type_id IN (1, 4, 5))"
                            + " AND u.timer_started_at IS NULL AND NOT EXISTS"
                            + " (SELECT 1 FROM invoice_item li WHERE li.unbilled_item_id = u.id)")
                    .param("id", unbilledItemId)
                    .param("invoice", invoiceId)
                    .query(Long.class)
                    .single())
        > 0;
  }

  /**
   * Deletes all items of a document.
   *
   * @param invoiceId the document id
   */
  public void deleteByInvoiceId(int invoiceId) {
    run(
        OPERATION,
        () ->
            jdbc.sql("DELETE FROM invoice_item WHERE invoice_id = :v")
                .param("v", invoiceId)
                .update());
  }

  /**
   * Returns a document's items as a tree, using only the texts stored on the items.
   *
   * @param invoiceId the document id
   * @return the root items, in insertion order
   */
  public List<InvoiceItem> findStoredByInvoiceId(int invoiceId) {
    return nest(
        run(
            OPERATION,
            () ->
                jdbc.sql("SELECT * FROM invoice_item WHERE invoice_id = :invoiceId ORDER BY id")
                    .param("invoiceId", invoiceId)
                    .query(ITEM_MAPPER)
                    .list()));
  }

  /** Hangs every item under its parent (one pass over an id map); returns the roots in order. */
  private List<InvoiceItem> nest(List<InvoiceItem> flat) {
    resolveCatalogNames(flat);
    Map<Integer, InvoiceItem> byId = new HashMap<>();
    for (InvoiceItem item : flat) {
      byId.put(item.getId(), item);
    }
    List<InvoiceItem> roots = new ArrayList<>();
    for (InvoiceItem item : flat) {
      if (item.getParentItemId() == 0) {
        roots.add(item);
        continue;
      }
      InvoiceItem parent = byId.get(item.getParentItemId());
      if (parent != null) {
        if (parent.getChildren() == null) {
          parent.setChildren(new ArrayList<>());
        }
        parent.getChildren().add(item);
      }
    }
    return roots;
  }

  /**
   * Backfills the catalog name of legacy rows that were saved without one (the entity used to
   * resolve these lazily in {@code getItemName()}; the SPA always stores a name). Rows saved
   * through the API keep their frozen name and are never re-resolved.
   *
   * @param flat the flat item rows of one document
   */
  private void resolveCatalogNames(List<InvoiceItem> flat) {
    for (InvoiceItem item : flat) {
      if (item.getItemName() == null || item.getItemName().isEmpty()) {
        item.setItemName(catalogNameOf(item));
      }
    }
  }

  /** The catalog name of the referenced article or service, or {@code ""} for CUSTOM rows. */
  private String catalogNameOf(InvoiceItem item) {
    String sql =
        switch (item.getItemTypeEnum()) {
          case ARTICLE -> "SELECT article_name FROM article WHERE id = :id";
          case SERVICE -> "SELECT servicename FROM service WHERE id = :id";
          case CUSTOM -> null;
        };
    if (sql == null || item.getItemId() <= 0) {
      return "";
    }
    return run(
        OPERATION,
        () ->
            jdbc.sql(sql)
                .param("id", item.getItemId())
                .query((rs, rowNum) -> nullToEmpty(rs.getString(1)))
                .optional()
                .orElse(""));
  }

  /**
   * Binds the item columns shared by insert and update. A CUSTOM note references nothing and
   * carries quantity 1 and price 0.
   */
  private static JdbcClient.StatementSpec bindItem(
      JdbcClient.StatementSpec spec, InvoiceItem item, boolean isNote) {
    return spec.param("invoiceId", item.getInvoiceId())
        .param(
            "itemType",
            item.getItemType() == null ? null : item.getItemType().toUpperCase(Locale.ROOT))
        .param("itemId", isNote ? 0 : item.getItemId())
        .param("itemName", emptyToNull(item.getItemName()))
        .param("itemDescription", emptyToNull(item.getItemDescription()))
        .param("quantity", isNote ? BigDecimal.ONE : item.getQuantity())
        .param("unitPrice", isNote ? BigDecimal.ZERO : item.getUnitPrice())
        .param("totalPrice", isNote ? BigDecimal.ZERO : item.getTotalPrice());
  }
}

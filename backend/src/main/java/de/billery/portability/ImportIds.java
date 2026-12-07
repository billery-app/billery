package de.billery.portability;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The ids of an import (#76): every row of the export gets a new id, and every reference is
 * rewritten from the old id to the new one. A reference to a row that is not written yet (an offer
 * pointing at the invoice it became, an invoice at its period) is written empty first and set by
 * {@link #resolveLater} once every table is in.
 */
final class ImportIds {

  /** table → old id → new id */
  private final Map<String, Map<Integer, Integer>> ids = new HashMap<>();

  /** References waiting for their row, by the new id of the row that holds them. */
  private final Map<String, Map<Integer, List<Pending>>> later = new HashMap<>();

  private List<Pending> current = new ArrayList<>();

  /**
   * The values to insert for one exported row: references rewritten (or left empty for later),
   * values in the target's types, columns the target lacks dropped (and named in {@code skipped}),
   * the old id and the user of another installation removed.
   */
  Map<String, Object> prepare(
      String table, Map<String, Object> row, Map<String, Integer> columns, Set<String> skipped) {
    current = new ArrayList<>();
    Map<String, String> references = CompanyFormat.REFERENCES.getOrDefault(table, Map.of());
    Map<String, Object> values = new LinkedHashMap<>();
    for (Map.Entry<String, Object> column : row.entrySet()) {
      String name = column.getKey();
      Object value = column.getValue();
      if ("id".equals(name)) {
        continue;
      }
      if (!columns.containsKey(name)) {
        skipped.add(table + "." + name);
        continue;
      }
      if (CompanyFormat.FOREIGN_USER_COLUMNS.contains(name)) {
        values.put(name, null);
        continue;
      }
      String target = target(references, name, row);
      int old = asInt(value);
      if (target != null && old > 0) {
        Integer mapped = newId(target, old);
        if (mapped == null) {
          current.add(new Pending(table, name, target, old));
          values.put(name, "item_id".equals(name) ? 0 : null);
        } else {
          values.put(name, mapped);
        }
        continue;
      }
      values.put(name, ImportValues.coerce(value, columns.get(name)));
    }
    return values;
  }

  /**
   * @param table a table
   * @return the new ids of its imported rows
   */
  java.util.Collection<Integer> newIds(String table) {
    return ids.getOrDefault(table, Map.of()).values();
  }

  /** Records the new id of the row {@link #prepare} was last called for. */
  void inserted(String table, Object oldId, int newId) {
    int old = asInt(oldId);
    if (old > 0) {
      ids.computeIfAbsent(table, t -> new HashMap<>()).put(old, newId);
    }
    if (!current.isEmpty()) {
      later.computeIfAbsent(table, t -> new HashMap<>()).put(newId, current);
      current = new ArrayList<>();
    }
  }

  /**
   * Sets every reference that waited for a later row. A reference into a table with a foreign key
   * whose row the export lacks makes the export damaged; a loose one (a catalog entry deleted in
   * the source, a version group) is left empty.
   */
  void resolveLater(ReferenceWriter writer, Function<String, RuntimeException> damaged) {
    for (Map.Entry<String, Map<Integer, List<Pending>>> table : later.entrySet()) {
      CompanyFormat.Table format = table(table.getKey());
      for (Map.Entry<Integer, List<Pending>> row : table.getValue().entrySet()) {
        for (Pending pending : row.getValue()) {
          Integer mapped = newId(pending.target(), pending.oldValue());
          if (mapped != null) {
            writer.set(format, row.getKey(), pending.column(), mapped);
          } else if (!loose(pending)) {
            throw damaged.apply(
                pending.table() + "." + pending.column() + " points at a missing row");
          }
        }
      }
    }
  }

  /** References without a foreign key in the schema: a missing target leaves them empty. */
  private static boolean loose(Pending pending) {
    return "item_id".equals(pending.column()) || "version_group_id".equals(pending.column());
  }

  private Integer newId(String table, int old) {
    return ids.getOrDefault(table, Map.of()).get(old);
  }

  private static String target(
      Map<String, String> references, String column, Map<String, Object> row) {
    String target = references.get(column);
    if (target == null) {
      return null;
    }
    return target.isEmpty() ? CompanyFormat.itemTarget(row.get("item_type")) : target;
  }

  private static CompanyFormat.Table table(String name) {
    return CompanyFormat.TABLES.stream()
        .filter(t -> t.name().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private static int asInt(Object value) {
    if (value instanceof Number number) {
      return number.intValue();
    }
    if (value instanceof String text && !text.isBlank()) {
      try {
        return Integer.parseInt(text.strip());
      } catch (NumberFormatException e) {
        return 0;
      }
    }
    return 0;
  }

  /** Sets one reference after the fact. */
  @FunctionalInterface
  interface ReferenceWriter {
    void set(CompanyFormat.Table table, int id, String column, int value);
  }

  private record Pending(String table, String column, String target, int oldValue) {}
}

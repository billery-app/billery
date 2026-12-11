package de.billery.export;

import de.billery.data.Customer;
import de.billery.repository.CustomerRepository;
import java.io.IOException;
import java.io.Writer;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code kunden.csv} of the tax-audit export: the customers of the exported documents, loaded in
 * batches. A company (#119) carries its name in {@code Firma}; first and last name are then its
 * contact person. The columns must match the {@code kunden.csv} table of {@link GobdIndex}.
 */
final class GobdCustomerTable {

  /** The header line, in the order of {@link GobdIndex}. */
  static final String[] HEADER = {
    "Kunden_ID",
    "Kundenart",
    "Firma",
    "Vorname",
    "Nachname",
    "Strasse",
    "Hausnummer",
    "PLZ",
    "Ort",
    "E_Mail",
    "Steuernummer_USt_IdNr",
    "Kaeuferreferenz"
  };

  private static final int CHUNK = 500;

  private GobdCustomerTable() {}

  /**
   * Writes one row per customer, in the given order.
   *
   * @param out the CSV
   * @param customers reads the customers
   * @param ids the customers of the exported documents
   * @throws IOException if writing fails
   */
  static void write(Writer out, CustomerRepository customers, Collection<Integer> ids)
      throws IOException {
    List<Integer> all = List.copyOf(ids);
    for (int i = 0; i < all.size(); i += CHUNK) {
      List<Integer> chunk = all.subList(i, Math.min(all.size(), i + CHUNK));
      Map<Integer, Customer> byId = new HashMap<>();
      customers.findByIds(chunk).forEach(c -> byId.put(c.getId(), c));
      for (Integer id : chunk) {
        Customer c = byId.get(id);
        if (c != null) {
          GobdCsv.row(
              out,
              String.valueOf(c.getId()),
              c.getCustomerType().name(),
              c.getCompanyName(),
              c.getFirstName(),
              c.getLastName(),
              c.getStreet(),
              c.getHouseNumber() > 0 ? String.valueOf(c.getHouseNumber()) : "",
              c.getPostalCode(),
              c.getCity(),
              c.getEmail(),
              c.getTaxId(),
              c.getBuyerReference());
        }
      }
    }
  }
}

package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.data.Customer;
import de.billery.data.CustomerType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes the customers of a DATEV export as master data "Debitoren/Kreditoren" (category 16, format
 * version 5; #73), so the tax adviser sees names and addresses on the personal accounts the
 * Buchungsstapel books to. A person (#119) is Adressattyp 1 with last and first name, a company
 * Adressattyp 2 with its name and its contact person; field positions and lengths are those of
 * DATEV's {@code Format_Debitoren_Kreditoren.xml} and sample file.
 */
final class DatevMasterDataWriter {

  /** Number of fields of a master data line (format version 5). */
  static final int FIELDS = 254;

  static final ExtfFile.Kind KIND =
      ExtfFile.Kind.fromResource(
          16, "Debitoren/Kreditoren", 5, "/datev/debitoren-kreditoren-columns.txt", FIELDS);

  /** A VAT ID: country code, then the number (DATEV wants them in two fields). */
  private static final Pattern VAT_ID = Pattern.compile("([A-Z]{2})([0-9A-Z+*.]{2,13})");

  private DatevMasterDataWriter() {}

  /**
   * The whole file.
   *
   * @param settings consultant, client, account length, chart
   * @param fiscalYearStart first day of the fiscal year
   * @param created the creation time
   * @param customers the customers, each with its personal account
   * @return the file in {@link ExtfFile#CHARSET}
   */
  static byte[] write(
      DatevSettingsDto settings,
      LocalDate fiscalYearStart,
      LocalDateTime created,
      List<Account> customers) {
    return ExtfFile.write(
        KIND,
        ExtfFile.header(KIND, settings, fiscalYearStart, null, null, created),
        customers.stream().map(DatevMasterDataWriter::row).toList());
  }

  /**
   * A customer and its personal account.
   *
   * @param account the Debitor account number
   * @param customer the customer as stored today
   */
  record Account(long account, Customer customer) {}

  /** Master data line: 254 fields, the unused ones empty. */
  static List<String> row(Account entry) {
    Customer c = entry.customer();
    String[] fields = new String[FIELDS];
    Arrays.fill(fields, "");
    fields[0] = String.valueOf(entry.account());
    if (c.getCustomerType() == CustomerType.COMPANY) {
      fields[1] = ExtfFile.text(c.getCompanyName(), 50);
      fields[6] = ExtfFile.text("2");
      fields[101] = ExtfFile.text(c.getContactName(), 40);
    } else {
      fields[3] = ExtfFile.text(c.getLastName(), 30);
      fields[4] = ExtfFile.text(c.getFirstName(), 30);
      fields[6] = ExtfFile.text("1");
    }
    String taxId =
        c.getTaxId() == null ? "" : c.getTaxId().replace(" ", "").toUpperCase(Locale.ROOT);
    Matcher vat = VAT_ID.matcher(taxId);
    if (vat.matches()) {
      fields[8] = ExtfFile.text(vat.group(1));
      fields[9] = ExtfFile.text(vat.group(2));
    } else if (!taxId.isEmpty()) {
      fields[99] = ExtfFile.text(c.getTaxId(), 20);
    }
    fields[14] = ExtfFile.text("STR");
    String street = c.getStreet() == null ? "" : c.getStreet().strip();
    fields[15] =
        ExtfFile.text(c.getHouseNumber() > 0 ? street + " " + c.getHouseNumber() : street, 36);
    fields[17] = ExtfFile.text(c.getPostalCode(), 10);
    fields[18] = ExtfFile.text(c.getCity(), 30);
    fields[25] = "1";
    fields[28] = ExtfFile.text(c.getPhone(), 60);
    fields[32] = ExtfFile.text(c.getEmail(), 60);
    return List.of(fields);
  }
}

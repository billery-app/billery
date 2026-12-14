package de.billery.data;

import static de.billery.TestMoney.assertAmount;
import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class InvoiceTest {

  /**
   * {@link Invoice#copy()} must carry every field, also one added later: each instance field is set
   * to a value that differs from the default, and the copy must have the same value.
   */
  @Test
  void copyCarriesEveryField() throws IllegalAccessException {
    Invoice source = new Invoice();
    int n = 0;
    for (Field field : Invoice.class.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers())) {
        continue;
      }
      field.setAccessible(true);
      n++;
      Class<?> type = field.getType();
      if (type == int.class) {
        field.setInt(source, 1000 + n);
      } else if (type == Integer.class) {
        field.set(source, 1000 + n);
      } else if (type == String.class) {
        field.set(source, "value-" + n);
      } else if (type == BigDecimal.class) {
        field.set(source, BigDecimal.valueOf(1000 + n));
      } else if (type == BillingSnapshot.class) {
        field.set(
            source,
            new BillingSnapshot(
                BillingSnapshot.Kind.ADVANCE,
                java.util.UUID.randomUUID(),
                java.util.List.of(),
                java.util.List.of(),
                "Abschlag"));
      } else {
        fail("no test value for " + field.getName() + " of type " + type);
      }
    }

    Invoice copy = source.copy();

    assertNotSame(source, copy);
    for (Field field : Invoice.class.getDeclaredFields()) {
      if (!Modifier.isStatic(field.getModifiers())) {
        field.setAccessible(true);
        assertEquals(field.get(source), field.get(copy), field.getName());
      }
    }
  }

  /**
   * Net, tax and gross of an invoice from its net total and default rate (standard, reduced, none);
   * the per-line amounts come from {@code VatCalculator}, see its tests.
   */
  @ParameterizedTest(name = "{0} net at {1} %: tax {2}, gross {3}")
  @CsvSource({"100.00, 19, 19.00, 119.00", "50.00, 7, 3.50, 53.50", "200.00, 0, 0.00, 200.00"})
  void taxAndGrossFollowTheRate(double net, double rate, double tax, double gross) {
    Invoice invoice = new Invoice();
    invoice.setTotalPrice(bd(net));
    invoice.setTaxRate(bd(rate));

    assertAmount(net, invoice.getNetAmount(), 0.01);
    assertAmount(tax, invoice.getTaxAmount(), 0.01);
    assertAmount(gross, invoice.getGrossAmount(), 0.01);
  }

  @Test
  void clearingPaidStatusRemovesThePaymentDate() {
    Invoice invoice = new Invoice();
    invoice.setPaid(true);
    assertTrue(invoice.isPaid());
    invoice.setPaid(false);
    assertFalse(invoice.isPaid());
    assertEquals("", invoice.getPaidDate());
  }

  @Test
  public void testFormattedInvoiceNumber() {
    Invoice invoice = new Invoice();
    invoice.setId(42);

    assertEquals(
        Invoice.DRAFT_LABEL,
        invoice.getFormattedInvoiceNumber(),
        "Ein Entwurf ohne Nummer darf keine erfundene Rechnungsnummer zeigen");

    invoice.setDocumentNumber("RE-2026-007");
    assertEquals("RE-2026-007", invoice.getFormattedInvoiceNumber());
  }

  @Test
  public void testToString() {
    Invoice invoice = new Invoice();
    invoice.setId(1);
    invoice.setTotalPrice(bd(100.0));
    invoice.setTaxRate(bd(19));
    invoice.setPaid(false);
    invoice.setDocumentNumber("RE-2026-001");

    String result = invoice.toString();

    assertTrue(result.contains("RE-2026-001"), "toString sollte Rechnungsnummer enthalten");
    assertTrue(
        result.contains("119"),
        "toString sollte Bruttobetrag enthalten"); // Geändert zu "119" ohne Komma
    assertTrue(result.contains("offen"), "toString sollte Zahlungsstatus enthalten");
  }
}

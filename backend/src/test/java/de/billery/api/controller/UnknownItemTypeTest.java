package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.error.BadRequestException;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A line of an unknown kind is the client's mistake: 400 with a code, not 500. */
@TestDatabase
class UnknownItemTypeTest {

  @Test
  void anUnknownKindOfLineIsRefusedWithACode() {
    TestFixtures.saveDefaultTemplates("[]");
    int customer =
        TestWiring.customerController()
            .createCustomer(new CustomerDto(null, "A", "B", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
    var dto =
        TestFixtures.invoiceDto(customer)
            .items(
                List.of(
                    TestFixtures.line("X", BigDecimal.ONE, BigDecimal.TEN)
                        .itemType("CUSTOM_ARTICLE")
                        .build()))
            .build();

    BadRequestException refused =
        assertThrows(
            BadRequestException.class, () -> TestWiring.invoiceController().createInvoice(dto));

    assertEquals("request.itemTypeUnknown", refused.userMessage().code().code());
  }
}

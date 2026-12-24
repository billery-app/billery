package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.UserFacing;
import de.billery.db.TestDatabase;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * The preferred template of a customer (#142) must exist: a {@code preferredTemplateId} that names
 * no template is refused with a coded 4xx on create and on update, before anything is written, and
 * never ends in a foreign-key violation or a 500.
 */
@TestDatabase
class CustomerPreferredTemplateTest {

  private CustomerController customers;
  private int missing;

  @BeforeEach
  void setUp() {
    customers = TestWiring.customerController();
    int template =
        TestFixtures.saveDefaultTemplate(1, "Rechnung", TestFixtures.TOTALS_BLOCKS).getId();
    missing = template + 1000;
  }

  @Test
  void anUnknownPreferredTemplateIsRefusedOnCreate() {
    int before = TestWiring.customerRepository().findAll().size();

    assertCodedClientError(
        () ->
            customers.createCustomer(
                PresetJson.customer(base(), Map.of("preferredTemplateId", missing))));

    assertEquals(
        before, TestWiring.customerRepository().findAll().size(), "no customer was created");
  }

  @Test
  void anUnknownPreferredTemplateIsRefusedOnUpdate() {
    int id = customers.createCustomer(base()).getId();

    assertCodedClientError(
        () ->
            customers.updateCustomer(
                id, PresetJson.customer(base(), Map.of("preferredTemplateId", missing))));

    assertTrue(
        PresetJson.empty(
            PresetJson.tree(customers.getCustomer(id).getBody()), "preferredTemplateId"),
        "the customer keeps no reference to a missing template");
  }

  /** A 4xx with an error code, whichever of the 4xx exceptions carries it; never a 500. */
  private static void assertCodedClientError(Executable call) {
    RuntimeException e = assertThrows(RuntimeException.class, call);
    boolean clientError =
        e instanceof BadRequestException
            || e instanceof ApiException api && api.status().is4xxClientError();
    assertTrue(clientError, "a coded 4xx, not " + e);
    String code = ((UserFacing) e).userMessage().code().code();
    assertFalse(code == null || code.isBlank(), "the refusal carries an error code");
  }

  private static CustomerDto base() {
    return new CustomerDto(
        null,
        "Max",
        "Müller",
        "10115",
        "Berlin",
        "Lieferstraße",
        5,
        "",
        "k@example.de",
        "",
        "",
        "");
  }
}

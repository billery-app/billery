package de.billery.tour;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestWiring;
import de.billery.data.Customer;
import de.billery.data.TestDatabaseConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * {@link TourRecordAdvice}: only a successful create request of the walkthrough (POST to a create
 * endpoint, with the header) marks the record it created.
 */
class TourRecordAdviceTest {

  private TourRecords records;
  private TourRecordAdvice advice;

  @BeforeAll
  static void setup() throws Exception {
    TestDatabaseConfig.setupH2Database();
  }

  @AfterAll
  static void tearDown() {
    TestDatabaseConfig.resetDatabaseConfig();
  }

  @BeforeEach
  void fresh() throws Exception {
    TestDatabaseConfig.clearData();
    records = new TourRecords(TestWiring.settingsRepository());
    advice = new TourRecordAdvice(records);
  }

  private static Customer customer(int id) {
    Customer customer = new Customer("A", "B", "", "", "", 1, "", "", "", "");
    customer.setId(id);
    return customer;
  }

  private void answer(String method, String path, boolean header, Object body) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, path);
    if (header) {
      request.addHeader(TourRecords.HEADER, "1");
    }
    advice.beforeBodyWrite(body, null, null, null, new ServletServerHttpRequest(request), null);
  }

  @Test
  void marksTheRecordAWalkthroughCreateRequestCreated() {
    answer("POST", "/api/customers", true, customer(41));
    assertTrue(records.contains(TourRecords.Kind.CUSTOMER, 41));
  }

  @Test
  void marksNothingWithoutTheHeaderOrForOtherRequests() {
    answer("POST", "/api/customers", false, customer(42));
    answer("PUT", "/api/customers/43", true, customer(43));
    answer("POST", "/api/customers/44/something", true, customer(44));
    answer("POST", "/api/articles", true, customer(45));
    assertFalse(records.contains(TourRecords.Kind.CUSTOMER, 42));
    assertFalse(records.contains(TourRecords.Kind.CUSTOMER, 43));
    assertFalse(records.contains(TourRecords.Kind.CUSTOMER, 44));
    assertFalse(records.contains(TourRecords.Kind.ARTICLE, 45));
    assertFalse(records.contains(TourRecords.Kind.CUSTOMER, 45));
  }
}

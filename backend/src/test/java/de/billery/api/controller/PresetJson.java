package de.billery.api.controller;

import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.OwnerDto;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The customer and company presets of #142 as the SPA sends and reads them: JSON, so that the tests
 * compile against the DTOs of today and fail by assertion until the presets exist.
 *
 * <p>Fields of a customer: {@code paymentTermDays} (payment term in days, empty for the company
 * default), {@code cashDiscountPercent} / {@code cashDiscountDays} (Skonto, empty for the company
 * default), {@code discountPercent} (customer-wide discount) or {@code itemPrices} ({@code
 * [{itemType: "article"|"service", itemId, unitPrice}]}, customer prices per catalog item; the two
 * pricing modes exclude each other), {@code billingStreet}, {@code billingHouseNumber}, {@code
 * billingPostalCode}, {@code billingCity} (a different billing address) and {@code
 * preferredTemplateId}. The company data carries {@code paymentTermDays}, {@code
 * cashDiscountPercent} and {@code cashDiscountDays} as defaults.
 */
public final class PresetJson {

  /** Reads what the SPA sends; a field the DTO does not know (yet) is dropped, as by the server. */
  public static final JsonMapper JSON =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  private PresetJson() {}

  /**
   * A customer as the SPA sends it: the given customer plus preset fields.
   *
   * @param base the customer without presets
   * @param presets the preset fields by their JSON name
   * @return the DTO the controller receives
   */
  @SuppressWarnings("unchecked")
  public static CustomerDto customer(CustomerDto base, Map<String, Object> presets) {
    Map<String, Object> body = new LinkedHashMap<>(JSON.convertValue(base, Map.class));
    body.putAll(presets);
    return JSON.convertValue(body, CustomerDto.class);
  }

  /**
   * The complete company data of {@code TestFixtures.owner()} as the SPA sends it, plus presets.
   *
   * @param presets the default fields by their JSON name
   * @return the DTO the controller receives
   */
  public static OwnerDto owner(Map<String, Object> presets) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("firstName", "Erika");
    body.put("lastName", "Muster");
    body.put("companyName", "Muster & Söhne GmbH");
    body.put("companyType", "GmbH");
    body.put("postalCode", "12345");
    body.put("city", "Ort");
    body.put("street", "Weg");
    body.put("houseNumber", 1);
    body.put("phone", "030 123456");
    body.put("email", "info@example.de");
    body.put("url", "https://example.de");
    body.put("taxId", "DE123456789");
    body.put("iban", "DE02120300000000202051");
    body.put("isSmallBusiness", false);
    body.put("logoUrl", "");
    body.putAll(presets);
    return JSON.convertValue(body, OwnerDto.class);
  }

  /**
   * One customer price as the SPA sends it.
   *
   * @param itemType {@code article} or {@code service}
   * @param itemId the catalog id
   * @param unitPrice the customer's price
   * @return the JSON object
   */
  public static Map<String, Object> price(String itemType, int itemId, String unitPrice) {
    Map<String, Object> price = new LinkedHashMap<>();
    price.put("itemType", itemType);
    price.put("itemId", itemId);
    price.put("unitPrice", new BigDecimal(unitPrice));
    return price;
  }

  /**
   * Customer prices for {@code itemPrices}.
   *
   * @param prices the prices
   * @return the JSON array
   */
  @SafeVarargs
  public static List<Map<String, Object>> prices(Map<String, Object>... prices) {
    return List.of(prices);
  }

  /**
   * What the API answers, as the SPA reads it.
   *
   * @param value an entity or DTO
   * @return its JSON tree
   */
  public static JsonNode tree(Object value) {
    return JSON.valueToTree(value);
  }

  /**
   * A preset field of an answer; fails if the answer does not carry it.
   *
   * @param answer the JSON tree
   * @param field the field name
   * @return the field's node, never missing
   */
  public static JsonNode field(JsonNode answer, String field) {
    JsonNode node = answer.get(field);
    if (node == null || node.isMissingNode()) {
      throw new AssertionError("the answer has no field " + field + ": " + answer);
    }
    return node;
  }

  /**
   * Whether a preset field is empty (missing or {@code null}).
   *
   * @param answer the JSON tree
   * @param field the field name
   * @return true for no value
   */
  public static boolean empty(JsonNode answer, String field) {
    JsonNode node = answer.get(field);
    return node == null || node.isNull() || node.isMissingNode();
  }
}

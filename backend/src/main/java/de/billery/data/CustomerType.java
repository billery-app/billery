package de.billery.data;

/** Whether a customer is a person or a company (#119); stored as {@code customer.customer_type}. */
public enum CustomerType {
  /** A private person: first and last name are required. */
  PERSON,
  /** A company: the company name is required, first and last name are the contact person. */
  COMPANY;

  /**
   * Reads a stored or sent value.
   *
   * @param value {@code PERSON} or {@code COMPANY}; {@code null} or empty means {@code PERSON}
   * @return the type, or {@code null} for any other value
   */
  public static CustomerType parse(String value) {
    if (value == null || value.isBlank()) {
      return PERSON;
    }
    for (CustomerType type : values()) {
      if (type.name().equals(value.strip())) {
        return type;
      }
    }
    return null;
  }
}

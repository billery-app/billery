package de.billery.repository;

import static de.billery.db.DatabaseUtils.emptyToNull;
import static de.billery.db.DatabaseUtils.nullToEmpty;

import de.billery.data.Payment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * JDBC access to the {@code payment} table. The table is append-only: there is no update or delete
 * method on purpose (see {@link Payment}).
 */
@Repository
public class PaymentRepository extends BaseRepository {

  /** Maps a {@code payment} row; amounts are normalised to two decimals. */
  private static final RowMapper<Payment> PAYMENT_MAPPER =
      (rs, rowNum) -> {
        int reverses = rs.getInt("reverses_payment_id");
        Integer reversesPaymentId = rs.wasNull() ? null : reverses;
        return new Payment(
            rs.getInt("id"),
            rs.getInt("invoice_id"),
            rs.getDate("payment_date").toLocalDate(),
            rs.getBigDecimal("amount").setScale(2),
            nullToEmpty(rs.getString("payment_method")),
            nullToEmpty(rs.getString("reference")),
            nullToEmpty(rs.getString("notes")),
            reversesPaymentId);
      };

  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc the shared JdbcClient
   */
  public PaymentRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * Inserts a payment.
   *
   * @param payment the payment; its id is ignored
   * @return the saved payment with its generated id
   */
  public Payment save(Payment payment) {
    return run(
        "save payment",
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          jdbc.sql(
                  """
                  INSERT INTO payment (invoice_id, payment_date, amount, payment_method, reference,
                                       notes, reverses_payment_id)
                  VALUES (:invoiceId, :paymentDate, :amount, :method, :reference, :notes,
                          :reversesPaymentId)
                  """)
              .param("invoiceId", payment.invoiceId())
              .param("paymentDate", payment.paymentDate())
              .param("amount", payment.amount())
              .param("method", emptyToNull(payment.paymentMethod()))
              .param("reference", emptyToNull(payment.reference()))
              .param("notes", emptyToNull(payment.notes()))
              .param("reversesPaymentId", payment.reversesPaymentId())
              .update(keys);
          return new Payment(
              generatedId(keys),
              payment.invoiceId(),
              payment.paymentDate(),
              payment.amount(),
              payment.paymentMethod(),
              payment.reference(),
              payment.notes(),
              payment.reversesPaymentId());
        });
  }

  /**
   * Returns all payments of an invoice, reversals included, oldest first.
   *
   * @param invoiceId the invoice
   * @return the payments (empty if none)
   */
  public List<Payment> findByInvoiceId(int invoiceId) {
    return run(
        "findByInvoiceId payments",
        () ->
            jdbc.sql(
                    "SELECT * FROM payment WHERE invoice_id = :invoiceId ORDER BY payment_date, id")
                .param("invoiceId", invoiceId)
                .query(PAYMENT_MAPPER)
                .list());
  }

  /**
   * Locks the invoice row until the transaction ends ({@code SELECT ... FOR UPDATE}), so payments,
   * reversals, issuing and cancelling of one invoice run one after the other: two "Bezahlt" clicks
   * at the same time read the open amount in turn and never pay twice. Must run inside a
   * transaction.
   *
   * @param invoiceId the invoice
   */
  public void lockInvoice(int invoiceId) {
    run(
        "lockInvoice",
        () ->
            jdbc.sql("SELECT id FROM invoice WHERE id = :id FOR UPDATE")
                .param("id", invoiceId)
                .query(Integer.class)
                .list());
  }

  /**
   * Finds one payment.
   *
   * @param id the payment id
   * @return the payment, or {@code null} if it does not exist
   */
  public Payment findById(int id) {
    return run(
        "findById payment",
        () ->
            jdbc.sql("SELECT * FROM payment WHERE id = :id")
                .param("id", id)
                .query(PAYMENT_MAPPER)
                .optional()
                .orElse(null));
  }

  /**
   * Tells whether a payment has already been reversed.
   *
   * @param id the payment id
   * @return {@code true} if a reversal row points at it
   */
  public boolean isReversed(int id) {
    return run(
        "isReversed payment",
        () ->
            !jdbc.sql("SELECT 1 FROM payment WHERE reverses_payment_id = :id")
                .param("id", id)
                .query()
                .listOfRows()
                .isEmpty());
  }

  /**
   * Sums the payments of an invoice (reversals count negatively).
   *
   * @param invoiceId the invoice
   * @return the amount received so far, 0 if none
   */
  public BigDecimal sumByInvoiceId(int invoiceId) {
    return run(
        "sumByInvoiceId payments",
        () ->
            jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM payment WHERE invoice_id = :invoiceId")
                .param("invoiceId", invoiceId)
                .query(BigDecimal.class)
                .single()
                .setScale(2));
  }

  /**
   * Sums the payments of the given documents in one query (reversals count negative).
   *
   * @param invoiceIds the document ids
   * @return document id → paid amount (scale 2); documents without payments are absent
   */
  public Map<Integer, BigDecimal> sumsByInvoiceIds(Collection<Integer> invoiceIds) {
    if (invoiceIds.isEmpty()) {
      return new HashMap<>();
    }
    return run(
        "sumsByInvoiceIds payments",
        () -> {
          Map<Integer, BigDecimal> result = new HashMap<>();
          jdbc.sql(
                  "SELECT invoice_id, SUM(amount) AS paid FROM payment"
                      + " WHERE invoice_id IN (:ids) GROUP BY invoice_id")
              .param("ids", invoiceIds)
              .query(
                  rs -> {
                    result.put(rs.getInt("invoice_id"), rs.getBigDecimal("paid").setScale(2));
                  });
          return result;
        });
  }

  /**
   * A payment with what the bookkeeping needs of its invoice (the DATEV export, #73).
   *
   * @param paymentDate the date the money arrived
   * @param amount the amount; a reversal is negative
   * @param documentNumber the invoice's number (DATEV clears the open item by it)
   * @param customerId the invoice's customer
   */
  public record InvoicePayment(
      LocalDate paymentDate, BigDecimal amount, String documentNumber, int customerId) {}

  /**
   * How many payments of invoices (types 1, 4, 5) are dated in a period (the DATEV export checks it
   * before loading them).
   *
   * @param from first payment date
   * @param to last payment date
   * @return the count
   */
  public int countInvoicePaymentsBetween(LocalDate from, LocalDate to) {
    return run(
        "countInvoicePaymentsBetween payments",
        () ->
            jdbc.sql(
                    "SELECT COUNT(*) FROM payment p JOIN invoice i ON i.id = p.invoice_id"
                        + " WHERE p.payment_date BETWEEN :from AND :to"
                        + " AND i.document_type_id IN (1, 4, 5)")
                .param("from", from)
                .param("to", to)
                .query(Integer.class)
                .single());
  }

  /**
   * The payments dated in a period, of invoices (types 1, 4, 5), by date; one query.
   *
   * @param from first payment date
   * @param to last payment date
   * @return the payments with their invoice's number and customer
   */
  public List<InvoicePayment> findInvoicePaymentsBetween(LocalDate from, LocalDate to) {
    return run(
        "findInvoicePaymentsBetween payments",
        () ->
            jdbc.sql(
                    """
                    SELECT p.payment_date, p.amount, i.document_number, i.customer_id
                    FROM payment p JOIN invoice i ON i.id = p.invoice_id
                    WHERE p.payment_date BETWEEN :from AND :to AND i.document_type_id IN (1, 4, 5)
                    ORDER BY p.payment_date, p.id
                    """)
                .param("from", from)
                .param("to", to)
                .query(
                    (rs, n) ->
                        new InvoicePayment(
                            rs.getDate("payment_date").toLocalDate(),
                            rs.getBigDecimal("amount"),
                            rs.getString("document_number"),
                            rs.getInt("customer_id")))
                .list());
  }
}

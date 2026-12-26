package de.billery.repository;

import de.billery.data.BillingSnapshot;
import de.billery.data.Invoice;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Reads the complete document, including its issue-time snapshots. */
final class InvoiceRow {
  private InvoiceRow() {}

  static Invoice read(ResultSet rs, int row) throws SQLException {
    Invoice invoice = new Invoice();
    invoice.setId(rs.getInt("id"));
    invoice.setCustomerId(rs.getInt("customer_id"));
    invoice.setInvoiceDate(rs.getString("invoice_date"));
    invoice.setDueDate(rs.getString("due_date"));
    invoice.setTotalPrice(BaseRepository.decimalOrZero(rs, "total_price"));
    invoice.setTaxRate(BaseRepository.decimalOrZero(rs, "tax_rate").movePointRight(2));
    invoice.setPaidDate(rs.getString("paid_date"));
    invoice.setNotes(rs.getString("notes"));
    invoice.setDocumentNumber(rs.getString("document_number"));
    invoice.setVersion(rs.getInt("version"));
    invoice.setIsLatest(rs.getInt("is_latest"));
    invoice.setDocumentTypeId(rs.getInt("document_type_id"));
    invoice.setDocumentStatusId(rs.getInt("document_status_id"));
    invoice.setVersionGroupId(rs.getInt("version_group_id"));
    invoice.setWorkStartDate(rs.getString("work_start_date"));
    invoice.setWorkEndDate(rs.getString("work_end_date"));
    invoice.setParentInvoiceId(rs.getInt("parent_invoice_id"));
    invoice.setPeriodId(rs.getInt("period_id"));
    invoice.setConvertedToInvoiceId(rs.getInt("converted_to_invoice_id"));
    invoice.setOfferValidUntil(rs.getString("offer_valid_until"));
    invoice.setCostCalculationBasis(rs.getString("cost_calculation_basis"));
    invoice.setTermsAndConditions(rs.getString("terms_and_conditions"));
    invoice.setArchived(rs.getInt("archived"));
    invoice.setRenderedHtml(rs.getString("rendered_html"));
    int templateId = rs.getInt("template_id");
    invoice.setTemplateId(rs.wasNull() ? null : templateId);
    invoice.setCancelsInvoiceId(rs.getInt("cancels_invoice_id"));
    invoice.setTaxTreatment(rs.getString("tax_treatment"));
    invoice.setTaxExemptionReason(rs.getString("tax_exemption_reason"));
    invoice.setPartySnapshot(rs.getString("party_snapshot"));
    invoice.setBilling(BillingSnapshot.fromJson(rs.getString("billing_snapshot")));
    invoice.setCashDiscount(
        rs.getBigDecimal("cash_discount_percent"),
        rs.getObject("cash_discount_days", Integer.class));
    return invoice;
  }
}

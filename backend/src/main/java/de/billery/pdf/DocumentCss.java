package de.billery.pdf;

/**
 * The CSS of every rendered document: the base styles all templates share, and the template's own
 * CSS made safe for a {@code <style>} element of the XHTML. Out of {@link
 * TemplateBasedPdfGenerator} (#84).
 */
final class DocumentCss {

  /** The styles every document starts from; a template's CSS follows and may override them. */
  static final String BASE =
      """
        .invoice-box {
          font-family: 'Inter', system-ui, -apple-system, sans-serif;
          color: #1f2937;
          line-height: 1.5;
        }

        .invoice-box .header {
          margin-bottom: 40px;
        }

        .invoice-box .brand h1 {
          margin: 0;
          letter-spacing: -1px;
        }

        .invoice-box .brand p {
          margin: 5px 0 0 0;
          color: #6b7280;
        }

        .invoice-box .address-block {
          margin-bottom: 30px;
        }

        .invoice-box .section-title {
          font-size: 12px;
          font-weight: 700;
          text-transform: uppercase;
          color: #6b7280;
          margin-bottom: 8px;
          display: block;
        }

        .invoice-box table {
          width: 100%;
          border-collapse: collapse;
          margin-top: 20px;
        }

        .invoice-box th {
          background: #f3f4f6;
          text-align: left;
          padding: 12px;
          font-size: 13px;
          border-bottom: 2px solid #e5e7eb;
        }

        .invoice-box td {
          padding: 12px;
          border-bottom: 1px solid #f3f4f6;
          font-size: 14px;
        }

        .invoice-box .totals-container {
          display: flex;
          justify-content: flex-end;
          margin-top: 30px;
        }

        .invoice-box .totals-table {
          width: 300px;
        }

        .invoice-box .totals-table tr td:first-child {
          font-weight: 600;
          color: #6b7280;
        }

        .invoice-box .grand-total {
          font-size: 18px;
          font-weight: 800;
          color: #2563eb;
          border-top: 2px solid #2563eb;
        }

        .invoice-box .payment-block {
          margin-top: 40px;
          padding: 20px;
          background: #f9fafb;
          border-radius: 8px;
        }

        .invoice-box .payment-block h3 {
          margin: 0 0 15px 0;
          font-size: 14px;
          text-transform: uppercase;
          color: #6b7280;
        }

        .invoice-box .footer {
          margin-top: 60px;
          padding-top: 20px;
          border-top: 1px solid #eee;
          font-size: 12px;
          color: #9ca3af;
          text-align: center;
        }

        /* A4 without page margin: the template's margins are the padding of .invoice-box, as in
           the editor's preview. Outside @media print, which Flying Saucer does not apply (until
           12.2026 the PDFs were US Letter with Flying Saucer's 0.5 in page margin). */
        @page {
          size: A4;
          margin: 0;
        }

        @media print {
          .invoice-box {
            box-shadow: none;
            margin: 0;
            padding: 0;
          }
        }
        """;

  private DocumentCss() {}

  /**
   * Makes user CSS safe to embed in the XHTML {@code <style>} element: a literal {@code <} would
   * either break the XML parse or close the element and inject markup. CSS never needs a raw {@code
   * <}; the CSS escape {@code \3C} keeps the meaning inside strings.
   *
   * @param css the template's custom CSS
   * @return CSS without raw {@code <} or {@code &}
   */
  static String forStyleElement(String css) {
    if (css == null) {
      return "";
    }
    return css.replace("&", "\\26 ").replace("<", "\\3C ");
  }
}

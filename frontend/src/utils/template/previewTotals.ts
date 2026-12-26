/** VAT totals of the preview (`previewData.totalsFromInvoice`). */
export interface PreviewTotals {
  net: number
  gross: number
  groups: { ratePercent: number, net: number, tax: number }[]
  chargesVat?: boolean
  legalNote?: string
}

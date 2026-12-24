/** Only display a PNG supplied by the document preview, never a URL from a template. */
function giroImage(image?: string): string {
  return image && /^data:image\/png;base64,[A-Za-z0-9+/]+=*$/.test(image)
    ? `<img class="giro-code" src="${image}" alt="GiroCode" style="width: 30mm; height: 30mm;" />`
    : ''
}

/** Match the PDF payment row while retaining the original markup without a code. */
export function paymentBlock(details: string, source?: string): string {
  const image = giroImage(source)
  return (image ? '<table style="width: 100%; border-collapse: collapse; page-break-inside: avoid;"><tbody><tr><td style="padding: 0;">' : '')
    + details
    + (image ? `</td><td style="width: 30mm; padding: 0; vertical-align: middle;">${image}</td></tr></tbody></table>` : '')
}

/** Render a populated field after variable substitution and escaping. */
export function paymentLine(title: string, value: unknown): string {
  return value ? `<div><strong>${title}:</strong> ${value}</div>` : ''
}

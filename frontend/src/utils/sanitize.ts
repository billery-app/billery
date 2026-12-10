/**
 * Text for the HTML of the template editor's preview. Block fields are plain text: they are
 * escaped ({@link escapeBlockData}) right before a block renderer builds its HTML, which is what
 * keeps user input and customer data out of the markup (the backend escapes the same fields for
 * the PDF). The template's CSS is confined and kept inside its style element by `scopeCss.js`.
 */

/**
 * Escapes the HTML special characters of a plain-text value.
 *
 * @param text plain text (user input, customer data, ...)
 * @returns text that renders literally when inserted into HTML
 */
export function escapeHtml(text: unknown): string {
  return String(text)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

/**
 * Returns a copy of block data with every string value HTML-escaped (recursively through arrays
 * and objects; numbers and booleans are left alone). Block fields are plain text, so this must
 * run on the variable-resolved data right before a block's `render()` builds its HTML. The
 * backend PDF renderer escapes the same fields, so preview and PDF show the same text.
 *
 * @param data resolved block data
 * @returns the escaped copy, of the same shape
 */
export function escapeBlockData<T>(data: T): T {
  if (typeof data === 'string') return escapeHtml(data) as T
  if (Array.isArray(data)) return data.map(escapeBlockData) as T
  if (data && typeof data === 'object') {
    const escaped: Record<string, unknown> = {}
    for (const [key, value] of Object.entries(data)) {
      escaped[key] = escapeBlockData(value)
    }
    return escaped as T
  }
  return data
}

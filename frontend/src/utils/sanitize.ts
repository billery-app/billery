import DOMPurify from 'dompurify'

/**
 * Sanitizes HTML content to prevent XSS attacks.
 * Use this when rendering user-provided HTML.
 *
 * @param dirtyHtml the HTML content to sanitize
 * @returns the sanitized HTML, safe for rendering ('' for anything that is not a string)
 */
export function sanitizeHtml(dirtyHtml: unknown): string {
  if (!dirtyHtml || typeof dirtyHtml !== 'string') {
    return ''
  }
  return DOMPurify.sanitize(dirtyHtml, {
    ALLOWED_TAGS: [
      'p', 'br', 'span', 'div', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6',
      'strong', 'b', 'em', 'i', 'u', 'strike', 'del', 'ins',
      'table', 'thead', 'tbody', 'tr', 'th', 'td',
      'ul', 'ol', 'li',
      'a', 'img',
      'style'
    ],
    ALLOWED_ATTR: [
      'class', 'id', 'style',
      'href', 'target', 'rel',
      'src', 'alt', 'width', 'height',
      'border', 'cellpadding', 'cellspacing', 'colspan', 'rowspan'
    ],
    ALLOW_DATA_ATTR: false
  })
}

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

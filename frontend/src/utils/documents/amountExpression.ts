/**
 * Arithmetic in the quantity and price fields: "3,5 × 4,2" for a wall to paint, "2 * 45 + 15",
 * "(3 + 4,5) / 2". Numbers take a decimal comma or point; operators are + - * × x / : ÷ and
 * parentheses. A recursive-descent parser, never `eval`.
 *
 * A plain number keeps its decimals and must fit the field (`scale` places: 4 for a quantity, as
 * the database stores it; 2 for a price); a calculation is rounded half up to the field's places,
 * and the field shows the result, so nothing is rounded unseen.
 */

/** A result: the value, or why the text is not one (an i18n key under `items.amount`). */
export type AmountResult =
  | { ok: true, value: number, calculated: boolean }
  | { ok: false, error: 'invalid' | 'tooPrecise' | 'negative' | 'divisionByZero' }

const OPERATORS: Record<string, '+' | '-' | '*' | '/'> = {
  '+': '+', '-': '-', '−': '-', '*': '*', '×': '*', x: '*', X: '*', '·': '*', '/': '/', ':': '/', '÷': '/'
}

class ParseError extends Error {
  constructor(readonly reason: 'invalid' | 'divisionByZero') {
    super(reason)
  }
}

/** Splits the text into numbers, operators and parentheses; spaces are ignored. */
function tokenize(text: string): string[] {
  const tokens: string[] = []
  let i = 0
  while (i < text.length) {
    const c = text.charAt(i)
    if (c === ' ' || c === ' ') {
      i++
    } else if (/[0-9.,]/.test(c)) {
      let j = i
      while (j < text.length && /[0-9.,]/.test(text.charAt(j))) j++
      tokens.push(text.slice(i, j))
      i = j
    } else if (c in OPERATORS || c === '(' || c === ')') {
      tokens.push(c)
      i++
    } else {
      throw new ParseError('invalid')
    }
  }
  return tokens
}

/** "3,5" / "3.5" / "12": one decimal separator at most, digits on both sides. */
function parseNumber(token: string): { value: number, places: number } {
  const match = /^(\d+)(?:[.,](\d+))?$/.exec(token)
  if (!match) throw new ParseError('invalid')
  const places = match[2]?.length ?? 0
  return { value: Number(`${match[1]}.${match[2] ?? '0'}`), places }
}

class Parser {
  private position = 0

  constructor(private readonly tokens: string[]) {}

  parse(): number {
    const value = this.sum()
    if (this.position !== this.tokens.length) throw new ParseError('invalid')
    return value
  }

  private peek(): string | undefined {
    return this.tokens[this.position]
  }

  private sum(): number {
    let value = this.product()
    for (let op = OPERATORS[this.peek() ?? '']; op === '+' || op === '-'; op = OPERATORS[this.peek() ?? '']) {
      this.position++
      const right = this.product()
      value = op === '+' ? value + right : value - right
    }
    return value
  }

  private product(): number {
    let value = this.factor()
    for (let op = OPERATORS[this.peek() ?? '']; op === '*' || op === '/'; op = OPERATORS[this.peek() ?? '']) {
      this.position++
      const right = this.factor()
      if (op === '/' && right === 0) throw new ParseError('divisionByZero')
      value = op === '*' ? value * right : value / right
    }
    return value
  }

  private factor(): number {
    const token = this.peek()
    if (token === undefined) throw new ParseError('invalid')
    this.position++
    if (OPERATORS[token] === '-') return -this.factor()
    if (OPERATORS[token] === '+') return this.factor()
    if (token === '(') {
      const value = this.sum()
      if (this.peek() !== ')') throw new ParseError('invalid')
      this.position++
      return value
    }
    return parseNumber(token).value
  }
}

/**
 * Rounds half up (away from zero) to `scale` places on the decimal text, not the binary value:
 * 2,01 / 2 is 1,005 and becomes 1,01 (binary 1.005 is 1.00499…). toPrecision(15) drops the noise
 * of the arithmetic (3,5 × 4,2 = 14.700000000000001).
 */
function roundTo(value: number, scale: number): number {
  const sign = value < 0 ? -1 : 1
  const text = String(Number(Math.abs(value).toPrecision(15)))
  const match = /^(\d+)(?:\.(\d+))?$/.exec(text)
  if (!match) return value // exponent notation: far beyond any amount, refused by the server
  const fraction = (match[2] ?? '').padEnd(scale + 1, '0')
  let units = BigInt(`${match[1]}${fraction.slice(0, scale)}`)
  if (Number(fraction.charAt(scale)) >= 5) units += 1n
  return sign * Number(units) / 10 ** scale
}

/**
 * Reads a quantity or a price as the user typed it.
 * @param text - the field's text, e.g. "3,5 × 4,2"
 * @param scale - places the field keeps: 4 for a quantity, 2 for a price
 * @returns the value, or the reason it is none; an empty text is no value (`invalid`)
 */
export function evaluateAmount(text: string, scale: number): AmountResult {
  const trimmed = text.trim()
  try {
    const tokens = tokenize(trimmed)
    if (tokens.length === 0) return { ok: false, error: 'invalid' }
    if (tokens.length === 1) {
      const { value, places } = parseNumber(tokens[0] ?? '')
      if (places > scale) return { ok: false, error: 'tooPrecise' }
      return { ok: true, value, calculated: false }
    }
    const value = roundTo(new Parser(tokens).parse(), scale)
    if (!Number.isFinite(value)) return { ok: false, error: 'invalid' }
    if (value < 0) return { ok: false, error: 'negative' }
    return { ok: true, value, calculated: true }
  } catch (error) {
    if (error instanceof ParseError) return { ok: false, error: error.reason }
    throw error
  }
}

/** A stored value as the field shows it: decimal comma, no trailing zeros ("3,5", "45"). */
export function formatAmount(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === '') return ''
  const number = Number(value)
  return Number.isFinite(number) ? String(number).replace('.', ',') : String(value)
}

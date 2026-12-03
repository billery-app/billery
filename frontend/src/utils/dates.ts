/**
 * Today as `YYYY-MM-DD` in the user's time zone. `new Date().toISOString()` gives the UTC day,
 * which is yesterday between midnight and 1 or 2 a.m. in Germany: a payment recorded then would
 * carry the wrong date.
 * @param now the moment (tests pass one)
 */
export function localToday(now: Date = new Date()): string {
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

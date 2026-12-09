/** A practically unique id for client-side keys (`id_<time>_<random>`), never sent as a database id. */
export function generateId(): string {
  return 'id_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 11)
}

/**
 * Calls `fn` only after `delay` ms without a further call, with the last arguments and the `this`
 * of that call (a regular function on purpose: an arrow function would pass the module's
 * `undefined`).
 *
 * @param fn the function to delay
 * @param delay the quiet time in milliseconds
 * @returns the debounced function
 */
// eslint-disable-next-line @typescript-eslint/no-explicit-any -- any function signature is debounced
export function debounce<F extends (...args: any[]) => void>(
  fn: F,
  delay = 300
): (this: unknown, ...args: Parameters<F>) => void {
  let timeoutId: ReturnType<typeof setTimeout> | undefined
  return function (this: unknown, ...args: Parameters<F>) {
    clearTimeout(timeoutId)
    timeoutId = setTimeout(() => fn.apply(this, args), delay)
  }
}

/**
 * A deep copy of JSON data (no dates, functions or cycles).
 *
 * @param obj the value to copy
 * @returns the copy
 */
export function deepClone<T>(obj: T): T {
  return JSON.parse(JSON.stringify(obj)) as T
}

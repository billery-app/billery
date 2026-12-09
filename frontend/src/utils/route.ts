import type { LocationQueryValue } from 'vue-router'

/**
 * Reading the router's address parameters with a type: vue-router types a query value as
 * `string | null | (string | null)[]` (`?a=1&a=2` repeats a key), which every reader of a single
 * value has to narrow (#39).
 */

/** A query or path parameter as the router hands it over. */
export type RouteParamValue = LocationQueryValue | LocationQueryValue[] | undefined

/**
 * The single value of a query or path parameter: the first one if the key repeats.
 *
 * @param value the parameter
 * @returns the value, or '' when it is missing
 */
export function param(value: RouteParamValue): string {
  const first = Array.isArray(value) ? value[0] : value
  return first ?? ''
}

/**
 * A numeric parameter (an id, a year).
 *
 * @param value the parameter
 * @returns the number, or null when it is missing or not a number
 */
export function numberParam(value: RouteParamValue): number | null {
  const number = parseInt(param(value), 10)
  return Number.isNaN(number) ? null : number
}

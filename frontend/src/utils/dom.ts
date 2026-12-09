/**
 * Typed access to the form field an event came from, for templates: `$event.target` is only an
 * `EventTarget` to the type checker, which has no `value` or `checked` (#39).
 */

/**
 * @param event an `input` / `change` event of an input, select or textarea
 * @returns the field's value
 */
export function inputValue(event: Event): string {
  return (event.target as HTMLInputElement).value
}

/**
 * @param event a `change` event of a checkbox
 * @returns whether it is checked
 */
export function inputChecked(event: Event): boolean {
  return (event.target as HTMLInputElement).checked
}

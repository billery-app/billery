/**
 * Edits of the line-item tree of the document form (#84). The tree (`form.items` of
 * `DocumentModal`, lines with `children` for sub-items) is one reactive structure; a row
 * (`editor/InvoiceItemRow.vue`) changes its line and its siblings through these functions instead
 * of writing into its props in many places. Copying the tree on every keystroke would gain nothing
 * and lose the in-place reactivity the form relies on.
 */

import { lineTotal } from './money.ts'

/** A line of the document form: its fields, and its sub-items. */
export interface TreeItem {
  id?: number | null
  _key?: string
  parentItemId?: number | null
  children?: TreeItem[]
  [field: string]: unknown
}

/** Sets one field of a line (name, description, quantity, unit, price, VAT rate). */
export function setItemField(item: TreeItem, field: string, value: unknown): void {
  item[field] = value
}

/** Appends a sub-item, with its key and the id of its parent line. */
export function addChildItem(parent: TreeItem, child: TreeItem, key: string): void {
  child._key = key
  child.parentItemId = parent.id || null
  if (!parent.children) parent.children = []
  parent.children.push(child)
}

/** Inserts a line right after the one at `index` (a suggestion taken over). */
export function insertItemAfter<T>(siblings: T[], index: number, line: T): void {
  siblings.splice(index + 1, 0, line)
}

/** Removes the line at `index`, with its sub-items. */
export function removeItemAt<T>(siblings: T[], index: number): void {
  siblings.splice(index, 1)
}

/** What `v-model.number` stores: the number when the text is one, the text otherwise ('' stays ''). */
export function numberOrText(text: string): number | string {
  const number = parseFloat(text)
  return Number.isNaN(number) ? text : number
}

/** A line's total as the server stores it (`money.ts`: exact, half up, Prüfbericht F4). */
export function lineTotalOf(item: TreeItem): number {
  return lineTotal(item.quantity as number | string | null | undefined, item.unitPrice as number | string | null | undefined)
}

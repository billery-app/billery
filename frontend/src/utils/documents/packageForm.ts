/**
 * The edit form of a service package (#143) in the catalog: a package as the form edits it and back.
 * A line names its catalog entry as `article:<id>` / `service:<id>` (one select over both), or is a
 * note (`custom`, sub-lines only). An empty price means "the catalog price at insertion".
 */
import type { PackageLineLike } from './packageLines.ts'
import { newItemKey } from './formItems.ts'

/** A line of the form, with its sub-lines. */
export interface PackageFormLine {
  key: string
  ref: string
  note: string
  quantity: number | ''
  unitPrice: number | ''
  children: PackageFormLine[]
}

/** The whole form. */
export interface PackageForm {
  id?: number
  name: string
  description: string
  lines: PackageFormLine[]
}

/** A package as the API takes it. */
export interface PackageInput {
  id?: number
  name: string
  description: string | null
  lines: PackageLineLike[]
}

/** A new, empty line (a top-level one starts without catalog entry, a sub-line as a note). */
export function emptyLine(sub = false): PackageFormLine {
  return { key: newItemKey(), ref: sub ? 'custom' : '', note: '', quantity: 1, unitPrice: '', children: [] }
}

/** The form of a stored package, or of a new one with one empty line. */
export function packageToForm(pkg?: { id?: number, name?: string, description?: string | null, lines?: PackageLineLike[] }): PackageForm {
  if (!pkg) return { name: '', description: '', lines: [emptyLine()] }
  return {
    id: pkg.id,
    name: pkg.name ?? '',
    description: pkg.description ?? '',
    lines: (pkg.lines ?? []).map(lineToForm)
  }
}

function lineToForm(line: PackageLineLike): PackageFormLine {
  const kind = (line.itemType ?? '').toLowerCase()
  return {
    key: newItemKey(),
    ref: kind === 'custom' ? 'custom' : `${kind}:${line.itemId}`,
    note: line.note ?? '',
    quantity: line.quantity === null || line.quantity === undefined ? 1 : Number(line.quantity),
    unitPrice: line.unitPrice === null || line.unitPrice === undefined ? '' : Number(line.unitPrice),
    children: (line.children ?? []).map(lineToForm)
  }
}

/** The form as the API takes it; lines without a chosen entry are left out. */
export function formToPackage(form: PackageForm): PackageInput {
  return {
    ...(form.id ? { id: form.id } : {}),
    name: form.name.trim(),
    description: form.description.trim() || null,
    lines: form.lines.filter(line => line.ref).map(formToLine)
  }
}

function formToLine(line: PackageFormLine): PackageLineLike {
  if (line.ref === 'custom') {
    return { itemType: 'custom', note: line.note.trim(), children: [] }
  }
  const [itemType, id] = line.ref.split(':')
  return {
    itemType,
    itemId: Number(id),
    quantity: line.quantity === '' ? 0 : line.quantity,
    unitPrice: line.unitPrice === '' ? null : line.unitPrice,
    children: line.children.filter(child => child.ref).map(formToLine)
  }
}

/**
 * Sets one field of a form line in place (the form edits one reactive tree, like the document
 * form's `setItemField`). A number field takes the input's text: empty stays empty.
 */
export function setLineField(line: PackageFormLine, field: 'ref' | 'note' | 'quantity' | 'unitPrice', text: string): void {
  if (field === 'quantity' || field === 'unitPrice') {
    line[field] = text.trim() === '' ? '' : Number(text)
  } else {
    line[field] = text
  }
}

/** Appends a sub-line (a note until an entry is chosen). */
export function addSubLine(line: PackageFormLine): void {
  line.children.push(emptyLine(true))
}

/** Removes the line at `index` of `lines`, with its sub-lines. */
export function removeLineAt(lines: PackageFormLine[], index: number): void {
  lines.splice(index, 1)
}

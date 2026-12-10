import type { Block, RenderContext } from './blockRegistry.ts'
import { documentTitle, getBlockByType } from './blockRegistry.ts'
import { clone, composePageHtml, createDefaultBlocks, normalizeBlocks, serializeBlocks } from './blockModel.ts'
import { TEMPLATE_BASE_CSS } from './templateBaseCss.js'
import { escapeBlockData } from '../sanitize.ts'
import { INVOICE } from '../../data/documentTypes.ts'

/**
 * The template editor's form and what it sends to the server (out of `TemplateEditor`, #84).
 * `blocks` is an array whose order is the block order; `order` is written only into the payload.
 */

/** What the editor edits. */
export interface TemplateForm {
  name: string
  documentTypeId: number
  isDefault: boolean
  /** A copy for one document (per-document layout): type and "default" do not apply. */
  documentSpecific: boolean
  marginTopMm: number
  marginBottomMm: number
  marginLeftMm: number
  marginRightMm: number
  /** The template's own CSS (`cssContent`). */
  globalCss: string
  blocks: Block[]
}

/** A stored template or a preset, as the editor receives it. */
export interface TemplateSource {
  id?: number | null
  name?: string | null
  documentTypeId?: number | null
  isDefault?: boolean | null
  documentSpecific?: boolean | null
  marginTopMm?: number | null
  marginBottomMm?: number | null
  marginLeftMm?: number | null
  marginRightMm?: number | null
  cssContent?: string | null
  blocks?: string | unknown[] | null
}

/** The `InvoiceTemplateDto` the editor saves (and sends to the PDF preview). */
export interface TemplatePayload extends Omit<TemplateForm, 'globalCss' | 'blocks'> {
  cssContent: string
  htmlContent: string
  /** The blocks as JSON, each with its `order`. */
  blocks: string
}

/**
 * The form for a template; without blocks (a new template) it starts with the default blocks and
 * the document type's title.
 *
 * @param source the template to edit or a preset, or null for an empty invoice template
 * @returns the form
 */
export function formFromTemplate(source: TemplateSource | null): TemplateForm {
  // `??` keeps a stored 0 mm margin (`||` turned it into the default).
  const form: TemplateForm = {
    name: source?.name || '',
    documentTypeId: source?.documentTypeId || INVOICE,
    isDefault: !!source?.isDefault,
    documentSpecific: !!source?.documentSpecific,
    marginTopMm: source?.marginTopMm ?? 15,
    marginBottomMm: source?.marginBottomMm ?? 15,
    marginLeftMm: source?.marginLeftMm ?? 15,
    marginRightMm: source?.marginRightMm ?? 15,
    globalCss: source?.cssContent || '',
    blocks: source ? normalizeBlocks(source.blocks) : []
  }
  if (form.blocks.length === 0) {
    form.blocks = createDefaultBlocks()
    const meta = form.blocks.find(b => b.type === 'invoice-meta')
    if (meta) meta.data.invoiceTitle = documentTitle(form.documentTypeId)
  }
  return form
}

/**
 * HTML of the template with placeholders kept, stored in the legacy column `htmlContent`. Nothing
 * reads it: the PDF renders the blocks, and the DOCX/ODT exchange (`documentExchange.ts`) works
 * from the blocks too.
 *
 * @param form the template
 * @returns the HTML
 */
export function renderedHtml(form: TemplateForm): string {
  const css = TEMPLATE_BASE_CSS + (form.globalCss || '')
  // no totals: the totals block prints zeros, as `ctx.totals || …` does for a missing value
  const ctx: RenderContext = { variables: {}, items: [], documentTypeId: form.documentTypeId }
  const body = composePageHtml(form.blocks, block => {
    const type = getBlockByType(block.type)
    return type ? type.render(escapeBlockData(block.data || {}), block.config || {}, ctx) : ''
  })
  const padding = `${form.marginTopMm}mm ${form.marginRightMm}mm ${form.marginBottomMm}mm ${form.marginLeftMm}mm`
  return `<style>${css.replace(/<\/style/gi, '<\\/style')}</style><div class="invoice-box" style="padding: ${padding};">${body}</div>`
}

/**
 * @param form the template
 * @returns what the server stores (or renders for the PDF preview)
 */
export function templatePayload(form: TemplateForm): TemplatePayload {
  const { globalCss, blocks, ...rest } = clone(form)
  return {
    ...rest,
    cssContent: globalCss || '',
    htmlContent: renderedHtml(form),
    blocks: JSON.stringify(serializeBlocks(blocks))
  }
}

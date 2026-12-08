import templateAPI from '../services/api/templateService.js'
import { normalizeBlocks, serializeBlocks } from './template/blockModel.ts'
import type { Block } from './template/blockRegistry.ts'
import { applyLogo } from './template/designActions.js'

/**
 * The company logo of the company data (#94) copied into the document templates: the header of
 * every default template (one per document type) gets it, exactly as the editor's Design → Logo
 * does (`applyLogo`, a header block is added where there is none). Never document-specific
 * templates, and only on the user's request: a template is never changed by editing the company
 * data alone. Issued documents keep their frozen HTML.
 */

/** The part of the template service this needs (tests replace it). */
export interface TemplateApi {
  getTemplates(): Promise<{ data: Array<{ id: number, isDefault?: boolean, documentSpecific?: boolean }> }>
  getTemplate(id: number): Promise<{ data: Record<string, unknown> & { blocks?: string } }>
  updateTemplate(id: number, template: Record<string, unknown>): Promise<unknown>
}

/**
 * Sets the logo in every default template.
 * @param url - the logo's address ('' removes it)
 * @param api - the template service
 * @returns how many templates were changed
 */
export async function applyLogoToDefaultTemplates(url: string, api: TemplateApi = templateAPI as TemplateApi): Promise<number> {
  const { data: templates } = await api.getTemplates()
  const defaults = templates.filter(template => template.isDefault && !template.documentSpecific)
  for (const { id } of defaults) {
    // the whole stored template goes back unchanged but for its blocks (PUT replaces every field)
    const { data: template } = await api.getTemplate(id)
    // applyLogo is JavaScript (designActions.js) and types its blocks as Object[]
    const blocks = applyLogo(normalizeBlocks(template.blocks), url) as Block[]
    await api.updateTemplate(id, { ...template, blocks: JSON.stringify(serializeBlocks(blocks)) })
  }
  return defaults.length
}

import { computed, type Ref } from 'vue'
import { blockDisplayName } from '../../utils/template/blockRegistry.ts'
import { layoutRows } from '../../utils/template/blockModel.ts'
import { buildPreviewContext, type LiveData } from '../../utils/template/previewData.ts'
import { renderBlockPreview } from '../../utils/template/renderBlockPreview.js'
import { scopeCss, styleElement } from '../../utils/template/scopeCss.js'
import { TEMPLATE_BASE_CSS } from '../../utils/template/templateBaseCss.js'
import type { TemplateForm } from '../../utils/template/templateForm.ts'
import type { Owner } from '../../api/types.js'

/** Selector the preview CSS is confined to (see `scopeCss`). */
const PREVIEW_SCOPE = '.template-editor .invoice-box'

/**
 * What the template editor's page shows (out of `TemplateEditor`, #84): every block rendered with
 * its registry `render()` from a preview context (sample document, then the company data, then the
 * real document when there is one and "Dieses Dokument" is chosen), arranged in rows like the PDF
 * (two half-width blocks share one), with the template's CSS confined to the page and its margins.
 * The stored blocks are never changed with preview data.
 *
 * @param form the editor's form
 * @param owner the company data, or null for the sample company
 * @param liveData the real document of a per-document layout, or null
 * @param previewMode with a real document: its data ('live') or sample data
 * @returns the preview context (for the variables of the settings panel) and the page's parts
 */
export function useTemplatePreview(
  form: Ref<TemplateForm>,
  owner: Ref<Owner | null>,
  liveData: () => LiveData | null | undefined,
  previewMode: Ref<'live' | 'sample'>
) {
  const previewContext = computed(() =>
    buildPreviewContext({
      owner: owner.value,
      blocks: form.value.blocks,
      liveData: liveData() && previewMode.value === 'live' ? liveData() : null,
      documentTypeId: form.value.documentTypeId
    })
  )

  /** Page rows, each with its blocks' name, preview HTML and position in the list. */
  const previewRows = computed(() => {
    const blocks = form.value.blocks
    const rendered = blocks.map(block => ({
      block,
      name: blockDisplayName(block),
      html: renderBlockPreview(block, previewContext.value) as string
    }))
    return layoutRows(blocks).map(row => ({
      half: row.half,
      items: row.items.map(({ index }) => ({ item: rendered[index]!, index }))
    }))
  })

  const previewStyleTag = computed(() =>
    styleElement(scopeCss(TEMPLATE_BASE_CSS + '\n' + (form.value.globalCss || ''), PREVIEW_SCOPE))
  )

  const previewMarginStyle = computed(() => {
    const m = form.value
    return { padding: `${m.marginTopMm}mm ${m.marginRightMm}mm ${m.marginBottomMm}mm ${m.marginLeftMm}mm` }
  })

  return { previewContext, previewRows, previewStyleTag, previewMarginStyle }
}

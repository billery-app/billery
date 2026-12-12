/**
 * Templates and word processors (DOCX / ODT). The export (`POST /api/templates/{id}/export`) lays
 * the template out like its PDF and marks every text field with a bookmark; the backend needs the
 * text fields of each block type for that, which the block registry knows (`exportTextFields`).
 * Importing such a file (`POST /api/documents/import`, `template` in the answer) gives the blocks
 * as exported and the edited text of every field (`templateFromFile`).
 *
 * Any other file (a letter from Word) comes back as sections (`{ heading, paragraphs }`), which are
 * applied to the blocks of a style preset: a heading that names a block ("Kopfzeile", "Hinweise",
 * German in every interface language) maps its "Label: Wert" lines into that block's fields. A line that names no field, and
 * every section whose heading is no block (an ordinary letter from Word), becomes free text, which
 * goes into the notes block ("Hinweise") before its `{{notizen}}`.
 */
import { BLOCK_TYPES, blockExchangeName, getBlockByType, type Block, type FieldDefinition } from '../template/blockRegistry.ts'
import type { DocumentSection } from '../../api/types.js'
import { clone, createBlock } from '../template/blockModel.ts'

/** Field kinds that hold text the exchange carries; images, selects and columns stay in Billery. */
const TEXT_KINDS: ReadonlySet<string> = new Set(['text', 'multiline'])

/** The text fields of a block type, in the order of the registry. */
function textFields(type: string): FieldDefinition[] {
  const blockType = getBlockByType(type)
  return blockType ? (blockType.fields || []).filter(field => TEXT_KINDS.has(field.kind)) : []
}

/** "Text:" and "text" both match the label "Text". */
function normalize(text: unknown): string {
  return String(text ?? '').trim().replace(/:$/, '').trim().toLowerCase()
}


/** The text fields of every block type, as the template export sends them (they become bookmarks). */
export function exportTextFields(): Record<string, string[]> {
  return Object.fromEntries(BLOCK_TYPES.map(type => [type.type, textFields(type.type).map(field => field.key)]))
}

/** A template read back from a file of the template export (`ImportedTemplate` of the backend). */
export interface ImportedTemplate {
  documentTypeId: number
  marginTopMm: number
  marginRightMm: number
  marginBottomMm: number
  marginLeftMm: number
  cssContent?: string | null
  blocks: string
  fields?: Record<string, string>
}

/**
 * The template of an exported file as a new template: the blocks as exported, every text field
 * with the text as edited in the word processor (`"3.companyName"` → block 3, field
 * `companyName`; a key that names no text field of that block is ignored).
 * @param file - `template` of `POST /api/documents/import`
 * @param name - the new template's name
 */
export function templateFromFile(file: ImportedTemplate, name: string) {
  const parsed: unknown = JSON.parse(file.blocks || '[]')
  const blocks = (Array.isArray(parsed) ? parsed : []) as Block[]
  for (const [ref, value] of Object.entries(file.fields || {})) {
    const [index, key] = ref.split('.')
    const block = blocks[Number(index)]
    if (block && textFields(block.type).some(field => field.key === key)) {
      block.data = { ...(block.data || {}), [key]: value }
    }
  }
  return {
    name,
    documentTypeId: file.documentTypeId,
    isDefault: false,
    documentSpecific: false,
    marginTopMm: file.marginTopMm,
    marginRightMm: file.marginRightMm,
    marginBottomMm: file.marginBottomMm,
    marginLeftMm: file.marginLeftMm,
    cssContent: file.cssContent || '',
    blocks
  }
}

/**
 * Applies imported sections to the blocks of a preset.
 * @param presetBlocks - the blocks the new template starts with (not changed)
 * @param sections - from `POST /api/documents/import` (heading and paragraphs may be missing)
 * @returns the new blocks, how many fields were filled and how many lines went into the notes as
 *   free text
 */
export function applySections(presetBlocks: Block[], sections: DocumentSection[] | null | undefined): { blocks: Block[], fields: number, freeText: number } {
  const blocks = clone(presetBlocks)
  const free: string[] = []
  let fields = 0

  for (const section of sections || []) {
    const paragraphs = (section.paragraphs || []).filter(line => String(line).trim())
    const block = findBlock(blocks, section.heading)
    if (!block) {
      if (section.heading && String(section.heading).trim()) free.push(String(section.heading).trim())
      free.push(...paragraphs)
      continue
    }
    const known = textFields(block.type)
    const filled = new Set<string>()
    let current: FieldDefinition | null = null
    for (const line of paragraphs) {
      const labelled = matchField(known, line)
      if (labelled) {
        current = labelled.field
        // The first line of a field replaces the preset's value; the file is the user's text.
        block.data[current.key] = labelled.value
        filled.add(current.key)
      } else if (current && current.kind === 'multiline') {
        block.data[current.key] = block.data[current.key] ? `${block.data[current.key]}\n${line}` : line
      } else {
        free.push(line)
      }
    }
    fields += filled.size
  }

  if (free.length) addFreeText(blocks, free)
  return { blocks, fields, freeText: free.length }
}

/** The block a heading names: "Hinweise", "hinweise:", "Hinweise (2)" for the second one. */
function findBlock(blocks: Block[], heading: string | null | undefined): Block | null {
  if (!heading) return null
  const match = /^(.*?)(?:\s*\((\d+)\))?$/.exec(String(heading).trim()) as RegExpExecArray
  const name = normalize(match[1])
  const occurrence = Number(match[2] || 1)
  let count = 0
  for (const block of blocks) {
    if (normalize(blockExchangeName(block)) === name || normalize(getBlockByType(block.type)?.exchangeName) === name) {
      count += 1
      if (count === occurrence) return block
    }
  }
  return createMissingBlock(blocks, name)
}

/** A new block of a registered type (`createBlock` answers null only for an unknown type). */
function newBlock(type: string, extraData?: Record<string, unknown>): Block {
  const block = createBlock(type, extraData)
  if (!block) throw new Error(`unknown block type ${type}`)
  return block
}

/** A block the file names but the preset lacks (an address block, notes …) is added before the footer. */
function createMissingBlock(blocks: Block[], name: string): Block | null {
  for (const type of BLOCK_TYPES) {
    if (type.type === 'address') {
      for (const role of ['sender', 'receiver']) {
        const block = newBlock('address', { role })
        if (normalize(blockExchangeName(block)) === name) return insertBeforeFooter(blocks, block)
      }
    } else if (normalize(type.exchangeName) === name && textFields(type.type).length) {
      return insertBeforeFooter(blocks, newBlock(type.type))
    }
  }
  return null
}

function insertBeforeFooter(blocks: Block[], block: Block): Block {
  const footer = blocks.findIndex(b => b.type === 'footer')
  blocks.splice(footer === -1 ? blocks.length : footer, 0, block)
  return block
}

/** "Label: value" for one of the block's fields, or null. */
function matchField(fields: FieldDefinition[], line: string): { field: FieldDefinition, value: string } | null {
  const colon = line.indexOf(':')
  if (colon <= 0) return null
  const label = normalize(line.slice(0, colon))
  const field = fields.find(f => normalize(f.exchangeLabel) === label)
  return field ? { field, value: line.slice(colon + 1).trim() } : null
}

/**
 * Free text goes into the notes block before its `{{notizen}}` (the document's own notes keep
 * printing); a template without notes block gets one before the footer.
 */
function addFreeText(blocks: Block[], lines: string[]): void {
  let notes = blocks.find(b => b.type === 'notes')
  if (!notes) notes = insertBeforeFooter(blocks, newBlock('notes'))
  const text = lines.join('\n')
  const existing = String(notes.data.content || '').trim()
  notes.data.content = existing ? `${text}\n\n${existing}` : text
}

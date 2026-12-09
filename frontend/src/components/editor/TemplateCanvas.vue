<template>
  <main id="template-editor-preview" class="preview-pane" data-tour="editor-preview" role="tabpanel" :aria-label="$t('editor.preview')" tabindex="-1">
    <PreviewToolbar
      :tools-open="toolsOpen"
      :has-live-data="hasLiveData"
      :preview-mode="previewMode"
      :has-owner="hasOwner"
      :zoom="zoom"
      @update:tools-open="emit('update:toolsOpen', $event)"
      @update:preview-mode="emit('update:previewMode', $event)"
      @zoom="zoomBy"
      @fit="fitZoom"
    />

    <div
      ref="container"
      class="preview-container"
      :class="{ 'drag-over': dropIndex !== null }"
      @dragover.prevent="onSheetDragOver"
      @dragleave="onSheetDragLeave"
      @drop.prevent="onSheetDrop"
      @click.self="emit('deselect')"
    >
      <div class="sheet-zoom" :style="{ zoom }">
        <div class="sheet" @click.self="emit('deselect')">
          <!-- eslint-disable vue/no-v-html -- reviewed, see the nosemgrep reason below -->
          <!-- nosemgrep: javascript.vue.security.audit.xss.templates.avoid-v-html.avoid-v-html -- scoped template CSS (scopeCss strips @import and remote url(); styleElement keeps it inside the style element) -->
          <div v-html="styleTag"></div>
          <!-- eslint-enable vue/no-v-html -->
          <div class="invoice-box" :style="marginStyle" @click.self="emit('deselect')">
            <div
              v-for="row in rows"
              :key="row.items[0]?.item.block.id"
              class="preview-row"
              :class="{ half: row.half }"
            >
              <CanvasBlock
                v-for="{ item, index } in row.items"
                :key="item.block.id"
                :name="item.name"
                :html="item.html"
                :index="index"
                :last="index === blockCount - 1"
                :selected="selectedBlockId === item.block.id"
                :has-issue="issueBlockIds.has(item.block.id)"
                :drop-before="dropIndex === index"
                :drop-after="dropIndex === index + 1 && index === blockCount - 1"
                @select="emit('select', item.block.id)"
                @move="(from: number, to: number) => emit('move', from, to)"
                @duplicate="emit('duplicate')"
                @remove="emit('remove', item.block.id)"
                @dragstart="onBlockDragStart($event, index, item.name)"
                @dragend="dropIndex = null"
              />
              <div v-if="row.half && row.items.length === 1" class="half-filler"></div>
            </div>

            <div v-if="blockCount === 0" class="empty-preview">
              <p>{{ $t('editor.empty') }}</p>
            </div>
          </div>
        </div>
      </div>
    </div>

    <IssuesBar :issues="issues" @select="emit('select', $event)" />
  </main>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import CanvasBlock from './CanvasBlock.vue'
import { useSheetDrop } from './useSheetDrop.ts'
import PreviewToolbar from './PreviewToolbar.vue'
import IssuesBar, { type CanvasIssue } from './IssuesBar.vue'

/**
 * The page of the template editor (out of `TemplateEditor`, #84): the blocks as the PDF will show
 * them, in rows (two half-width blocks share one), on an A4 sheet with the template's margins and
 * scoped CSS. A click selects a block (its settings open beside the page), the arrows and buttons
 * on the selected block move, duplicate or remove it, and blocks are dragged within the page or
 * dropped in from the block library. The zoom follows the pane's width until the user zooms.
 * The toolbar above ({@link PreviewToolbar}) and the problems below ({@link IssuesBar}) are their
 * own components.
 *
 * The editor owns the blocks: this component only reports what the user did.
 */

/** Width of an A4 page in CSS pixels (210 mm at 96 dpi). */
const A4_WIDTH_PX = 793.7

/** One rendered block of a row: its preview HTML, name and position in the block list. */
export interface CanvasItem {
  item: { block: { id: string }; name: string; html: string }
  index: number
}

const props = defineProps<{
  /** The page rows (`layoutRows`), each with its rendered blocks. */
  rows: { half: boolean; items: CanvasItem[] }[]
  /** The scoped template CSS as a `<style>` element. */
  styleTag: string
  /** The page margins as CSS padding. */
  marginStyle: Record<string, string>
  selectedBlockId: string | null
  /** Blocks that have a problem (marked on the page). */
  issueBlockIds: Set<string>
  issues: CanvasIssue[]
  blockCount: number
  /** Whether the design and block tools are open beside the page (wide screens). */
  toolsOpen: boolean
  /** Whether the editor has a real document to preview (per-document layout). */
  hasLiveData: boolean
  /** With a real document: its data ('live') or sample data. */
  previewMode: 'live' | 'sample'
  /** Whether the preview shows the company's data rather than a sample company. */
  hasOwner: boolean
}>()

const emit = defineEmits<{
  'update:toolsOpen': [open: boolean]
  'update:previewMode': [mode: 'live' | 'sample']
  select: [id: string]
  deselect: []
  move: [from: number, to: number]
  duplicate: []
  remove: [id: string]
  /** A block type dropped in from the library at a position. */
  add: [type: string, index: number]
}>()

const container = ref<HTMLElement | null>(null)
const zoom = ref(0.7)
/** 'fit' follows the pane's width (panel opened, window resized) until the user zooms. */
const zoomMode = ref<'fit' | 'manual'>('fit')
const { dropIndex, onBlockDragStart, onSheetDragOver, onSheetDragLeave, onSheetDrop } = useSheetDrop(
  container,
  () => props.blockCount,
  {
    move: (from, to) => emit('move', from, to),
    add: (type, index) => emit('add', type, index)
  }
)
let resizeObserver: ResizeObserver | null = null

function zoomBy(delta: number): void {
  zoomMode.value = 'manual'
  zoom.value = Math.round(Math.min(1.5, Math.max(0.3, zoom.value + delta)) * 10) / 10
}

/** Fits the page to the pane's width (at most 100 %) and keeps following it. */
function fitZoom(): void {
  zoomMode.value = 'fit'
  const el = container.value
  const styles = el ? window.getComputedStyle(el) : null
  const horizontalPadding = styles
    ? (parseFloat(styles.paddingLeft) || 0) + (parseFloat(styles.paddingRight) || 0)
    : 48
  const width = el ? el.clientWidth - horizontalPadding : 0
  if (width > 0) zoom.value = Math.round(Math.min(1, Math.max(0.3, width / A4_WIDTH_PX)) * 100) / 100
}

onMounted(() => {
  if (typeof ResizeObserver !== 'undefined' && container.value) {
    resizeObserver = new ResizeObserver(() => {
      if (zoomMode.value === 'fit') fitZoom()
    })
    resizeObserver.observe(container.value)
  }
  void nextTick(fitZoom)
})

onBeforeUnmount(() => resizeObserver?.disconnect())

// the editor refits the page when it becomes visible again on narrow screens
defineExpose({ fitZoom, zoom, zoomBy })
</script>

<style scoped>
.preview-pane {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: var(--color-border);
}

.preview-container {
  flex: 1;
  overflow: auto;
  padding: 24px;
  transition: background 0.2s;
}

.preview-container.drag-over {
  background: var(--color-primary-tint);
}

.sheet-zoom {
  width: fit-content;
  margin: 0 auto;
}

.sheet {
  width: 210mm;
  min-height: 297mm;
  text-align: left;
  background: var(--color-paper);
  box-shadow: var(--shadow-lg);
  /* page-break guide every A4 page */
  background-image: repeating-linear-gradient(
    to bottom,
    transparent 0,
    transparent calc(297mm - 1px),
    var(--color-danger-border) calc(297mm - 1px),
    var(--color-danger-border) 297mm
  );
}

.invoice-box {
  min-height: 297mm;
  box-sizing: border-box;
}

.preview-row.half {
  display: flex;
  gap: 24px;
}

.preview-row.half > * {
  flex: 1 1 0;
  min-width: 0;
}

.empty-preview {
  min-height: 200px;
  border: 2px dashed var(--color-border-strong);
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 40px;
  color: var(--color-text-muted);
  font: 14px system-ui, sans-serif;
}

@media (max-width: 900px) {
  .preview-container {
    padding: 12px;
  }
}

@media (max-width: 600px) {
  .preview-container {
    padding: 8px;
  }
}
</style>

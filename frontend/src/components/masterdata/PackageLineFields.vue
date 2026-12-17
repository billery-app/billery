<template>
  <div :class="['package-line', { 'package-sub-line': sub }]" data-testid="package-line">
    <div class="line-fields">
      <select :value="line.ref" :aria-label="$t('catalog.packages.entry')" data-testid="package-line-entry" @change="setLineField(line, 'ref', inputValue($event))">
        <option value="" disabled>{{ $t('catalog.packages.chooseEntry') }}</option>
        <option v-if="sub" value="custom">{{ $t('catalog.packages.note') }}</option>
        <optgroup :label="$t('catalog.services')">
          <option v-for="s in services" :key="`s-${s.id}`" :value="`service:${s.id}`">{{ s.name }}</option>
        </optgroup>
        <optgroup :label="$t('catalog.articles')">
          <option v-for="a in articles" :key="`a-${a.id}`" :value="`article:${a.id}`">{{ a.name }}</option>
        </optgroup>
      </select>
      <input
        v-if="line.ref === 'custom'"
        :value="line.note"
        class="line-note"
        maxlength="255"
        required
        :placeholder="$t('items.noteTitle')"
        :aria-label="$t('catalog.packages.note')"
        @input="setLineField(line, 'note', inputValue($event))"
      />
      <template v-else>
        <input :value="line.quantity" type="number" min="0" step="0.0001" required class="line-number" :aria-label="$t('items.quantity')" :placeholder="$t('items.quantity')" data-testid="package-line-quantity" @input="setLineField(line, 'quantity', inputValue($event))" />
        <input :value="line.unitPrice" type="number" min="0" step="0.01" class="line-number" :aria-label="$t('catalog.packages.ownPrice')" :placeholder="catalogPrice" :title="$t('catalog.packages.ownPriceHint')" @input="setLineField(line, 'unitPrice', inputValue($event))" />
      </template>
      <button v-if="!sub && line.ref && line.ref !== 'custom'" type="button" class="btn btn-small btn-secondary" data-testid="package-add-sub" @click="addSubLine(line)">{{ $t('items.addSub') }}</button>
      <button type="button" class="btn btn-small btn-danger" :aria-label="$t('items.remove')" @click="emit('remove')">×</button>
    </div>
    <PackageLineFields
      v-for="(child, index) in line.children"
      :key="child.key"
      :line="child"
      :articles="articles"
      :services="services"
      sub
      @remove="removeLineAt(line.children, index)"
    />
  </div>
</template>

<script setup lang="ts">
/**
 * One line of a service package in the catalog's edit form (#143): the catalog entry (or, below a
 * line, a note), the default quantity and an optional own price, plus its sub-lines (one level,
 * as the document editor shows them). Edits the line in place, like the document form's rows.
 */
import { computed } from 'vue'
import type { ArticleDto, ServiceDto } from '@/api/types.js'
import { addSubLine, removeLineAt, setLineField, type PackageFormLine } from '../../utils/documents/packageForm.ts'
import { inputValue } from '../../utils/dom.ts'
import { formatCurrency } from '../../utils/format.ts'

const props = defineProps<{
  line: PackageFormLine
  articles: ArticleDto[]
  services: ServiceDto[]
  /** A sub-line: may be a note, has no sub-lines of its own. */
  sub?: boolean
}>()

const emit = defineEmits<{ remove: [] }>()

/** The catalog price shown while no own price is set. */
const catalogPrice = computed(() => {
  const [kind, id] = props.line.ref.split(':')
  const entry = kind === 'article'
    ? props.articles.find(a => a.id === Number(id))
    : props.services.find(s => s.id === Number(id))
  if (!entry) return ''
  return formatCurrency(kind === 'article' ? (entry as ArticleDto).salesPrice : (entry as ServiceDto).hourlyRate)
})
</script>

<style scoped>
.package-line { display: flex; flex-direction: column; gap: 6px; }
.package-sub-line { margin-left: 24px; padding-left: 10px; border-left: 2px solid var(--color-border); }
.line-fields { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.line-fields select, .line-note { flex: 1 1 200px; min-width: 0; padding: 6px 8px; border: 1px solid var(--color-border-strong); border-radius: 4px; }
.line-number { width: 110px; padding: 6px 8px; border: 1px solid var(--color-border-strong); border-radius: 4px; }
</style>

<template>
  <div class="modal-backdrop" @click.self="emit('close')" @keydown.esc="emit('close')">
    <div class="modal-panel modal-panel-lg" role="dialog" aria-modal="true" aria-labelledby="package-title" data-testid="package-modal">
      <h2 id="package-title">{{ form.id ? $t('catalog.packages.edit') : $t('catalog.packages.new') }}</h2>
      <p class="muted">{{ $t('catalog.packages.hint') }}</p>
      <form @submit.prevent="save">
        <fieldset class="form-fields" :disabled="!tenantWritable()">
          <div class="form-group">
            <label for="package-name">{{ $t('catalog.form.name') }}</label>
            <input id="package-name" v-model="form.name" maxlength="120" required data-testid="package-name" />
          </div>
          <div class="form-group">
            <label for="package-description">{{ $t('catalog.columns.description') }}</label>
            <textarea id="package-description" v-model="form.description" rows="2"></textarea>
          </div>
          <fieldset class="package-lines">
            <legend>{{ $t('view.items') }}</legend>
            <p v-if="catalogMissing" class="muted">{{ $t('catalog.packages.catalogEmpty') }}</p>
            <PackageLineFields
              v-for="(line, index) in form.lines"
              :key="line.key"
              :line="line"
              :articles="articles"
              :services="services"
              @remove="removeLineAt(form.lines, index)"
            />
            <button type="button" class="btn btn-small btn-secondary" data-testid="package-add-line" @click="form.lines.push(emptyLine())">{{ $t('catalog.packages.addLine') }}</button>
          </fieldset>
        </fieldset>
        <div class="form-actions">
          <button v-if="tenantWritable()" type="submit" class="btn btn-primary" :disabled="busy" data-testid="package-save">{{ $t('common.save') }}</button>
          <button v-if="tenantWritable() && form.id" type="button" class="btn btn-danger" :disabled="busy" @click="remove">{{ $t('common.delete') }}</button>
          <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { tenantWritable } from '../../services/platform/session.js'
/**
 * Creates, changes or deletes a service package (#143): a name, a note for the catalog and the
 * lines with their sub-lines. A change applies to the next insertion only; documents that already
 * hold the lines keep them as they are.
 */
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ArticleDto, ServiceDto } from '@/api/types.js'
import PackageLineFields from './PackageLineFields.vue'
import packageAPI, { type ServicePackage } from '../../services/api/packageService.ts'
import { emptyLine, formToPackage, packageToForm, removeLineAt } from '../../utils/documents/packageForm.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import { showToast } from '../../composables/useToast.ts'

const props = defineProps<{
  /** The package to change; none for a new one. */
  pkg?: ServicePackage | null
  articles: ArticleDto[]
  services: ServiceDto[]
}>()

const emit = defineEmits<{ close: [], saved: [pkg: ServicePackage], deleted: [] }>()

const { t } = useI18n()
const form = ref(packageToForm(props.pkg ?? undefined))
const busy = ref(false)
const catalogMissing = computed(() => !props.articles.length && !props.services.length)

onMounted(() => document.getElementById('package-name')?.focus())

/** Checks what the server would refuse first, so the form keeps its input. */
async function save() {
  const input = formToPackage(form.value)
  const notes = input.lines.flatMap(line => line.children ?? []).filter(line => line.itemType === 'custom')
  if (!input.name || !input.lines.length || notes.some(note => !note.note)) {
    showToast(t('errors.request.packageInvalid'), { kind: 'error' })
    return
  }
  busy.value = true
  try {
    emit('saved', await packageAPI.save(input as ServicePackage))
  } catch (err) {
    showToast(t('common.saveFailed', { reason: err instanceof Error ? err.message : String(err) }), { kind: 'error' })
  } finally {
    busy.value = false
  }
}

async function remove() {
  const id = form.value.id
  if (!id || !await askConfirm({ message: t('catalog.packages.confirmDelete'), confirmLabel: t('common.delete'), danger: true })) return
  busy.value = true
  try {
    await packageAPI.remove(id)
    emit('deleted')
  } catch (err) {
    showToast(t('common.deleteFailed', { reason: err instanceof Error ? err.message : String(err) }), { kind: 'error' })
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.muted { margin: 4px 0 16px; color: var(--color-text-muted); font-size: var(--font-size-sm); line-height: 1.5; }
.form-group { margin-bottom: 15px; }
.form-group label { display: block; margin-bottom: 4px; font-size: 13px; color: var(--color-text-muted); }
.form-group input, .form-group textarea { width: 100%; padding: 8px; font: inherit; border: 1px solid var(--color-border-strong); border-radius: 4px; font-size: 14px; }
.package-lines { display: flex; flex-direction: column; gap: 10px; border: 1px solid var(--color-border); border-radius: 6px; padding: 12px; }
.package-lines > button { align-self: flex-start; }
.form-actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 20px; }
</style>

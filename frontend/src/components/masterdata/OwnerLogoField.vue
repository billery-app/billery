<template>
  <div class="form-group owner-logo" data-testid="owner-logo">
    <span class="owner-logo-label">{{ $t('ownerForm.logo') }}</span>
    <div class="owner-logo-row">
      <div class="owner-logo-box" :class="{ empty: !modelValue }">
        <img v-if="modelValue" :src="modelValue" :alt="$t('design.logo')" />
        <span v-else>{{ $t('design.noLogo') }}</span>
      </div>
      <label v-if="tenantWritable()" class="btn btn-secondary btn-small">
        <input type="file" accept="image/png,image/jpeg,image/gif" :disabled="uploading" data-testid="owner-logo-file" @change="upload" />
        {{ uploading ? $t('design.uploading') : (modelValue ? $t('design.change') : $t('design.upload')) }}
      </label>
      <button v-if="tenantWritable() && modelValue" type="button" class="btn btn-outline btn-small" data-testid="owner-logo-remove" @click="emit('update:modelValue', '')">
        {{ $t('editor.remove') }}
      </button>
    </div>
    <p v-if="tenantWritable()" class="owner-logo-hint">{{ $t('ownerForm.logoHint') }}</p>
  </div>
</template>

<script setup>
import { tenantWritable } from '../../services/platform/session.js'
import { ref } from 'vue'
import { uploadLogo } from '../../services/api/uploadService.js'
import { showToast } from '../../composables/useToast.ts'

/**
 * The company logo in the company data (#94): upload (`/api/upload`, like the editor's Design →
 * Logo), preview, remove. `v-model` is the logo's address ('' for none); the owner form stores it
 * and then offers to copy it into the default templates.
 */
const props = defineProps({
  /** The logo's address, '' for none. */
  modelValue: { type: String, default: '' },
  /** Uploads the file and answers its address (tests replace it). */
  uploader: { type: Function, default: uploadLogo }
})

const emit = defineEmits(['update:modelValue'])

const uploading = ref(false)

async function upload(event) {
  const file = event.target.files?.[0]
  if (!file) return
  uploading.value = true
  try {
    emit('update:modelValue', await props.uploader(file))
  } catch (error) {
    showToast(error.message, { kind: 'error' })
  } finally {
    uploading.value = false
    event.target.value = ''
  }
}
</script>

<style scoped>
/* like the labels of the other fields (components.css: .modal-panel .form-group label) */
.owner-logo-label {
  display: block;
  margin-bottom: var(--space-1);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-strong);
}
.owner-logo-row label.btn { display: inline-flex; margin: 0; font-weight: inherit; color: inherit; }
.owner-logo-row { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
.owner-logo-box {
  width: 120px;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-surface-subtle);
  overflow: hidden;
}
.owner-logo-box img { max-width: 100%; max-height: 100%; object-fit: contain; }
.owner-logo-box.empty { color: var(--color-text-muted); font-size: var(--font-size-sm); }
.owner-logo-row input[type="file"] { display: none; }
.owner-logo-hint { margin: var(--space-2) 0 0; color: var(--color-text-muted); font-size: var(--font-size-sm); }
</style>

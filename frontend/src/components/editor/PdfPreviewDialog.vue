<template>
  <div class="pdf-preview-modal" role="dialog" aria-modal="true" :aria-label="$t('editor.pdfPreview')" @click.self="emit('close')">
    <div class="pdf-preview-content">
      <div class="pdf-preview-header">
        <span class="pdf-preview-title">{{ sample ? $t('editor.pdfTitleSample') : $t('editor.pdfTitleLive') }}</span>
        <span class="pdf-actions">
          <!-- Fallback for webviews without a built-in PDF viewer -->
          <a class="btn btn-outline" :href="url" :download="$t('editor.pdfFile')">{{ $t('editor.download') }}</a>
          <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.close') }}</button>
        </span>
      </div>
      <iframe :src="`${url}#view=Fit`" :title="$t('editor.pdfPreview')" class="pdf-frame"></iframe>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * The exact PDF of the template editor's draft, rendered on the server (out of `TemplateEditor`,
 * #84). The PDF is a `blob:` URL the editor owns and revokes; `#view=Fit` asks built-in viewers to
 * show the whole page. The frame is allowed by the CSP's `frame-src blob:`.
 */
defineProps<{
  /** The `blob:` URL of the PDF. */
  url: string
  /** Whether it shows sample data instead of the real document. */
  sample: boolean
}>()

const emit = defineEmits<{
  /** Backdrop, "Schließen" (and Esc, handled by the editor). */
  close: []
}>()
</script>

<style scoped>
.pdf-preview-modal {
  position: fixed;
  inset: 0;
  box-sizing: border-box;
  padding: clamp(12px, 2.4vw, 32px);
  background: var(--color-backdrop-dark);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1050;
}

.pdf-preview-content {
  width: min(1480px, 100%);
  height: 100%;
  min-width: 0;
  min-height: 0;
  background: var(--color-surface);
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.pdf-preview-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--color-border);
  font-size: 13px;
  color: var(--color-text-strong);
}

.pdf-preview-header .btn {
  padding: 8px 16px;
  white-space: nowrap;
}

.pdf-preview-title {
  min-width: 0;
}

.pdf-actions {
  display: flex;
  gap: 8px;
}

.pdf-actions a {
  text-decoration: none;
}

.pdf-frame {
  flex: 1;
  border: none;
  width: 100%;
  min-height: 0;
}

@media (max-width: 600px) {
  .pdf-preview-modal {
    padding: 12px;
  }

  .pdf-preview-content {
    width: min(100%, 520px);
    height: min(78dvh, 680px);
    max-height: calc(100dvh - 24px);
    border-radius: 10px;
  }

  .pdf-preview-header {
    align-items: stretch;
    flex-direction: column;
    gap: 8px;
    padding: 8px 10px;
  }

  .pdf-actions {
    justify-content: flex-end;
  }
}
</style>

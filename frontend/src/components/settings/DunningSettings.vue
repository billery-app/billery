<template>
  <section class="settings-section" data-testid="dunning-settings">
    <div class="card dunning-settings-card">
      <p class="muted">{{ $t('dunning.settings.hint') }}</p>
      <p v-if="loadError" class="notice notice-error" role="alert">{{ loadError }}</p>
      <form v-else-if="stages.length" class="dunning-settings-form mail-dunning-form" @submit.prevent="save">
        <fieldset v-for="stage in stages" :key="stage.stage" :disabled="!tenantWritable()" class="stage" :data-testid="`dunning-settings-${stage.stage}`">
          <legend>{{ $t(`dunning.stages.${stage.stage}`) }}</legend>
          <div class="stage-row">
            <div class="form-group">
              <label :for="`dunning-fee-${stage.stage}`">{{ $t('dunning.fee') }}</label>
              <input :id="`dunning-fee-${stage.stage}`" v-model.number="stage.fee" class="form-control" type="number" min="0" step="0.01" />
            </div>
            <div class="form-group">
              <label :for="`dunning-days-${stage.stage}`">{{ $t('dunning.settings.days') }}</label>
              <input :id="`dunning-days-${stage.stage}`" v-model.number="stage.days" class="form-control" type="number" min="1" max="365" />
            </div>
          </div>
          <div class="form-group">
            <span class="field-label" aria-hidden="true">{{ $t('dunning.text') }}</span>
            <p v-if="!tenantWritable()">{{ stage.text }}</p>
            <VariableTextInput v-else :id="`dunning-text-${stage.stage}`" v-model="stage.text" :label="$t('dunning.text')" multiline />
          </div>
        </fieldset>
        <p class="muted">
          {{ $t('dunning.settings.mailHint') }}
          <router-link to="/settings/mail?tab=templates" data-testid="dunning-mail-templates-link">{{ $t('settings.areas.mailTemplates.title') }}</router-link>
        </p>
        <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
        <div class="form-actions">
          <button type="submit" class="btn btn-primary" :disabled="!tenantWritable() || busy" data-testid="dunning-settings-save">{{ $t('common.save') }}</button>
        </div>
      </form>
    </div>
  </section>
</template>

<script setup>
import { tenantWritable } from '../../services/platform/session.js'
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import dunningService from '../../services/api/dunningService.ts'
import VariableTextInput from '../editor/VariableTextInput.vue'
import { showToast } from '../../composables/useToast.ts'

const { t } = useI18n()

/**
 * Einstellungen → Dokumentvorlagen → Mahnungen (#70): per stage (Zahlungserinnerung, 1. and 2.
 * Mahnung) the default fee, payment period and letter text that prefill the dialog creating a
 * dunning. A dunning keeps its own values, so changing them here never changes one already created.
 * The mail texts per stage are mail templates (Einstellungen → E-Mail-Versand → E-Mail-Vorlagen).
 * In SaaS only owners and administrators see it.
 */
const props = defineProps({
  /** The service (tests replace it). */
  api: { type: Object, default: () => dunningService }
})

/** @type {import('vue').Ref<import('@/api/types.js').DunningStageSettings[]>} */
const stages = ref([])
const busy = ref(false)
const error = ref(null)
const loadError = ref(null)

onMounted(async () => {
  try {
    stages.value = await props.api.settings()
  } catch (err) {
    loadError.value = t('common.loadFailed', { reason: err.message })
  }
})

async function save() {
  busy.value = true
  error.value = null
  try {
    stages.value = await props.api.saveSettings(
      stages.value.map(s => ({ ...s, fee: Number(s.fee) || 0, days: Number(s.days) || 0 }))
    )
    showToast(t('dunning.settings.saved'), { kind: 'success' })
  } catch (err) {
    error.value = err.message
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.dunning-settings-card { display: flex; flex-direction: column; gap: var(--space-4); }
.dunning-settings-form { display: flex; flex-direction: column; gap: var(--space-4); }
.stage { border: 1px solid var(--color-border); border-radius: var(--radius-md); padding: var(--space-3); display: flex; flex-direction: column; gap: var(--space-2); }
.stage legend { font-weight: var(--font-weight-medium); color: var(--color-text-strong); padding: 0 var(--space-1); }
.stage-row { display: grid; grid-template-columns: repeat(auto-fit, minmax(10rem, 14rem)); gap: var(--space-2); }
.form-actions { display: flex; justify-content: flex-end; }
.muted { margin: 0; color: var(--color-text-muted); }
.notice { margin: 0; }
.notice-error { color: var(--color-danger); }
</style>

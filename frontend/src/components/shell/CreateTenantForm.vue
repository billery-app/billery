<template>
  <form class="card panel" data-testid="create-tenant" @submit.prevent="create">
    <h2>{{ $t('noTenant.create') }}</h2>
    <div class="form-group">
      <label :for="inputId">{{ $t('noTenant.name') }}</label>
      <input :id="inputId" v-model="name" class="form-control" type="text" maxlength="255" autocomplete="organization" />
    </div>
    <!-- the operator's contract documents, accepted with the company (#36) -->
    <label v-if="session.legal.termsUrl" class="consent">
      <input v-model="acceptTerms" type="checkbox" data-testid="accept-terms" />
      <i18n-t keypath="noTenant.acceptTerms" tag="span" scope="global">
        <template #terms><a :href="session.legal.termsUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.terms') }}</a></template>
        <template #version>{{ session.legal.termsVersion }}</template>
      </i18n-t>
    </label>
    <label v-if="session.legal.dpaUrl" class="consent">
      <input v-model="acceptDpa" type="checkbox" data-testid="accept-dpa" />
      <i18n-t keypath="noTenant.acceptDpa" tag="span" scope="global">
        <template #dpa><a :href="session.legal.dpaUrl" target="_blank" rel="noopener noreferrer">{{ $t('legal.dpa') }}</a></template>
        <template #version>{{ session.legal.dpaVersion }}</template>
      </i18n-t>
    </label>
    <button type="submit" class="btn btn-primary" :disabled="busy || !canCreate" data-testid="create-tenant-submit">{{ $t('noTenant.createButton') }}</button>
    <p v-if="error" class="notice-error" role="alert">{{ error }}</p>
  </form>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { session } from '../../services/platform/session.js'
import { openTenant } from '../../services/platform/authService.js'
import teamService from '../../services/api/teamService.js'

defineProps<{ inputId: string }>()
// Share the pending state with invitation actions on the same screen.
const busy = defineModel<boolean>('busy', { default: false })
const { t } = useI18n()
const name = ref('')
const acceptTerms = ref(false)
const acceptDpa = ref(false)
const error = ref('')

const canCreate = computed(() => !!name.value.trim()
  && (!session.legal.termsUrl || acceptTerms.value)
  && (!session.legal.dpaUrl || acceptDpa.value))

/** Open the new company only after the server accepts the configured contract versions. */
async function create() {
  if (busy.value || !canCreate.value) return
  busy.value = true
  error.value = ''
  try {
    const { tenantId } = await teamService.createTenant(name.value.trim(), {
      termsVersion: session.legal.termsUrl ? session.legal.termsVersion : undefined,
      dpaVersion: session.legal.dpaUrl ? session.legal.dpaVersion : undefined
    })
    openTenant(tenantId)
  } catch (cause) {
    error.value = cause instanceof Error && cause.message ? cause.message : t('common.failed')
    busy.value = false
  }
}
</script>

<style scoped>
.panel { display: flex; flex-direction: column; gap: var(--space-3); }
.panel h2 { margin: 0; font-size: var(--font-size-lg); color: var(--color-text); }
.form-group { display: flex; flex-direction: column; gap: var(--space-1); }
.consent { display: flex; align-items: flex-start; gap: var(--space-2); cursor: pointer; }
.consent input { margin-top: 0.25em; }
.form-group label { font-weight: var(--font-weight-medium); color: var(--color-text); }
.panel > .btn { align-self: flex-start; }
.notice-error { margin: 0; padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--color-danger-soft); color: var(--color-danger-hover); }
</style>

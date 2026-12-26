<template>
  <div class="modal-backdrop" @click.self="emit('close')">
    <div class="modal-panel modal-panel-lg">
      <h2>{{ form.id ? $t('catalog.editEquipmentTitle') : $t('catalog.newEquipment') }}</h2>
      <form @submit.prevent="save">
        <fieldset class="form-fields" :disabled="!tenantWritable()">
          <div class="form-group">
            <label>{{ $t('catalog.form.name') }}</label>
            <input v-model="form.name" required />
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.price') }}</label>
            <input v-model="form.purchaseValue" type="number" step="0.01" />
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.purchaseDate') }}</label>
            <input v-model="form.acquisitionDate" type="date" />
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.lifetime') }}</label>
            <input v-model="form.expectedLifetimeMonths" type="number" />
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.monthlyCost') }}</label>
            <input v-model="form.monthlyOperatingCost" type="number" step="0.01" />
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.residualValue') }}</label>
            <input v-model="form.residualValue" type="number" step="0.01" />
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.status') }}</label>
            <select v-model="form.status">
              <option value="active">{{ $t('catalog.status.active') }}</option>
              <option value="sold">{{ $t('catalog.status.sold') }}</option>
              <option value="retired">{{ $t('catalog.status.retired') }}</option>
            </select>
          </div>
          <div class="form-group">
            <label>{{ $t('catalog.form.notes') }}</label>
            <textarea v-model="form.notes"></textarea>
          </div>
        </fieldset>
        <div class="form-actions">
          <button v-if="tenantWritable()" type="submit" class="btn btn-primary">{{ $t('common.save') }}</button>
          <button v-if="tenantWritable() && form.id" type="button" class="btn btn-danger" @click="emit('delete', form.id)">{{ $t('common.delete') }}</button>
          <button type="button" class="btn btn-secondary" @click="emit('close')">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { tenantWritable } from '../../services/platform/session.js'
/**
 * The edit form of one piece of equipment in the catalog (out of `ArticlesServicesView`, #84).
 * Saves itself; deleting is the view's (it asks first and reloads the list).
 */
import { ref } from 'vue'
import type { EquipmentDto } from '@/api/types.js'
import { useI18n } from 'vue-i18n'
import equipmentAPI from '../../services/api/equipmentService.js'
import { showToast } from '../../composables/useToast.ts'

const props = defineProps<{
  /** The equipment to change; null for a new one. */
  equipment?: EquipmentDto | null
}>()

const emit = defineEmits<{ close: [], saved: [], delete: [id: number] }>()

const { t } = useI18n()
const form = ref<EquipmentDto>({ name: '', acquisitionDate: '', status: 'active', notes: '', ...props.equipment })

async function save() {
  try {
    const data = { ...form.value }
    if (form.value.id) {
      await equipmentAPI.update(form.value.id, data)
    } else {
      await equipmentAPI.create(data)
    }
    emit('saved')
  } catch (err) {
    showToast(t('common.saveFailed', { reason: err instanceof Error ? err.message : String(err) }), { kind: 'error' })
  }
}
</script>

<style scoped>
.form-group { margin-bottom: 15px; }
.form-group label { display: block; margin-bottom: 4px; font-size: 13px; color: var(--color-text-muted); }
.form-group input, .form-group select, .form-group textarea { width: 100%; padding: 8px; border: 1px solid var(--color-border-strong); border-radius: 4px; font-size: 14px; }
.form-actions { display: flex; flex-wrap: wrap; min-width: 0; gap: 8px; margin-top: 20px; }
.form-actions button { flex: 1 1 auto; min-width: 0; max-width: 100%; white-space: normal; overflow-wrap: anywhere; }
@media (max-width: 600px) {
  .form-actions button { min-height: 42px; }
}
</style>

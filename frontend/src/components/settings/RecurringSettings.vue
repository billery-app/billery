<template>
  <section class="settings-section" data-testid="recurring-settings">
    <div class="card recurring-card">
      <p class="muted recurring-intro">{{ $t('recurring.hint') }}</p>
      <div v-if="canWrite" class="recurring-actions">
        <button
          type="button"
          class="btn btn-primary"
          data-testid="recurring-new"
          @click="showCreate = true"
        >
          {{ $t('recurring.newPlan') }}
        </button>
      </div>
      <p v-if="loadError" class="notice notice-error" role="alert">{{ loadError }}</p>
      <p v-else-if="loaded && !plans.length" class="muted" data-testid="recurring-empty">{{ $t('recurring.empty') }}</p>
      <div v-else-if="plans.length" class="table-scroll" role="region" :aria-label="$t('settings.areas.recurring.title')" tabindex="0">
        <table class="data-table">
          <thead>
            <tr>
              <th>{{ $t('recurring.source') }}</th>
              <th>{{ $t('recurring.interval') }}</th>
              <th>{{ $t('recurring.servicePeriod') }}</th>
              <th>{{ $t('recurring.next') }}</th>
              <th>{{ $t('recurring.end') }}</th>
              <th>{{ $t('recurring.state') }}</th>
              <th v-if="canWrite"></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="plan in plans" :key="plan.id" :class="{ paused: !plan.active }" data-testid="recurring-row">
              <td>
                <router-link
                  :to="{ path: '/invoices', query: { view: plan.sourceInvoiceId } }"
                  class="source-number"
                  data-testid="recurring-source-link"
                >
                  {{ sourceLabel(plan) }}
                </router-link>
                <span class="muted source-customer">{{ plan.customerName }}</span>
              </td>
              <td>
                <select
                  v-if="canWrite"
                  class="form-control interval-select"
                  :value="plan.intervalMonths"
                  :disabled="busy === plan.id"
                  :aria-label="$t('recurring.interval')"
                  @change="change(plan, { intervalMonths: Number(($event.target as HTMLSelectElement).value) })"
                >
                  <option v-for="months in INTERVALS" :key="months" :value="months">{{ intervalLabel(months) }}</option>
                </select>
                <template v-else>{{ intervalLabel(plan.intervalMonths) }}</template>
              </td>
              <td>
                <label v-if="canWrite" class="inline-check">
                  <input
                    type="checkbox"
                    :checked="plan.includeServicePeriod"
                    :disabled="busy === plan.id"
                    :aria-label="$t('recurring.servicePeriod')"
                    data-testid="recurring-period-toggle"
                    @change="change(plan, { includeServicePeriod: ($event.target as HTMLInputElement).checked })"
                  />
                  <span>{{ plan.includeServicePeriod ? $t('recurring.periodYes') : $t('recurring.periodNo') }}</span>
                </label>
                <template v-else>{{ plan.includeServicePeriod ? $t('recurring.periodYes') : $t('recurring.periodNo') }}</template>
              </td>
              <td>{{ plan.active ? formatDate(plan.nextDate) : '–' }}</td>
              <td>
                <input
                  v-if="canWrite"
                  type="date"
                  class="form-control"
                  :value="plan.endDate ?? ''"
                  :min="plan.startDate"
                  :disabled="busy === plan.id"
                  :aria-label="$t('recurring.end')"
                  @change="change(plan, { endDate: ($event.target as HTMLInputElement).value || undefined })"
                />
                <template v-else>{{ plan.endDate ? formatDate(plan.endDate) : $t('recurring.noEnd') }}</template>
              </td>
              <td>{{ plan.active ? $t('recurring.active') : $t('recurring.paused') }}</td>
              <td v-if="canWrite">
                <div class="row-actions">
                  <button class="btn btn-small btn-secondary" :disabled="busy === plan.id" data-testid="recurring-toggle" @click="change(plan, { active: !plan.active })">
                    {{ plan.active ? $t('recurring.pause') : $t('recurring.resume') }}
                  </button>
                  <button class="btn btn-small btn-danger" :disabled="busy === plan.id" data-testid="recurring-delete" @click="remove(plan)">
                    {{ $t('common.delete') }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
    <RecurringPlanModal
      v-if="canWrite"
      v-model:visible="showCreate"
      :api="props.api"
      :invoices-api="props.invoicesApi"
      @created="loadPlans"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import recurringPlans, { INTERVALS, type RecurringPlan, type RecurringPlanRequest } from '../../services/api/recurringPlanService.ts'
import invoiceService from '../../services/api/invoiceService.js'
import RecurringPlanModal from '../documents/RecurringPlanModal.vue'
import { askConfirm } from '../../composables/useConfirm.ts'
import { showToast } from '../../composables/useToast.ts'
import { tenantWritable } from '../../services/platform/session.js'
import { canWrite as mayWrite } from '../../utils/roles.ts'
import { formatDate } from '../../utils/format.ts'

/**
 * Einstellungen → Wiederkehrende Rechnungen (#71): every plan with its source invoice, interval,
 * next date and end; create, pause, resume, change or delete it. Plans can be created here (picking
 * an existing invoice) or directly from an invoice in the document view ("Als Serie einrichten").
 * The drafts themselves come from the server's background job and are issued by hand. In SaaS a
 * read-only user only sees the list.
 */
const props = withDefaults(
  defineProps<{ api?: typeof recurringPlans; invoicesApi?: typeof invoiceService }>(),
  { api: () => recurringPlans, invoicesApi: () => invoiceService }
)

const { t } = useI18n()
const plans = ref<RecurringPlan[]>([])
const loaded = ref(false)
const loadError = ref('')
const busy = ref<number | null>(null)
const showCreate = ref(false)
const canWrite = computed(() => tenantWritable() && mayWrite())

async function loadPlans(): Promise<void> {
  loadError.value = ''
  try {
    plans.value = await props.api.list()
  } catch (err) {
    loadError.value = t('common.loadFailed', { reason: (err as Error).message })
  } finally {
    loaded.value = true
  }
}

onMounted(loadPlans)

/** "monatlich", "vierteljährlich", "jährlich". */
function intervalLabel(months: number): string {
  return t(`recurring.intervals.${months}`)
}

/** The source's number, or "Entwurf vom …" while it has none. */
function sourceLabel(plan: RecurringPlan): string {
  return plan.sourceNumber || t('recurring.draftSource', { date: formatDate(plan.sourceDate) })
}

/** Sends the plan with one change; the answer replaces the row. */
async function change(plan: RecurringPlan, changed: Partial<RecurringPlanRequest>): Promise<void> {
  busy.value = plan.id
  try {
    const request: RecurringPlanRequest = {
      intervalMonths: plan.intervalMonths,
      endDate: plan.endDate,
      active: plan.active,
      includeServicePeriod: plan.includeServicePeriod,
      ...changed
    }
    const updated = await props.api.update(plan.id, request)
    plans.value = plans.value.map(p => (p.id === plan.id ? { ...updated, sourceNumber: p.sourceNumber, sourceDate: p.sourceDate, customerName: p.customerName } : p))
  } catch (err) {
    showToast((err as Error).message, { kind: 'error' })
  } finally {
    busy.value = null
  }
}

async function remove(plan: RecurringPlan): Promise<void> {
  const agreed = await askConfirm({ message: t('recurring.deleteConfirm'), confirmLabel: t('common.delete'), danger: true })
  if (!agreed) return
  busy.value = plan.id
  try {
    await props.api.remove(plan.id)
    plans.value = plans.value.filter(p => p.id !== plan.id)
  } catch (err) {
    showToast((err as Error).message, { kind: 'error' })
  } finally {
    busy.value = null
  }
}
</script>

<style scoped>
.recurring-intro {
  margin: 0;
  max-width: 72ch;
}

.recurring-actions {
  margin-top: var(--space-3);
}

.recurring-card > .muted:not(.recurring-intro) {
  margin: var(--space-4) 0 0;
}

.recurring-card .source-number {
  display: block;
  font-weight: 600;
  color: var(--color-primary);
  text-decoration: none;
}

.recurring-card .source-number:hover {
  text-decoration: underline;
}

.recurring-card .source-customer {
  display: block;
  font-size: 0.9em;
}

.recurring-card tr.paused td {
  color: var(--color-text-muted);
}

.recurring-card .table-scroll {
  margin-top: var(--space-3);
}

.recurring-card .interval-select {
  min-width: 9.5rem;
}

.recurring-card .row-actions {
  display: flex;
  gap: var(--space-2);
  flex-wrap: nowrap;
}

.recurring-card .inline-check {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  white-space: nowrap;
  cursor: pointer;
}
</style>

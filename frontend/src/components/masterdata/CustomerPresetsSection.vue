<template>
  <fieldset class="presets-section">
    <legend>{{ $t('customerForm.presetsHeading') }}</legend>

    <div class="form-group">
      <label for="customer-paymentTermDays">{{ $t('customerForm.paymentTermDays') }}</label>
      <input
        id="customer-paymentTermDays"
        v-model="form.paymentTermDays"
        type="number"
        min="0"
        step="1"
        :placeholder="$t('customerForm.paymentTermPlaceholder')"
      />
    </div>

    <div class="form-group">
      <label>{{ $t('customerForm.cashDiscountHeading') }}</label>
      <div class="skonto-modes" role="radiogroup" :aria-label="$t('customerForm.cashDiscountHeading')">
        <label class="radio-option" for="customer-cashDiscountMode-company">
          <input
            id="customer-cashDiscountMode-company"
            v-model="form.cashDiscountMode"
            type="radio"
            name="cashDiscountMode"
            value="company"
          />
          <span>{{ $t('customerForm.cashDiscountModeCompany') }}</span>
        </label>
        <label class="radio-option" for="customer-cashDiscountMode-own">
          <input
            id="customer-cashDiscountMode-own"
            v-model="form.cashDiscountMode"
            type="radio"
            name="cashDiscountMode"
            value="own"
          />
          <span>{{ $t('customerForm.cashDiscountModeOwn') }}</span>
        </label>
        <label class="radio-option" for="customer-cashDiscountMode-none">
          <input
            id="customer-cashDiscountMode-none"
            v-model="form.cashDiscountMode"
            type="radio"
            name="cashDiscountMode"
            value="none"
          />
          <span>{{ $t('customerForm.cashDiscountModeNone') }}</span>
        </label>
      </div>
      <div v-if="form.cashDiscountMode === 'own'" class="form-row skonto-own-fields">
        <div class="form-group">
          <label for="customer-cashDiscountPercent">{{ $t('customerForm.cashDiscountPercent') }}</label>
          <input
            id="customer-cashDiscountPercent"
            v-model="form.cashDiscountPercent"
            type="number"
            min="0.01"
            max="100"
            step="0.01"
            required
          />
        </div>
        <div class="form-group">
          <label for="customer-cashDiscountDays">{{ $t('customerForm.cashDiscountDays') }}</label>
          <input
            id="customer-cashDiscountDays"
            v-model="form.cashDiscountDays"
            type="number"
            min="1"
            step="1"
            required
          />
        </div>
      </div>
    </div>

    <div class="form-group">
      <label for="customer-discountPercent">{{ $t('customerForm.discountPercent') }}</label>
      <input
        id="customer-discountPercent"
        v-model="form.discountPercent"
        type="number"
        min="0"
        max="100"
        step="0.01"
        :disabled="hasPrices"
      />
      <p v-if="hasPrices" class="preset-hint">{{ $t('customerForm.discountBlockedHint') }}</p>
    </div>

    <div class="form-group">
      <div class="price-header">
        <label>{{ $t('customerForm.itemPrices') }}</label>
        <button
          type="button"
          class="btn btn-small btn-secondary"
          data-testid="customer-price-add"
          :disabled="hasDiscount"
          @click="emit('add-price')"
        >{{ $t('customerForm.addItemPrice') }}</button>
      </div>
      <p v-if="hasDiscount" class="preset-hint">{{ $t('customerForm.itemPricesBlockedHint') }}</p>
      <div v-for="(row, idx) in priceRows" :key="idx" class="price-row" data-testid="customer-price-row">
        <select v-model="row.key" data-testid="customer-price-item">
          <option value="">{{ $t('customerForm.chooseCatalogItem') }}</option>
          <optgroup v-if="articles.length" :label="$t('catalog.articles')">
            <option v-for="a in articles" :key="`article:${a.id}`" :value="`article:${a.id}`">
              {{ a.name }}
            </option>
          </optgroup>
          <optgroup v-if="services.length" :label="$t('catalog.services')">
            <option v-for="s in services" :key="`service:${s.id}`" :value="`service:${s.id}`">
              {{ s.name }}
            </option>
          </optgroup>
        </select>
        <input
          v-model="row.unitPrice"
          type="number"
          min="0"
          step="0.01"
          data-testid="customer-price-input"
        />
        <button
          type="button"
          class="btn btn-small btn-danger"
          data-testid="customer-price-remove"
          :title="$t('customerForm.removeItemPrice')"
          @click="emit('remove-price', idx)"
        >&times;</button>
      </div>
    </div>

    <div class="form-group">
      <label for="customer-preferredTemplateId">{{ $t('customerForm.preferredTemplate') }}</label>
      <select id="customer-preferredTemplateId" v-model="form.preferredTemplateId">
        <option value="">{{ $t('customerForm.noPreferredTemplate') }}</option>
        <option v-for="tpl in templates" :key="tpl.id" :value="tpl.id">
          {{ tpl.name }}
        </option>
      </select>
    </div>

    <h3 class="billing-heading">{{ $t('customerForm.billingAddressHeading') }}</h3>
    <div class="form-row">
      <div class="form-group">
        <label for="customer-billingStreet">{{ $t('form.street') }}</label>
        <input id="customer-billingStreet" v-model="form.billingStreet" name="billingStreet" autocomplete="off" />
      </div>
      <div class="form-group small">
        <label for="customer-billingHouseNumber">{{ $t('form.houseNumber') }}</label>
        <input
          id="customer-billingHouseNumber"
          v-model="form.billingHouseNumber"
          name="billingHouseNumber"
          type="number"
          inputmode="numeric"
        />
      </div>
    </div>
    <div class="form-row">
      <div class="form-group small">
        <label for="customer-billingPostalCode">{{ $t('form.postalCode') }}</label>
        <input
          id="customer-billingPostalCode"
          v-model="form.billingPostalCode"
          name="billingPostalCode"
          inputmode="numeric"
          :required="billingRequired"
        />
      </div>
      <div class="form-group">
        <label for="customer-billingCity">{{ $t('form.city') }}</label>
        <input
          id="customer-billingCity"
          v-model="form.billingCity"
          name="billingCity"
          autocomplete="off"
          :required="billingRequired"
        />
      </div>
    </div>
  </fieldset>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { hasAnyBillingField } from '../../utils/documents/customerPresets.ts'

/** Editable customer price row in the form (`key` is `"article:<id>"` or `"service:<id>"`). */
export interface EditableCustomerPrice {
  key: string
  unitPrice: string | number
}

const form = defineModel<Record<string, unknown>>('form', { required: true })

const props = defineProps<{
  priceRows: EditableCustomerPrice[]
  articles: readonly { id?: number, name?: string }[]
  services: readonly { id?: number, name?: string }[]
  templates: readonly { id?: number, name?: string, documentTypeId?: number }[]
}>()

const emit = defineEmits<{
  'add-price': []
  'remove-price': [index: number]
}>()

const hasPrices = computed(() => props.priceRows.length > 0)
const hasDiscount = computed(() => {
  const val = form.value.discountPercent
  return val !== '' && val !== null && val !== undefined
})
const billingRequired = computed(() => hasAnyBillingField(form.value))
</script>

<style scoped>
.presets-section { border: 1px solid var(--color-border); border-radius: 8px; padding: var(--space-3); margin: var(--space-3) 0; }
.presets-section legend { font-weight: 600; color: var(--color-text-strong); padding: 0 var(--space-1); }
.form-row { display: flex; gap: 12px; }
.form-row .form-group { flex: 1; }
.form-row .form-group.small { flex: 0.4; }
.skonto-modes { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: var(--space-2); }
.radio-option { display: inline-flex; align-items: center; gap: 6px; font-weight: 400; margin: 0; cursor: pointer; }
.radio-option input { width: auto; }
.skonto-own-fields { margin-top: var(--space-1); }
.preset-hint { margin: var(--space-1) 0 0; color: var(--color-text-muted); font-size: 0.85em; }
.price-header { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: var(--space-2); }
.price-header label { margin-bottom: 0; }
.price-row { display: flex; gap: 8px; align-items: center; margin-bottom: var(--space-2); }
.price-row select { flex: 2; }
.price-row input { flex: 1; }
.billing-heading { margin: var(--space-3) 0 var(--space-2); font-size: 0.95em; color: var(--color-text-strong); }
</style>

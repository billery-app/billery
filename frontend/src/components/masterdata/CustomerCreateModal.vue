<template>
  <div v-if="visible" class="modal-backdrop" @click.self="cancel">
    <div class="modal-panel">
      <h2>{{ isEditMode ? $t('customerForm.edit') : $t('customers.new') }}</h2>
      <form @submit.prevent="submit">
        <fieldset class="form-fields" :disabled="!tenantWritable()">
          <div class="segmented customer-type" role="radiogroup" :aria-label="$t('customerForm.type')" data-testid="customer-type">
            <button
              v-for="type in CUSTOMER_TYPES"
              :key="type"
              type="button"
              role="radio"
              :aria-checked="form.customerType === type"
              :class="{ active: form.customerType === type }"
              :data-testid="`customer-type-${type}`"
              @click="form.customerType = type"
            >{{ $t(`customerForm.types.${type}`) }}</button>
          </div>
          <div v-if="company" class="form-group">
            <label for="customer-companyName">{{ $t('customerForm.companyName') }}</label>
            <input id="customer-companyName" v-model="form.companyName" name="companyName" autocomplete="organization" required />
          </div>
          <p v-if="company" class="contact-hint">{{ $t('customerForm.contactHint') }}</p>
          <div class="form-group">
            <label for="customer-firstName">{{ company ? $t('customerForm.contactFirstName') : $t('form.firstName') }}</label>
            <input id="customer-firstName" v-model="form.firstName" name="firstName" autocomplete="given-name" :required="!company" />
          </div>
          <div class="form-group">
            <label for="customer-lastName">{{ company ? $t('customerForm.contactLastName') : $t('form.lastName') }}</label>
            <input id="customer-lastName" v-model="form.lastName" name="lastName" autocomplete="family-name" :required="!company" />
          </div>
          <div class="form-group">
            <label for="customer-street">{{ $t('form.street') }}</label>
            <input id="customer-street" v-model="form.street" name="street" autocomplete="address-line1" @change="splitStreetAndNumber(form)" />
          </div>
          <div class="form-group">
            <label for="customer-houseNumber">{{ $t('form.houseNumber') }}</label>
            <input id="customer-houseNumber" v-model="form.houseNumber" name="houseNumber" autocomplete="off" inputmode="numeric" type="number" />
          </div>
          <div class="form-group">
            <label for="customer-postalCode">{{ $t('form.postalCode') }}</label>
            <input id="customer-postalCode" v-model="form.postalCode" name="postalCode" autocomplete="postal-code" inputmode="numeric" />
          </div>
          <div class="form-group">
            <label for="customer-city">{{ $t('form.city') }}</label>
            <input id="customer-city" v-model="form.city" name="city" autocomplete="address-level2" />
          </div>
          <div class="form-group">
            <label for="customer-phone">{{ $t('customerDetail.phone') }}</label>
            <input id="customer-phone" v-model="form.phone" name="phone" autocomplete="tel" type="tel" />
          </div>
          <div class="form-group">
            <label for="customer-email">{{ $t('customerDetail.email') }}</label>
            <input id="customer-email" v-model="form.email" name="email" autocomplete="email" type="email" />
          </div>
          <div class="form-group">
            <label for="customer-taxId">{{ $t('customerDetail.taxId') }}</label>
            <input id="customer-taxId" v-model="form.taxId" name="taxId" autocomplete="off" :placeholder="$t('customerForm.taxIdPlaceholder')" />
          </div>
          <div class="form-group">
            <label for="customer-buyerReference">{{ $t('customerDetail.buyerReference') }}</label>
            <input
              id="customer-buyerReference"
              v-model="form.buyerReference"
              name="buyerReference"
              autocomplete="off"
              :placeholder="$t('customerForm.buyerReferencePlaceholder')"
              data-testid="buyer-reference"
            />
          </div>
          <div class="form-group">
            <label for="customer-note">{{ $t('customerDetail.note') }}</label>
            <textarea id="customer-note" v-model="form.note" name="note" autocomplete="off"></textarea>
          </div>
          <CustomerPresetsSection
            v-model:form="form"
            :price-rows="priceRows"
            :articles="articles"
            :services="services"
            :templates="templates"
            @add-price="addPriceRow"
            @remove-price="removePriceRow"
          />
        </fieldset>
        <div class="form-actions">
          <button v-if="tenantWritable()" type="submit" class="btn btn-primary" data-tour="customer-form-save">{{ $t('common.save') }}</button>
          <button v-if="isEditMode && showDetailsAction" type="button" class="btn btn-secondary" @click="emit('details', customer.id)">{{ $t('customerDetail.title') }}</button>
          <button v-if="tenantWritable() && isEditMode && showDeleteAction" type="button" class="btn btn-danger" @click="emit('delete', customer.id)">{{ $t('common.delete') }}</button>
          <button type="button" class="btn btn-secondary" @click="cancel">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>
  </div>
</template>

<script setup>
import { tenantWritable } from '../../services/platform/session.js'
import { showToast } from '../../composables/useToast.ts'
import { splitStreetAndNumber } from '../../utils/addressFields.ts'
import { ref, watch, computed } from 'vue'
import { useI18n } from 'vue-i18n'
import customerAPI from '../../services/api/customerService.js'
import articleAPI from '../../services/api/articleService.js'
import templateAPI from '../../services/api/templateService.js'
import { cashDiscountModeOf, hasAnyBillingField, optionalNumber } from '../../utils/documents/customerPresets.ts'
import CustomerPresetsSection from './CustomerPresetsSection.vue'

const { t } = useI18n()

const props = defineProps({
  visible: Boolean,
  customer: {
    type: Object,
    default: null
  },
  showDeleteAction: { type: Boolean, default: false },
  showDetailsAction: { type: Boolean, default: false }
})

const emit = defineEmits(['update:visible', 'created', 'updated', 'delete', 'details'])

const isEditMode = computed(() => !!props.customer)

/** A new customer: a person until the user switches to a company. */
function emptyForm() {
  return {
    customerType: 'PERSON',
    companyName: '',
    firstName: '',
    lastName: '',
    street: '',
    houseNumber: null,
    postalCode: '',
    city: '',
    phone: '',
    email: '',
    taxId: '',
    note: '',
    buyerReference: '',
    paymentTermDays: '',
    cashDiscountMode: 'company',
    cashDiscountPercent: '',
    cashDiscountDays: '',
    discountPercent: '',
    billingStreet: '',
    billingHouseNumber: '',
    billingPostalCode: '',
    billingCity: '',
    preferredTemplateId: ''
  }
}

const form = ref(/** @type {Record<string, any>} */ (emptyForm()))
const priceRows = ref(/** @type {Array<{ key: string, unitPrice: string | number }>} */ ([]))
const articles = ref(/** @type {Array<Record<string, any>>} */ ([]))
const services = ref(/** @type {Array<Record<string, any>>} */ ([]))
const templates = ref(/** @type {Array<Record<string, any>>} */ ([]))

/** Person or company (#119); the names are a company's optional contact person. */
const CUSTOMER_TYPES = ['PERSON', 'COMPANY']
const company = computed(() => form.value.customerType === 'COMPANY')

async function loadPresetOptions() {
  const [a, s, tpls] = await Promise.allSettled([
    articleAPI.getArticles(),
    articleAPI.getServices(),
    templateAPI.getTemplates()
  ])
  articles.value = a.status === 'fulfilled' ? (a.value.data || []) : []
  services.value = s.status === 'fulfilled' ? (s.value.data || []) : []
  templates.value = tpls.status === 'fulfilled' ? (tpls.value.data || []) : []
}

function addPriceRow() { priceRows.value.push({ key: '', unitPrice: '' }) }
function removePriceRow(index) { priceRows.value.splice(index, 1) }

watch(() => props.visible, (newVal) => {
  if (newVal) {
    const src = props.customer
    if (src) {
      const mode = cashDiscountModeOf(src)
      form.value = {
        ...emptyForm(),
        ...src,
        paymentTermDays: src.paymentTermDays ?? '',
        cashDiscountMode: mode,
        cashDiscountPercent: mode === 'own' ? (src.cashDiscountPercent ?? '') : '',
        cashDiscountDays: mode === 'own' ? (src.cashDiscountDays ?? '') : '',
        discountPercent: src.discountPercent ?? '',
        billingStreet: src.billingStreet ?? '',
        billingHouseNumber: src.billingHouseNumber ?? '',
        billingPostalCode: src.billingPostalCode ?? '',
        billingCity: src.billingCity ?? '',
        preferredTemplateId: src.preferredTemplateId ?? ''
      }
    } else {
      form.value = emptyForm()
    }
    priceRows.value = Array.isArray(src?.itemPrices)
      ? src.itemPrices.map(p => ({ key: `${String(p.itemType).toLowerCase()}:${p.itemId}`, unitPrice: p.unitPrice }))
      : []
    void loadPresetOptions()
  }
})

function cancel() {
  emit('update:visible', false)
}

function parsePriceRows() {
  const items = []
  for (const row of priceRows.value) {
    const [itemType, rawId] = String(row.key || '').split(':')
    const itemId = Number(rawId)
    const unitPrice = optionalNumber(row.unitPrice)
    if ((itemType !== 'article' && itemType !== 'service') || !itemId || unitPrice === null || unitPrice < 0) {
      return null
    }
    items.push({ itemType, itemId, unitPrice })
  }
  return items
}

function buildPayload(itemPrices) {
  const { cashDiscountMode, ...rest } = form.value
  const cashDiscountPercent = cashDiscountMode === 'none'
    ? 0
    : cashDiscountMode === 'own'
      ? optionalNumber(form.value.cashDiscountPercent)
      : null
  const cashDiscountDays = cashDiscountMode === 'own'
    ? optionalNumber(form.value.cashDiscountDays)
    : null
  return {
    ...rest,
    paymentTermDays: optionalNumber(form.value.paymentTermDays),
    cashDiscountPercent,
    cashDiscountDays,
    discountPercent: optionalNumber(form.value.discountPercent),
    billingHouseNumber: optionalNumber(form.value.billingHouseNumber),
    preferredTemplateId: optionalNumber(form.value.preferredTemplateId),
    itemPrices
  }
}

async function submit() {
  if (hasAnyBillingField(form.value)
    && (!String(form.value.billingPostalCode ?? '').trim() || !String(form.value.billingCity ?? '').trim())) {
    showToast(t('errors.customer.billingAddressIncomplete'), { kind: 'error' })
    return
  }
  const itemPrices = parsePriceRows()
  if (itemPrices === null) {
    showToast(t('customerForm.incompleteItemPrice'), { kind: 'error' })
    return
  }
  const payload = buildPayload(itemPrices)
  try {
    if (isEditMode.value && props.customer) {
      const response = await customerAPI.updateCustomer(props.customer.id, payload)
      emit('updated', response.data)
    } else {
      const response = await customerAPI.createCustomer(payload)
      emit('created', response.data)
    }
    cancel()
  } catch (error) {
    console.error('Failed to save customer:', error)
    const reason = error?.response?.data?.message || /** @type {Error} */ (error).message
    showToast(t('customerForm.saveFailed', { reason }), { kind: 'error' })
  }
}
</script>

<style scoped>
.customer-type { margin-bottom: var(--space-3); }
.contact-hint { margin: 0 0 var(--space-2); color: var(--color-text-muted); font-size: 0.9em; }
</style>

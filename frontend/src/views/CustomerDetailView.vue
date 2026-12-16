<template>
  <div class="customer-detail">
    <div class="header">
      <button class="btn btn-secondary" @click="goBack">{{ $t('customerDetail.back') }}</button>
      <h1>{{ $t('customerDetail.title') }}</h1>
    </div>

    <div v-if="loading" class="loading">{{ $t('customerDetail.loading') }}</div>
    <div v-if="error" class="error">{{ error }}</div>

    <div v-if="customer && !loading" class="content">
      <CustomerInfoCard :customer="customer">
        <div class="actions">
          <button class="btn btn-primary" @click="editCustomer">{{ $t('common.edit') }}</button>
          <button class="btn btn-success" @click="createDocument()">{{ $t('dashboard.quick.invoice') }}</button>
          <button class="btn btn-secondary" @click="createDocument('offer')">{{ $t('dashboard.quick.offer') }}</button>
          <button class="btn btn-secondary" @click="createDocument('cost-calculation')">{{ $t('dashboard.quick.costCalculation') }}</button>
        </div>
      </CustomerInfoCard>

      <!-- Statistics -->
      <div class="stats-grid">
        <div class="card stat-card">
          <h3>{{ $t('customerDetail.revenue') }}</h3>
          <p class="stat-value">{{ formatCurrency(totalRevenue) }}</p>
        </div>
        <div class="card stat-card">
          <h3>{{ $t('customerDetail.open') }}</h3>
          <p class="stat-value" :class="{ 'negative': openAmount > 0 }">{{ formatCurrency(openAmount) }}</p>
        </div>
        <div class="card stat-card">
          <h3>{{ $t('customerDetail.invoiceCount') }}</h3>
          <p class="stat-value">{{ invoiceCount }}</p>
        </div>
        <div class="card stat-card">
          <h3>{{ $t('customerDetail.offerCount') }}</h3>
          <p class="stat-value">{{ offerCount }}</p>
        </div>
        <div class="card stat-card">
          <h3>{{ $t('customerDetail.calculationCount') }}</h3>
          <p class="stat-value">{{ costCalcCount }}</p>
        </div>
      </div>

      <UnbilledWorkPanel :customer-id="customer.id" />

      <!-- Documents Section -->
        <div class="card documents-section">
        <h2>{{ $t('nav.documents') }}</h2>
        <div class="tabs">
          <button 
            :class="['tab-btn', { active: activeTab === 'invoices' }]" 
            @click="activeTab = 'invoices'"
          >
            {{ $t('search.invoices', { count: invoiceCount }) }}
          </button>
          <button 
            :class="['tab-btn', { active: activeTab === 'offers' }]" 
            @click="activeTab = 'offers'"
          >
            {{ $t('search.offers', { count: offerCount }) }}
          </button>
          <button 
            :class="['tab-btn', { active: activeTab === 'costCalculations' }]" 
            @click="activeTab = 'costCalculations'"
          >
            {{ $t('search.calculations', { count: costCalcCount }) }}
          </button>
        </div>

        <div v-if="activeTab === 'invoices'" class="tab-content">
          <CustomerDocumentTable
            :documents="trueInvoices" :number-label="$t('documents.columns.invoiceNumber')" :deadline-label="$t('dashboard.columns.due')"
            :table-label="$t('customerDetail.invoiceTable')" :empty-text="$t('customerDetail.noInvoices')" :row-name="$t('dashboard.invoice')"
            @open="viewInvoice"
          />
        </div>
        <div v-if="activeTab === 'offers'" class="tab-content">
          <CustomerDocumentTable
            :documents="offers" :number-label="$t('customerDetail.offerNumber')" :deadline-label="$t('documents.columns.validUntil')"
            :table-label="$t('customerDetail.offerTable')" :empty-text="$t('customerDetail.noOffers')" :row-name="$t('search.offer')"
            @open="viewInvoice"
          />
        </div>
        <div v-if="activeTab === 'costCalculations'" class="tab-content">
          <CustomerDocumentTable
            :documents="costCalculations" :number-label="$t('customerDetail.calculationNumber')" deadline-label=""
            :table-label="$t('customerDetail.calculationTable')" :empty-text="$t('customerDetail.noCalculations')" :row-name="$t('search.calculation')"
            @open="viewInvoice"
          />
        </div>
        <button v-if="hasMore" type="button" class="btn btn-secondary load-more" @click="loadPage(activeTab, pages[activeTab].page + 1)">
          {{ $t('customerDetail.loadMore') }}
        </button>
      </div>
    </div>

    <!-- Customer Edit Modal -->
    <CustomerCreateModal
      v-model:visible="showEditModal"
      :customer="customer"
      @updated="onCustomerUpdated"
    />
    
    <!-- Document View Modal -->
    <DocumentViewModal
      v-model:visible="showInvoiceModal"
      :invoice-id="selectedInvoiceId"
      :list-actions="selectedDocumentActions"
      @status-updated="loadData"
      @cloned="loadData"
      @convert-to-invoice="convertFromDocumentModal"
      @convert-to-offer="convertFromDocumentModal"
    />
    <ConvertModal
      v-model:visible="showConvertModal"
      :source="documentToConvert"
      :target-type="convertTargetType"
      @convert="onConvert"
    />

  </div>
</template>

<script>
import { formatCurrency } from '../utils/format.ts'
import { numberParam } from '../utils/route.ts'
import customerAPI from '../services/api/customerService.js'
import CustomerCreateModal from '../components/masterdata/CustomerCreateModal.vue'
import CustomerInfoCard from '../components/masterdata/CustomerInfoCard.vue'
import CustomerDocumentTable from '../components/masterdata/CustomerDocumentTable.vue'
import UnbilledWorkPanel from '../components/masterdata/UnbilledWorkPanel.vue'
import DocumentViewModal from '../components/documents/DocumentViewModal.vue'
import ConvertModal from '../components/documents/ConvertModal.vue'
import { isAccepted as _isAccepted } from '../utils/documents/documentStatus.ts'
import { isOffer, isCostCalc } from '../data/documentTypes.ts'
import { convertDocument } from '../utils/documents/documentConversion.ts'
import { useCustomerDocuments } from '../composables/useCustomerDocuments.ts'

export default {
  name: 'CustomerDetailView',
  components: { CustomerCreateModal, CustomerInfoCard, CustomerDocumentTable, DocumentViewModal, ConvertModal, UnbilledWorkPanel },
  // figures summed on the server and one page per tab, never every document (Prüfbericht F7)
  setup() {
    return useCustomerDocuments()
  },
  data() {
    return {
      customer: null,
      loading: false,
      error: null,
      activeTab: /** @type {import('@/composables/useCustomerDocuments.ts').CardTab} */ ('invoices'),
      showEditModal: false,
      showInvoiceModal: false,
      selectedInvoiceId: null,
      selectedDocument: null,
      showConvertModal: false,
      documentToConvert: null,
      convertTargetType: /** @type {import('@/utils/documents/documentConversion.ts').ConversionTarget} */ (1),

    }
  },
  computed: {
    customerId() {
      return numberParam(this.$route.params.id)
    },
    // Issued, not cancelled invoices (1, 4, 5); offers and cost calculations still in play
    // (draft, sent, accepted): the server picks them (CustomerDocumentsController)
    trueInvoices() {
      return this.pages.invoices.items
    },
    offers() {
      return this.pages.offers.items
    },
    costCalculations() {
      return this.pages.costCalculations.items
    },
    invoiceCount() { return this.summary?.invoices ?? 0 },
    offerCount() { return this.summary?.offers ?? 0 },
    costCalcCount() { return this.summary?.calculations ?? 0 },
    // Money actually received (sum of recorded payments, partial ones included)
    totalRevenue() {
      return Number(this.summary?.received ?? 0)
    },
    openAmount() {
      return Number(this.summary?.open ?? 0)
    },
    hasMore() {
      return this.hasMoreIn(this.activeTab)
    },
    selectedDocumentActions() {
      const document = this.selectedDocument
      return {
        convertToInvoice: !!document && isOffer(document.documentTypeId) && _isAccepted(document.documentStatusId),
        convertToOffer: !!document && isCostCalc(document.documentTypeId) && _isAccepted(document.documentStatusId)
      }
    }
  },
  watch: {
    /** Another customer opened from this card (search, back button): nothing of the old one stays. */
    customerId(id, previous) {
      if (id === previous) return
      this.clearCard()
      Object.assign(this, {
        customer: null, selectedDocument: null, selectedInvoiceId: null, error: null,
        showInvoiceModal: false, showEditModal: false, showConvertModal: false, documentToConvert: null
      })
      this.loadData()
    },
    /** A tab is loaded when it is first opened. */
    activeTab(tab) {
      if (this.customer && this.pages[tab].page < 0) this.loadPage(tab, 0)
    }
  },
  mounted() {
    this.loadData()
  },
  methods: {
    async loadData() {
      const id = this.customerId
      this.loading = true
      try {
        const [customerResponse, card] = await Promise.all([customerAPI.getCustomer(id), this.fetchCard(id, this.activeTab)])
        if (id !== this.customerId) return // a later customer was opened meanwhile
        this.customer = customerResponse.data
        this.clearCard(card.summary)
        this.setPage(this.activeTab, card.first)
      } catch (err) {
        if (id === this.customerId) this.error = this.$t('customerDetail.loadFailed', { reason: err.message })
      } finally {
        if (id === this.customerId) this.loading = false
      }
    },
    /**
     * Loads one page of a tab; page 0 replaces what the tab shows, a later page is appended.
     * @param {import('@/composables/useCustomerDocuments.ts').CardTab} tab
     * @param {number} page - 0-based
     */
    async loadPage(tab, page) {
      const id = this.customerId
      try {
        const data = await this.fetchPage(id, tab, page)
        if (id === this.customerId) this.setPage(tab, data)
      } catch (err) {
        if (id === this.customerId) this.error = this.$t('customerDetail.loadFailed', { reason: err.message })
      }
    },
    /**
     * @param {import('@/composables/useCustomerDocuments.ts').CardTab} tab
     * @param {import('@/api/types.js').InvoicePageDto} data
     */
    setPage(tab, data) {
      const selected = this.showPage(tab, data).find(document => document.id === this.selectedInvoiceId)
      if (selected) this.selectedDocument = selected
    },
    goBack() {
      this.$router.push('/customers')
    },
    editCustomer() {
      this.showEditModal = true
    },
    onCustomerUpdated() {
      this.showEditModal = false
      this.loadData()
    },
    /**
     * A new document for the customer on the card (not the route, which may already name the
     * next one while it loads, Prüfbericht F3).
     * @param {string} [type] - `offer` or `cost-calculation`; an invoice without
     */
    createDocument(type) {
      if (!this.customer) return
      const query = { create: 'true', customerId: this.customer.id, ...(type ? { type } : {}) }
      this.$router.push({ path: '/invoices', query })
    },
    viewInvoice(document) {
      this.selectedDocument = document
      this.selectedInvoiceId = document.id
      this.showInvoiceModal = true
    },
    convertFromDocumentModal(document) {
      this.showInvoiceModal = false
      if (isOffer(document.documentTypeId)) this.convertToInvoice(document)
      else this.convertToOffer(document)
    },
    convertToInvoice(offer) {
      this.documentToConvert = offer
      this.convertTargetType = 1
      this.showConvertModal = true
    },
    convertToOffer(calc) {
      this.documentToConvert = calc
      this.convertTargetType = 2
      this.showConvertModal = true
    },
    async onConvert(dates) {
      try {
        await convertDocument(this.documentToConvert, dates)
        this.showConvertModal = false
        this.documentToConvert = null
        this.loadData()
      } catch (err) {
        this.error = this.$t('documents.convertFailed', { reason: err.message })
      }
    },
    formatCurrency
  }
}
</script>

<style scoped>
.load-more {
  margin-top: 12px;
}

.customer-detail {
  padding: 20px;
  max-width: 1200px;
  margin: 0 auto;
}

.header {
  display: flex;
  align-items: center;
  gap: 20px;
  margin-bottom: 30px;
}

h1 {
  margin: 0;
}

.content {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.stats-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 15px;
}

.stat-card {
  padding: 15px;
  text-align: center;
}

.stat-card h3 {
  margin: 0 0 10px 0;
  font-size: 0.9em;
  color: var(--color-text-muted);
}

.stat-value {
  margin: 0;
  font-size: 1.5em;
  font-weight: bold;
  color: var(--color-text);
}

.stat-value.negative {
  color: var(--color-danger);
}

.documents-section h2 {
  margin: 0 0 20px 0;
}

.tabs {
  display: flex;
  gap: 10px;
  margin-bottom: 20px;
  border-bottom: 1px solid var(--color-border);
}

.tab-btn {
  padding: 10px 20px;
  border: none;
  background: none;
  cursor: pointer;
  border-bottom: 2px solid transparent;
  font-size: 14px;
}

.tab-btn.active {
  border-bottom-color: var(--color-primary);
  color: var(--color-primary);
  font-weight: bold;
}

.tab-btn:hover {
  background: var(--color-surface-muted);
}

.loading, .error {
  padding: 40px;
  text-align: center;
}

.error {
  color: var(--color-danger);
}

@media (max-width: 600px) {
  .customer-detail { padding: 12px; }
  .header { align-items: flex-start; flex-direction: column; gap: 10px; margin-bottom: 20px; }
  .info-card, .documents-section { padding: 14px; }
  .actions { display: grid; grid-template-columns: minmax(0, 1fr); }
  .actions button { min-height: 42px; }
  .tabs { overflow-x: auto; white-space: nowrap; }
  .tab-btn { flex: 0 0 auto; padding: 10px 12px; }
}
</style>

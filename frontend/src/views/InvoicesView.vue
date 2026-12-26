<template>
  <div class="invoices" :data-tour-active-tab="documentTypeTab">
    <InvoiceToolbar
      v-model:show-archived="showArchived"
      v-model:search-query="searchQuery"
      v-model:selected-year="selectedYear"
      v-model:selected-filter="selectedFilter"
      :document-type-tabs="documentTypeTabs"
      :document-type-tab="documentTypeTab"
      :page-title="pageTitle"
      :new-button-label="newButtonLabel"
      :available-years="availableYears"
      :filter-options="filterOptions"
      @switch="switchDocumentTypeTab"
      @create="openCreateModal"
    />
    <div v-if="loading" class="loading">{{ $t('documents.loading') }}</div>
    <div v-if="listError" class="error">{{ listError }}</div>
    <div v-if="error" class="error">{{ error }}</div>
    <InvoiceTable
      v-if="invoices.length"
      :invoices="invoices"
      :document-type="tabToDocType(documentTypeTab)"
      :is-invoice-tab="isInvoiceTab"
      @open="viewInvoice"
    />
    <DocumentPager :page="page" :page-size="pageSize" :total="total" :loading="loading" @change="goToPage" />
    <div v-if="!invoices.length && !loading && !listError" class="no-data">
      {{ emptyStateMessage }}
    </div>

    <DocumentModal
      v-model:visible="showModal"
      :articles="articles"
      :services="services"
      :invoice="editingInvoice ?? undefined"
      :document-type="newDocumentType"
      :initial-customer-id="selectedCustomerId ?? undefined"
      @created="onInvoiceCreated"
      @updated="onInvoiceUpdated"
      @reload-articles="loadArticles"
      @reload-services="loadServices"
    />
    <DocumentViewModal
      v-model:visible="showInvoiceModal"
      :invoice-id="selectedInvoiceId ?? undefined"
      :list-actions="selectedInvoiceActions"
      @status-updated="onDocumentStatusUpdated"
      @cloned="loadInvoices"
      @open-document="loadInvoiceForView"
      @edit-request="editFromDocumentModal"
      @archive-request="archiveFromDocumentModal"
      @restore-request="restoreFromDocumentModal"
      @delete-request="deleteFromDocumentModal"
      @convert-to-invoice="convertFromDocumentModal"
      @convert-to-offer="convertFromDocumentModal"
    />
    <ConvertModal
      v-model:visible="showConvertModal"
      :source="documentToConvert ?? undefined"
      :target-type="convertTargetType"
      @convert="onConvert"
    />
  </div>
</template>

<script lang="ts">
import { tenantWritable } from '../services/platform/session.js'
import { defineComponent, type WatchStopHandle } from 'vue'
import type { InvoiceDto, InvoicePageDto, ArticleDto, ServiceDto } from '@/api/types.js'
import type { ConversionTarget } from '../utils/documents/documentConversion.ts'
import InvoiceToolbar from './InvoiceToolbar.vue'
import InvoiceTable from './InvoiceTable.vue'
import { numberParam, param } from '../utils/route.ts'
import invoiceAPI from '../services/api/invoiceService.js'
import articleAPI from '../services/api/articleService.js'
import DocumentPager from '../components/documents/DocumentPager.vue'
import DocumentModal from '../components/documents/DocumentModal.vue'
import DocumentViewModal from '../components/documents/DocumentViewModal.vue'
import ConvertModal from '../components/documents/ConvertModal.vue'
import { askConfirm } from '../composables/useConfirm.ts'
import { paymentChanges } from '../utils/documents/paymentEvents.ts'
import { useDocumentType } from '../composables/useDocumentType.js'
import { isSent as _isSent, isAccepted as _isAccepted, isDraft as _isDraft, isConverted as _isConverted, CANCELLED, CONVERTED } from '../utils/documents/documentStatus.ts'
import { INVOICE as _INVOICE, OFFER as _OFFER, COST_CALCULATION as _COST_CALCULATION, isBookkeepingRecord } from '../data/documentTypes.ts'
import { convertDocument } from '../utils/documents/documentConversion.ts'
import { TOUR_CLEANUP_EVENT, notifyDocumentConverted, notifyDocumentCreated } from '../utils/tour/guidedTour.ts'

export default defineComponent({
  name: 'InvoicesView',
  components: { DocumentPager, DocumentModal, DocumentViewModal, ConvertModal, InvoiceToolbar, InvoiceTable },
  data() {
    return {
      // not shown: the debounce timer of the search, the number of the latest list request (an
      // older answer is dropped) and the stop handle of the route watcher
      searchTimer: null as null | ReturnType<typeof setTimeout>,
      listRequest: 0,
      routeWatcher: null as null | WatchStopHandle,
      // One page of the list, filtered by the backend (GET /api/invoices/page).
      invoices: [] as InvoiceDto[],
      page: 0,
      pageSize: 50,
      total: 0,
      years: [] as number[],
      articles: [] as ArticleDto[],
      services: [] as ServiceDto[],
      searchQuery: '',
      selectedYear: new Date().getFullYear() as number | '',
      selectedFilter: '',
      listReady: false,
      loading: false,
      isLoadingData: false,
      error: null as null | string,
      listError: null as null | string,
      showModal: false,
      editingInvoice: null as null | InvoiceDto,
      showArchived: false,
      newDocumentType: 1,
      documentTypeTab: 'invoice',
      selectedCustomerId: null as null | number,
      showInvoiceModal: false,
      selectedInvoiceId: null as null | number | undefined,
      selectedInvoice: null as null | InvoiceDto,
      showConvertModal: false,
      documentToConvert: null as null | InvoiceDto,
      convertTargetType: 1 as ConversionTarget,
      INVOICE: _INVOICE,
      OFFER: _OFFER,
      COST_CALCULATION: _COST_CALCULATION,
      CANCELLED,
      CONVERTED
    }
  },
  computed: {
    dt() {
      return useDocumentType()
    },
    documentTypeTabs() {
      return this.dt.documentTypeTabs.value
    },
    activeDocTypes() {
      return this.dt.activeDocTypes(this.documentTypeTab)
    },
    isInvoiceTab() {
      return this.dt.isInvoiceType(this.tabToDocType(this.documentTypeTab))
    },
    pageTitle() {
      return this.dt.pageTitle(this.documentTypeTab)
    },
    newButtonLabel() {
      return this.dt.newButtonLabel(this.documentTypeTab)
    },
    filterOptions() {
      return this.dt.statusFilterOptions(this.tabToDocType(this.documentTypeTab))
    },
    emptyStateMessage() {
      return this.dt.emptyMessage(this.documentTypeTab, this.showArchived)
    },
    /** Years with documents (from the backend); the selected one stays selectable. */
    availableYears() {
      const years = new Set(this.years)
      if (this.selectedYear) years.add(this.selectedYear)
      return Array.from(years).sort((a, b) => b - a)
    },
    /** Everything the backend filters by; a change starts again at page 1. */
    listFilters() {
      return [this.documentTypeTab, this.showArchived, this.selectedYear, this.selectedFilter].join('|')
    },
    selectedInvoiceActions() {
      const invoice = this.selectedInvoice
      if (!invoice) return {}
      const draft = this.isDraft(invoice.documentStatusId)
      return {
        billing: true,
        edit: !this.showArchived
          && invoice.documentStatusId !== this.CANCELLED
          && invoice.documentStatusId !== this.CONVERTED
          && this.isEditable(invoice),
        archive: !this.showArchived && !draft,
        restore: this.showArchived,
        delete: draft,
        convertToInvoice: !this.showArchived && invoice.documentTypeId === this.OFFER && this.isAccepted(invoice.documentStatusId),
        convertToOffer: !this.showArchived && invoice.documentTypeId === this.COST_CALCULATION && this.isAccepted(invoice.documentStatusId)
      }
    }
  },
  watch: {
    listFilters() {
      if (!this.listReady) return
      this.page = 0
      this.loadInvoices()
    },
    searchQuery() {
      if (!this.listReady) return
      if (this.searchTimer !== null) clearTimeout(this.searchTimer)
      this.searchTimer = setTimeout(() => {
        this.page = 0
        this.loadInvoices()
      }, 300)
    }
  },
  async mounted() {
    this.setupRouteWatch()
    // "Bezahlt" and its undo; with an "Offen" filter the row (and its button) is gone by the undo
    this.$watch(() => paymentChanges.value, () => this.loadInvoices())
    window.addEventListener(TOUR_CLEANUP_EVENT, this.onTourCleanedUp)
    // Apply tab / filter / year from the URL first, so the first page is loaded with them.
    this.handleRouteQuery()
    await this.loadData()
    this.listReady = true
  },
  beforeUnmount() {
    window.removeEventListener(TOUR_CLEANUP_EVENT, this.onTourCleanedUp)
    this.routeWatcher?.()
    if (this.searchTimer !== null) clearTimeout(this.searchTimer)
  },
  methods: {
    setupRouteWatch() {
      this.routeWatcher = this.$watch(
        () => this.$route.query,
        () => this.handleRouteQuery(),
        { deep: true }
      )
    },
    handleRouteQuery() {
      let type = param(this.$route.query.type)
      if (type === 'cost-calculation') type = 'costCalculation'
      if (type) this.documentTypeTab = type
      this.newDocumentType = this.tabToDocType(this.documentTypeTab)

      if (tenantWritable() && this.$route.query.create === 'true') {
        this.selectedCustomerId = numberParam(this.$route.query.customerId)
        this.openCreateModal()
      }
      // Only keys the current tab offers: an unknown key (an old link) would be refused by the
      // backend, so it falls back to "all statuses".
      const filter = param(this.$route.query.filter)
      if (filter) {
        this.selectedFilter = this.filterOptions.some(opt => opt.value === filter) ? filter : ''
      }
      const year = numberParam(this.$route.query.year)
      if (year || param(this.$route.query.year) === 'all') this.selectedYear = year || ''
      const editId = numberParam(this.$route.query.edit)
      if (editId && tenantWritable()) this.loadInvoiceForEdit(editId)
      else if (editId) this.loadInvoiceForView(editId)
      const viewId = numberParam(this.$route.query.view)
      if (viewId) {
        this.loadInvoiceForView(viewId)
      }
    },
    tabToDocType(key: string) {
      const dt = this.dt.getDocumentType(key)
      return dt ? dt.id : 1
    },
    switchDocumentTypeTab(key: string) {
      this.documentTypeTab = key
      this.newDocumentType = this.tabToDocType(key)
      this.selectedFilter = ''
    },
    async loadData() {
      if (this.isLoadingData) return
      this.isLoadingData = true
      this.loading = true
      try {
        await Promise.all([
          this.loadInvoices(),
          this.loadArticles(),
          this.loadServices()
        ])
      } catch (err) {
        console.error('Error loading data:', err)
      } finally {
        this.loading = false
        this.isLoadingData = false
      }
    },
    /**
     * Loads the current page with the current filters. A response that arrives after a newer
     * request was started is dropped, so fast typing or clicking cannot show a stale page.
     */
    async loadInvoices(): Promise<void> {
      const request = ++this.listRequest
      try {
        const response = await invoiceAPI.getInvoicePage({
          page: this.page,
          size: this.pageSize,
          types: this.activeDocTypes,
          archived: this.showArchived,
          year: this.selectedYear,
          q: this.searchQuery.trim(),
          status: this.selectedFilter
        })
        if (request !== this.listRequest) return
        const { items, total, years } = response.data as Required<InvoicePageDto>
        this.listError = null
        this.invoices = items
        this.total = total
        this.years = years
        if (!items.length && this.page > 0 && total > 0) {
          // The page became empty (e.g. its last document was archived): show the last page.
          this.page = Math.ceil(total / this.pageSize) - 1
          return this.loadInvoices()
        }
        await this.refreshSelectedInvoice(items)
      } catch (err) {
        if (request === this.listRequest) {
          this.invoices = []
          this.total = 0
          this.listError = this.$t('documents.loadFailed', { reason: (err as Error).message })
        }
      }
    },
    goToPage(page: number) {
      this.page = page
      this.loadInvoices()
    },
    async loadArticles() {
      const response = await articleAPI.getArticles()
      this.articles = response.data
    },
    async loadServices() {
      const response = await articleAPI.getServices()
      this.services = response.data
    },
    openCreateModal() {
      this.editingInvoice = null
      this.showModal = true
    },
    editInvoice(invoice: InvoiceDto) {
      this.loadInvoiceForEdit(invoice.id as number)
    },
    async loadInvoiceForEdit(id: number) {
      try {
        const response = await invoiceAPI.getInvoice(id)
        this.editingInvoice = response.data
        this.showModal = true
      } catch (err) {
        this.error = this.$t('common.loadFailed', { reason: (err as Error).message })
      }
    },
    async loadInvoiceForView(id: number) {
      try {
        const response = await invoiceAPI.getInvoice(id)
        this.viewInvoice(response.data)
      } catch (err) {
        this.error = this.$t('common.loadFailed', { reason: (err as Error).message })
      }
    },
    onInvoiceCreated(created: InvoiceDto, closeEditor = true) {
      if (closeEditor) this.showModal = false
      this.loadInvoices()
      notifyDocumentCreated(created)
    },
    onTourCleanedUp() {
      this.showInvoiceModal = false
      this.showModal = false
      this.showConvertModal = false
      this.loadData()
    },
    onInvoiceUpdated(_updated: InvoiceDto, closeEditor = true) {
      if (closeEditor) this.showModal = false
      if (closeEditor) this.editingInvoice = null
      this.loadInvoices()
    },
    async deleteInvoice(id: number) {
      if (!(await askConfirm({ message: this.$t('common.confirmDelete'), confirmLabel: this.$t('common.delete'), danger: true }))) return
      try {
        await invoiceAPI.deleteInvoice(id)
        if (this.selectedInvoiceId === id) this.showInvoiceModal = false
        this.loadInvoices()
      } catch (err) {
        this.error = this.$t('common.deleteFailed', { reason: (err as Error).message })
      }
    },
    async archiveInvoice(id: number) {
      try {
        await invoiceAPI.archiveInvoice(id)
        if (this.selectedInvoiceId === id) this.showInvoiceModal = false
        this.loadInvoices()
      } catch (err) {
        this.error = this.$t('documents.archiveFailed', { reason: (err as Error).message })
      }
    },
    async unarchiveInvoice(id: number) {
      try {
        await invoiceAPI.unarchiveInvoice(id)
        if (this.selectedInvoiceId === id) this.showInvoiceModal = false
        this.loadInvoices()
      } catch (err) {
        this.error = this.$t('documents.restoreFailed', { reason: (err as Error).message })
      }
    },
    viewInvoice(invoice: InvoiceDto) {
      this.selectedInvoice = invoice
      this.selectedInvoiceId = invoice.id
      this.showInvoiceModal = true
    },
    /**
     * Keeps the open document (its list actions depend on it) current after a reload. It may be on
     * another page or filtered out, so it is fetched on its own then.
     */
    async refreshSelectedInvoice(invoices: InvoiceDto[]) {
      if (!this.selectedInvoiceId || !this.showInvoiceModal) return
      const refreshed = invoices.find(invoice => invoice.id === this.selectedInvoiceId)
      if (refreshed) {
        this.selectedInvoice = refreshed
        return
      }
      try {
        this.selectedInvoice = (await invoiceAPI.getInvoice(this.selectedInvoiceId)).data
      } catch {
        // Deleted meanwhile: keep the last known state; the modal reports its own errors.
      }
    },
    async onDocumentStatusUpdated() {
      await this.loadInvoices()
    },
    editFromDocumentModal(invoice: InvoiceDto) {
      this.showInvoiceModal = false
      this.editInvoice(invoice)
    },
    archiveFromDocumentModal(id: number) {
      this.archiveInvoice(id)
    },
    restoreFromDocumentModal(id: number) {
      this.unarchiveInvoice(id)
    },
    deleteFromDocumentModal(id: number) {
      this.deleteInvoice(id)
    },
    convertFromDocumentModal(invoice: InvoiceDto) {
      this.showInvoiceModal = false
      if (invoice.documentTypeId === this.OFFER) this.convertToInvoice(invoice)
      else this.convertToOffer(invoice)
    },
    convertToInvoice(offer: InvoiceDto) {
      this.documentToConvert = offer
      this.convertTargetType = 1
      this.showConvertModal = true
    },
    convertToOffer(calc: InvoiceDto) {
      this.documentToConvert = calc
      this.convertTargetType = 2
      this.showConvertModal = true
    },
    async onConvert(dates: Parameters<typeof convertDocument>[1]) {
      try {
        const targetType = this.convertTargetType
        const created = await convertDocument(this.documentToConvert as InvoiceDto, dates)
        this.showConvertModal = false
        this.documentToConvert = null
        this.loadInvoices()
        notifyDocumentConverted({
          targetId: created?.id,
          targetType,
          invoiceNumber: created?.invoiceNumber
        })
      } catch (err) {
        this.error = this.$t('documents.convertFailed', { reason: (err as Error).message })
      }
    },
    async updateStatus(id: number, statusId: number) {
      try {
        await invoiceAPI.updateInvoiceStatus(id, statusId)
        this.loadInvoices()
      } catch (err) {
        this.error = this.$t('documents.statusFailed', { reason: (err as Error).message })
      }
    },
    isDraft(statusId: number | undefined) { return _isDraft(statusId) },
    /**
     * Issued invoices and credit notes are frozen (GoBD): only drafts open in
     * the editor. Offers and cost calculations stay editable as before.
     */
    isEditable(doc: InvoiceDto) {
      return !isBookkeepingRecord(doc.documentTypeId) || _isDraft(doc.documentStatusId)
    },
    isSent(statusId: number | undefined) { return _isSent(statusId) },
    isAccepted(statusId: number | undefined) { return _isAccepted(statusId) },
    isConverted(statusId: number | undefined) { return _isConverted(statusId) }
  }
})
</script>

<style scoped>
.invoices { box-sizing: border-box; width: 100%; max-width: 100%; min-width: 0; padding: 20px; }
.loading, .error, .no-data { padding: 20px; text-align: center; }
.error { color: var(--color-danger); }

@media (max-width: 600px) {
  .invoices { padding: 12px; }
}
</style>

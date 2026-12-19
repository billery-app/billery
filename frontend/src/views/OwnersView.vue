<template>
  <div class="owners">
    <SettingsGroupHeader area-id="owners" />
    <div class="filters">
      <input v-model="searchQuery" type="text" :placeholder="$t('common.search')" class="search-input" />
      <!-- One owner per company (the database refuses a second): offered only while there is none. -->
      <button v-if="!loading && !owners.length" class="btn btn-primary" data-tour="owner-new" @click="openCreateModal">{{ $t('owners.new') }}</button>
    </div>
    <div v-if="loading" class="loading">{{ $t('owners.loading') }}</div>
    <div v-if="error" class="error">{{ error }}</div>
    <div v-if="filteredOwners.length" class="table-scroll" role="region" :aria-label="$t('owners.tableLabel')" tabindex="0">
    <table class="data-table">
      <thead>
        <tr>
          <th>{{ $t('common.columns.id') }}</th>
          <th>{{ $t('common.columns.name') }}</th>
          <th>{{ $t('common.columns.company') }}</th>
          <th>{{ $t('common.columns.address') }}</th>
          <th>{{ $t('common.columns.phone') }}</th>
          <th>{{ $t('common.columns.email') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="owner in filteredOwners"
          :key="owner.id"
          class="clickable-row"
          tabindex="0"
          :aria-label="$t('owners.edit', { name: `${owner.firstName} ${owner.lastName}` })"
          @click="editOwner(owner)"
          @keydown.enter.prevent="editOwner(owner)"
          @keydown.space.prevent="editOwner(owner)"
        >
          <td>{{ owner.id }}</td>
          <td>{{ owner.firstName }} {{ owner.lastName }}</td>
          <td>{{ owner.companyName }} {{ owner.companyType }}</td>
          <td>{{ owner.street }} {{ owner.houseNumber }}, {{ owner.postalCode }} {{ owner.city }}</td>
          <td>{{ owner.phone }}</td>
          <td>{{ owner.email }}</td>
        </tr>
      </tbody>
    </table>
    </div>
    <p v-else-if="!loading" class="no-data">{{ $t('owners.empty') }}</p>
    <OwnerModal
      v-model:visible="showModal"
      :owner="editingOwner"
      :show-delete-action="!!editingOwner"
      @created="onOwnerCreated"
      @updated="onOwnerUpdated"
      @delete="deleteOwner"
    />
  </div>
</template>

<script>
import { isSaas } from '../services/platform/session.js'
import { askConfirm } from '../composables/useConfirm.ts'
import ownerAPI from '../services/api/ownerService.js'
import OwnerModal from '../components/masterdata/OwnerModal.vue'
import SettingsGroupHeader from '../components/settings/SettingsGroupHeader.vue'
import { TOUR_CLEANUP_EVENT, notifyOwnerCreated } from '../utils/tour/guidedTour.ts'

export default {
  name: 'OwnersView',
  components: { OwnerModal, SettingsGroupHeader },
  data() {
    return {
      owners: [],
      searchQuery: '',
      loading: false,
      error: null,
      showModal: false,
      editingOwner: null
    }
  },
  computed: {
    filteredOwners() {
      if (!this.searchQuery) return this.owners
      const query = this.searchQuery.toLowerCase()
      return this.owners.filter(o =>
        (o.firstName && o.firstName.toLowerCase().includes(query)) ||
        (o.lastName && o.lastName.toLowerCase().includes(query)) ||
        (o.companyName && o.companyName.toLowerCase().includes(query)) ||
        (o.street && o.street.toLowerCase().includes(query)) ||
        (o.city && o.city.toLowerCase().includes(query)) ||
        (o.phone && o.phone.toLowerCase().includes(query)) ||
        (o.email && o.email.toLowerCase().includes(query))
      )
    }
  },
  mounted() {
    this.openDetails()
    window.addEventListener(TOUR_CLEANUP_EVENT, this.loadOwners)
  },
  beforeUnmount() {
    window.removeEventListener(TOUR_CLEANUP_EVENT, this.loadOwners)
  },
  methods: {
    /** The tax and bank shortcuts go to the requested field in the single company form. */
    async openDetails() {
      await this.loadOwners()
      const hash = this.$route?.hash
      if (isSaas() || this.error || !['#owner-taxId', '#owner-iban'].includes(hash)) return
      if (this.owners.length) this.editOwner(this.owners[0])
      else this.openCreateModal()
      await this.$nextTick()
      this.$el.querySelector(hash)?.focus()
    },
    async loadOwners() {
      this.loading = true
      try {
        const response = await ownerAPI.getOwners()
        this.owners = response.data
      } catch (err) {
        this.error = this.$t('common.loadFailed', { reason: err.message })
      } finally {
        this.loading = false
      }
    },
    openCreateModal() {
      this.editingOwner = null
      this.showModal = true
    },
    editOwner(owner) {
      this.editingOwner = owner
      this.showModal = true
    },
    onOwnerCreated(owner) {
      this.showModal = false
      this.loadOwners()
      notifyOwnerCreated(owner)
    },
    onOwnerUpdated() {
      this.showModal = false
      this.editingOwner = null
      this.loadOwners()
    },
    async deleteOwner(id) {
      if (!await askConfirm({ message: this.$t('common.confirmDelete'), confirmLabel: this.$t('common.delete'), danger: true })) return
      try {
        await ownerAPI.deleteOwner(id)
        this.showModal = false
        this.editingOwner = null
        this.loadOwners()
      } catch (err) {
        this.error = this.$t('common.deleteFailed', { reason: err.message })
      }
    }
  }
}
</script>

<style scoped>
.owners { padding: 20px; max-width: 1400px; margin: 0 auto; }
.filters { display: flex; gap: 15px; margin-bottom: 20px; align-items: center; }
.search-input { flex: 1; max-width: 300px; padding: 8px 12px; border: 1px solid var(--color-border-strong); border-radius: 4px; font-size: 14px; }
.loading, .error, .no-data { padding: 20px; text-align: center; }
.error { color: var(--color-danger); }

@media (max-width: 600px) {
  .owners { padding: 12px; }
  .filters { flex-wrap: wrap; gap: 10px; }
  .search-input { flex: 1 1 100%; max-width: none; }
  .filters .btn-primary { flex: 1 1 auto; min-height: 42px; }
}
</style>

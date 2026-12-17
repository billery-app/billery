<template>
  <div class="search-view">
    <h1>{{ $t('nav.search') }}</h1>
    <div class="search-box">
      <input
        v-model="query"
        type="text"
        :placeholder="$t('search.placeholder')"
        class="search-input"
      />
    </div>

    <div v-if="loading" class="loading">{{ $t('search.running') }}</div>
    <div v-else-if="error" class="error">{{ error }}</div>

    <div v-else-if="lastQuery" class="results">
      <div v-if="!hasResults" class="no-results">{{ $t('spotlight.noResults', { query: lastQuery }) }}</div>

      <div v-if="result.customers?.length" class="result-section">
        <h2>{{ $t('search.customers', { count: result.customers.length }) }}</h2>
        <div class="table-scroll" role="region" :aria-label="$t('search.resultsLabel', { kind: $t('nav.customers') })" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('common.columns.name') }}</th>
                <th>{{ $t('common.columns.address') }}</th>
                <th>{{ $t('common.columns.phone') }}</th>
                <th>{{ $t('common.columns.email') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="c in result.customers"
                :key="'c-' + c.id"
                class="clickable-row"
                tabindex="0"
                :aria-label="$t('search.openCustomer', { name: c.displayName })"
                @click="goToCustomer(c.id)"
                @keydown.enter.prevent="goToCustomer(c.id)"
                @keydown.space.prevent="goToCustomer(c.id)"
              >
                <td>{{ c.displayName }}</td>
                <td>{{ c.street }} {{ c.houseNumber }}, {{ c.postalCode }} {{ c.city }}</td>
                <td>{{ c.phone }}</td>
                <td>{{ c.email }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-if="result.articles?.length" class="result-section">
        <h2>{{ $t('search.articles', { count: result.articles.length }) }}</h2>
        <div class="table-scroll" role="region" :aria-label="$t('search.resultsLabel', { kind: $t('catalog.articles') })" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('common.columns.name') }}</th>
                <th>{{ $t('catalog.columns.salesPrice') }}</th>
                <th>{{ $t('catalog.columns.purchasePrice') }}</th>
                <th>{{ $t('catalog.columns.unit') }}</th>
                <th>{{ $t('catalog.columns.description') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="a in result.articles"
                :key="'a-' + a.id"
                class="clickable-row"
                tabindex="0"
                :aria-label="$t('catalog.editArticle', { name: a.name })"
                @click="goToCatalogItem(a.id, 'article')"
                @keydown.enter.prevent="goToCatalogItem(a.id, 'article')"
                @keydown.space.prevent="goToCatalogItem(a.id, 'article')"
              >
                <td>{{ a.name }}</td>
                <td>{{ searchPrice(a.salesValue) }}</td>
                <td>{{ searchPrice(a.purchaseValue) }}</td>
                <td>{{ a.unit }}</td>
                <td>{{ a.description }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-if="result.services?.length" class="result-section">
        <h2>{{ $t('search.services', { count: result.services.length }) }}</h2>
        <div class="table-scroll" role="region" :aria-label="$t('search.resultsLabel', { kind: $t('catalog.services') })" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('common.columns.name') }}</th>
                <th>{{ $t('catalog.columns.unitPrice') }}</th>
                <th>{{ $t('catalog.columns.unit') }}</th>
                <th>{{ $t('catalog.columns.description') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="s in result.services"
                :key="'s-' + s.id"
                class="clickable-row"
                tabindex="0"
                :aria-label="$t('catalog.editService', { name: s.name })"
                @click="goToCatalogItem(s.id, 'service')"
                @keydown.enter.prevent="goToCatalogItem(s.id, 'service')"
                @keydown.space.prevent="goToCatalogItem(s.id, 'service')"
              >
                <td>{{ s.name }}</td>
                <td>{{ searchPrice(s.price) }}</td>
                <td>{{ s.unit }}</td>
                <td>{{ s.description }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-if="result.packages?.length" class="result-section">
        <h2>{{ $t('search.packages', { count: result.packages.length }) }}</h2>
        <div class="table-scroll" role="region" :aria-label="$t('search.resultsLabel', { kind: $t('catalog.packages.title') })" tabindex="0">
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('common.columns.name') }}</th>
                <th>{{ $t('catalog.packages.lines') }}</th>
                <th>{{ $t('catalog.columns.description') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="p in result.packages"
                :key="'p-' + p.id"
                class="clickable-row"
                tabindex="0"
                :aria-label="$t('catalog.packages.editNamed', { name: p.name })"
                @click="goToCatalogItem(p.id, 'package')"
                @keydown.enter.prevent="goToCatalogItem(p.id, 'package')"
                @keydown.space.prevent="goToCatalogItem(p.id, 'package')"
              >
                <td>{{ p.name }}</td>
                <td>{{ p.lineCount }}</td>
                <td>{{ p.description }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-for="group in documents" :key="group.key" class="result-section">
        <h2>{{ $t(`search.${group.key}`, { count: group.rows.length }) }}</h2>
        <div
          class="table-scroll"
          role="region"
          :aria-label="$t('search.resultsLabel', { kind: $t(`search.kinds.${group.key}`) })"
          tabindex="0"
        >
          <table class="data-table">
            <thead>
              <tr>
                <th>{{ $t('dashboard.columns.number') }}</th>
                <th>{{ $t('dashboard.columns.customer') }}</th>
                <th>{{ $t('documents.columns.date') }}</th>
                <th v-if="group.key === 'invoices'">{{ $t('dashboard.columns.due') }}</th>
                <th v-if="group.key === 'offers'">{{ $t('documents.columns.validUntil') }}</th>
                <th>{{ $t('dashboard.columns.amount') }}</th>
                <th>{{ $t('documents.columns.status') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="doc in group.rows"
                :key="doc.id"
                class="clickable-row"
                tabindex="0"
                :aria-label="$t('dashboard.openInvoice', { number: doc.documentNumber || $t(group.label) })"
                @click="router.push(doc.target)"
                @keydown.enter.prevent="router.push(doc.target)"
                @keydown.space.prevent="router.push(doc.target)"
              >
                <td>{{ doc.number }}</td>
                <td>{{ doc.customerName }}</td>
                <td>{{ formatDate(doc.invoiceDate) }}</td>
                <td v-if="group.key !== 'calculations'">{{ formatDate(doc.dueDate) }}</td>
                <td>{{ searchPrice(doc.totalPrice) }}</td>
                <td><span :class="'status-' + doc.documentStatusId">{{ doc.documentStatusName }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <div v-else-if="tooShort" class="initial-state">
      <p>{{ $t('search.hint') }}</p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useSearch } from '@/composables/useSearch.ts'
import { formatDate } from '@/utils/format.ts'
import { documentGroups, searchPrice } from '@/utils/searchResults.ts'

const router = useRouter()
const { query, result, loading, error, lastQuery, tooShort, hasResults } = useSearch({ minLength: 1, delay: 300 })
const documents = computed(() => documentGroups(result.value))

/** Open the customer detail page from a result row. */
function goToCustomer(id: number | undefined) {
  if (id != null) router.push(`/customers/${id}`)
}

/** The catalog selects the item by its kind in the query string. */
function goToCatalogItem(id: number | undefined, type: 'article' | 'service' | 'package') {
  if (id != null) router.push({ path: '/articles-services', query: { [type]: id } })
}
</script>

<style scoped>
.search-view { padding: 20px; max-width: 1200px; margin: 0 auto; }
.search-box { margin-bottom: 30px; }
.search-input {
  width: 100%;
  padding: 12px 20px;
  font-size: 16px;
  border: 2px solid var(--color-border-strong);
  border-radius: 8px;
  transition: border-color 0.3s;
}
.search-input:focus { outline: none; border-color: var(--color-primary); }
.loading, .error, .no-results, .initial-state {
  text-align: center;
  padding: 40px;
  color: var(--color-text-muted);
}
.error { color: var(--color-danger); }
.result-section { margin-bottom: 30px; }
.data-table { margin-bottom: 20px; }
.data-table tr:hover { background: var(--color-surface-subtle); }
.result-section h2 {
  color: var(--color-text-strong);
  margin-bottom: 15px;
  padding-bottom: 10px;
  border-bottom: 2px solid var(--color-primary);
}
.status-1 { color: var(--color-text-subtle); }
.status-2 { color: var(--color-primary); }
.status-3 { color: var(--color-success); }
.status-4 { color: var(--color-danger); }
.status-5 { color: var(--color-archive); }
.status-6 { color: var(--color-success); }
.status-7 { color: var(--color-warning); }
.status-8 { color: var(--color-text-subtle); }

@media (max-width: 600px) {
  .search-view { padding: 12px; }
  .loading, .error, .no-results, .initial-state { padding: 24px 8px; }
  .result-section { margin-bottom: 24px; }
}
</style>

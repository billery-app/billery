<template>
  <p v-if="loading" class="muted" role="status">{{ $t('common.loading') }}</p>
  <p v-else-if="error" class="notice notice-error" role="alert">{{ error }}</p>
  <p v-else-if="!items.length" class="muted">{{ $t(location ? 'snippets.noneHere' : 'snippets.empty') }}</p>
  <ul v-else>
    <li v-for="item in items" :key="item.id">
      <slot :item="item" />
    </li>
  </ul>
  <div v-if="page || hasNext" class="pager">
    <button type="button" class="btn btn-small btn-secondary" :disabled="loading || !page" @click="load(page - 1)">{{ $t('common.previous') }}</button>
    <button type="button" class="btn btn-small btn-secondary" :disabled="loading || !hasNext" @click="load(page + 1)">{{ $t('common.next') }}</button>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import snippets, { type Snippet, type SnippetLocation } from '../../services/api/snippetService.ts'

/** Settings and each insertion field provide their own row actions. */
const props = defineProps<{ location?: SnippetLocation }>()
const { t } = useI18n()
const items = ref<Snippet[]>([])
const page = ref(0)
const hasNext = ref(false)
const loading = ref(true)
const error = ref('')

/** Return to the preceding page after deleting the last entry on a page. */
async function load(index = page.value) {
  loading.value = true
  error.value = ''
  try {
    let result = await snippets.list(index, props.location)
    if (index && !result.items.length) result = await snippets.list(--index, props.location)
    items.value = result.items
    page.value = index
    hasNext.value = result.hasNext
  } catch (e) {
    error.value = e instanceof Error ? e.message : t('common.failed')
  } finally {
    loading.value = false
  }
}

onMounted(() => load())
defineExpose({ load })
</script>

<style scoped>
ul { padding: 0; list-style: none; }
li { padding: 12px 0; border-bottom: 1px solid var(--color-border); overflow-wrap: anywhere; }
.pager { display: flex; gap: 8px; justify-content: flex-end; }
</style>

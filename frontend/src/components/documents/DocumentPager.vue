<template>
  <nav v-if="total > pageSize" class="pager" :aria-label="$t('common.pages')" data-testid="pager">
    <button class="btn btn-small btn-secondary" :disabled="page === 0 || loading" @click="emit('change', page - 1)">{{ $t('common.previous') }}</button>
    <span class="pager-info" data-testid="pager-info">{{ $t('documents.pager', { page: page + 1, pages: pageCount, total }) }}</span>
    <button class="btn btn-small btn-secondary" :disabled="page + 1 >= pageCount || loading" @click="emit('change', page + 1)">{{ $t('common.next') }}</button>
  </nav>
</template>

<script setup lang="ts">
import { computed } from 'vue'

/** One server-side page of documents. The API uses zero-based page numbers. */
const props = defineProps<{ page: number, pageSize: number, total: number, loading: boolean }>()
const emit = defineEmits<{ change: [page: number] }>()
const pageCount = computed(() => Math.ceil(props.total / props.pageSize))
</script>

<style scoped>
.pager { display: flex; align-items: center; justify-content: center; gap: 12px; margin: 16px 0; flex-wrap: wrap; }
.pager-info { color: var(--color-text-muted); font-size: 14px; }
</style>

<template>
  <span
    v-if="dunning"
    class="badge dunning-badge"
    :class="dunning.stage > 0 ? 'badge-danger' : 'badge-warning'"
    data-testid="dunning-badge"
  >{{ $t(`dunning.stages.${dunning.stage}`) }}</span>
</template>

<script setup>
/**
 * The dunning stage an invoice has reached (#70), as a small badge next to its status: the
 * payment reminder in warning colours, the dunning letters in danger colours. Nothing when the
 * invoice was never dunned.
 */
defineProps({
  /** `InvoiceDto.dunning`: highest stage and latest deadline, or null. */
  dunning: {
    type: /** @type {import('vue').PropType<import('@/api/types.js').DunningSummary | null>} */ (Object),
    default: null
  }
})
</script>

<style scoped>
.dunning-badge { margin-left: var(--space-1); white-space: nowrap; }
</style>

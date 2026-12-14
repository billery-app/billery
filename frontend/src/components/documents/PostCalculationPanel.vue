<template>
  <details class="panel" @toggle="expanded = ($event.target as HTMLDetailsElement).open">
    <summary>{{ $t('postCalc.title') }}</summary>
    <PostCalculationDetail v-if="expanded" :plan-id="planId" />
  </details>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import PostCalculationDetail from './PostCalculationDetail.vue'

/** Document data is loaded only while this panel is open. */
defineProps<{ planId: number }>()
const expanded = ref(false)
</script>

<style scoped>
.panel { margin: var(--space-4) 0; border-block: 1px solid var(--color-border); }
summary { padding: var(--space-3) 0; cursor: pointer; font-weight: 600; }
summary:hover { color: var(--color-primary-hover); }
</style>

<template>
  <div v-if="count > 0" class="notice-banner" role="status" data-testid="recurring-banner">
    <span>{{ $t('recurring.banner', { count }, count) }}</span>
    <router-link :to="{ path: '/invoices', query: { type: 'invoice', filter: 'draft' } }" class="btn btn-secondary btn-small" @click="dismiss">
      {{ $t('recurring.bannerShow') }}
    </router-link>
    <button v-if="tenantWritable()" type="button" class="btn btn-small btn-outline" data-testid="recurring-banner-dismiss" @click="dismiss">
      {{ $t('updates.bannerDismiss') }}
    </button>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import recurringPlans from '../../services/api/recurringPlanService.ts'
import { tenantWritable, session } from '../../services/platform/session.js'
import { canWrite } from '../../utils/roles.ts'

/**
 * A narrow notice under the navigation when recurring plans created drafts nobody has looked at
 * yet (#71): "3 neue Rechnungsentwürfe aus Serien", a link to the invoice drafts and "Ausblenden".
 * Both mark the drafts as seen on the server, so the notice does not come back for them. Asked once
 * when the app starts; not for read-only roles (SaaS), who cannot issue drafts.
 */
const props = withDefaults(defineProps<{ api?: typeof recurringPlans }>(), { api: () => recurringPlans })

const count = ref(0)

onMounted(async () => {
  if (session.status !== 'ready' || !canWrite()) return
  try {
    const plans = await props.api.list()
    count.value = plans.reduce((sum, plan) => sum + plan.unseenDrafts, 0)
  } catch {
    // no notice is better than an error about a notice
  }
})

async function dismiss(): Promise<void> {
  count.value = 0
  try {
    await props.api.markSeen()
  } catch {
    // it shows again next time
  }
}
</script>

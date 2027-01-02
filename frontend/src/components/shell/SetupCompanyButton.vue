<template>
  <button type="button" class="btn btn-secondary btn-small setup-company" @click="focusCompanyName">
    {{ $t('noTenant.create') }}
  </button>
</template>

<script setup lang="ts">
/** Focus the existing first-company form, even when invitations precede it. */
function focusCompanyName() {
  document.getElementById('tenant-name')?.focus()
}
</script>

<style scoped>
.setup-company { margin-left: auto; }
</style>

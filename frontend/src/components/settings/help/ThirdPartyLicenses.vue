<template>
  <div class="licenses" data-testid="third-party-licenses">
    <p v-if="loading" class="muted">{{ $t('about.loading') }}</p>
    <template v-else>
      <input
        v-model="filter"
        type="search"
        class="form-control"
        :placeholder="$t('about.filter')"
        :aria-label="$t('about.filter')"
        data-testid="licenses-filter"
      />
      <section v-for="part in parts" :key="part.id" class="licenses-part">
        <h4>{{ $t(`about.parts.${part.id}`) }} <span class="muted">({{ part.components.length }})</span></h4>
        <p v-if="part.failed" class="muted">{{ $t('about.unavailable') }}</p>
        <ul v-else class="licenses-list" :data-testid="`licenses-${part.id}`">
          <li v-for="component in visible(part.components)" :key="`${component.name}@${component.version}`">
            <span class="licenses-name">{{ component.name }}</span>
            <span class="muted"> {{ component.version }}</span>
            <span class="licenses-license">{{ component.licenses.length ? component.licenses.join(', ') : $t('about.noLicense') }}</span>
          </li>
        </ul>
      </section>
    </template>
  </div>
</template>

<script>
import aboutService from '../../../services/api/aboutService.js'

/**
 * The third-party components of this build and their licences (#18): the backend's from the SBOM
 * in its JAR, the interface's from the list its build writes. Loaded only when shown; a part that
 * cannot be read says so instead of looking empty.
 */
export default {
  name: 'ThirdPartyLicenses',
  props: {
    /** The about service (tests replace it). */
    api: { type: Object, default: () => aboutService }
  },
  data() {
    return {
      loading: true,
      filter: '',
      parts: [
        { id: 'backend', components: [], failed: false },
        { id: 'frontend', components: [], failed: false }
      ]
    }
  },
  async mounted() {
    const [backend, frontend] = await Promise.allSettled([this.api.backendComponents(), this.api.frontendComponents()])
    this.fill(this.parts[0], backend)
    this.fill(this.parts[1], frontend)
    this.loading = false
  },
  methods: {
    fill(part, result) {
      if (result.status === 'fulfilled') part.components = result.value
      else part.failed = true
    },
    /** The components whose name or licence contains the filter text. */
    visible(components) {
      const needle = this.filter.trim().toLowerCase()
      if (!needle) return components
      return components.filter(
        component =>
          component.name.toLowerCase().includes(needle) ||
          component.licenses.some(license => license.toLowerCase().includes(needle))
      )
    }
  }
}
</script>

<style scoped>
.licenses { display: flex; flex-direction: column; gap: var(--space-3); }
.licenses-part h4 { margin: 0 0 var(--space-2); font-size: var(--font-size-sm); }
.licenses-list {
  margin: 0;
  padding: 0;
  list-style: none;
  max-height: 20rem;
  overflow-y: auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}
.licenses-list li {
  display: flex;
  flex-wrap: wrap;
  gap: 0 var(--space-2);
  padding: var(--space-1) var(--space-3);
  border-bottom: 1px solid var(--color-border);
  font-size: var(--font-size-sm);
}
.licenses-list li:last-child { border-bottom: none; }
.licenses-name { overflow-wrap: anywhere; }
.licenses-license { margin-left: auto; color: var(--color-text-muted); }
.muted { margin: 0; color: var(--color-text-muted); }
</style>

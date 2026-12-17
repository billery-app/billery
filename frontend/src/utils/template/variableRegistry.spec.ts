// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { VARIABLE_REGISTRY, getVariableLabel, isKnownVariable } from './variableRegistry.ts'
import de from '../../locales/de.json'
import en from '../../locales/en.json'

const backend = (file: string): string =>
  readFileSync(resolve(process.cwd(), '../backend/src/main/java/de/billery/pdf', file), 'utf8')

describe('variableRegistry', () => {
  /**
   * The picker must not offer a variable the PDF does not know: the PDF removes unknown
   * placeholders, so it would silently vanish from the document (docs/guides/extending.md). The
   * document variables are resolved in TemplateVariables, those of dunning letters in
   * DunningRendering.
   */
  it('offers only variables the PDF resolves', () => {
    const resolved = backend('TemplateVariables.java') + backend('DunningRendering.java')
    const missing = VARIABLE_REGISTRY.map(v => v.name).filter(
      name => !resolved.includes(`"{{${name}}}"`) && !resolved.includes(`"${name}"`)
    )
    expect(missing).toEqual([])
  })

  it('accepts the same placeholders in snippets, including the PDF aliases', () => {
    const names = [...backend('SnippetVariables.java').matchAll(/"([a-z_]+)"/g)].map(match => match[1])
    const pdf = [...backend('TemplateVariables.java').matchAll(/"\{\{([a-z_]+)\}\}"/g)].map(match => match[1])
    expect(new Set(names)).toEqual(new Set([...VARIABLE_REGISTRY.map(v => v.name), ...pdf]))
    expect(names.filter(name => !isKnownVariable(name))).toEqual([])
  })

  it('names every variable in both interface languages', () => {
    const labels = (messages: { variables: { labels: Record<string, string> } }) => messages.variables.labels
    for (const { name } of VARIABLE_REGISTRY) {
      expect(labels(de)[name], `de: ${name}`).toBeTruthy()
      expect(labels(en)[name], `en: ${name}`).toBeTruthy()
    }
    expect(getVariableLabel('firma')).toBe('Firma')
  })

  it('shows an unknown variable by its name', () => {
    expect(getVariableLabel('unknown_var')).toBe('unknown_var')
  })
})

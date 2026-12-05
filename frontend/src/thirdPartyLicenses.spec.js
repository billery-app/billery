// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { tmpdir } from 'node:os'
import { collectLicenses } from '../vite-plugins/thirdPartyLicenses.js'

/** Writes a package directory with its package.json. */
function pkg(dir, json) {
  mkdirSync(dir, { recursive: true })
  writeFileSync(join(dir, 'package.json'), JSON.stringify(json))
}

describe('third-party licences of the SPA (#18)', () => {
  it('lists the production dependencies and theirs, nested versions included, never the dev tools', () => {
    const root = mkdtempSync(join(tmpdir(), 'billery-licenses-'))
    pkg(root, { name: 'frontend', dependencies: { a: '^1', '@scope/b': '^2' }, devDependencies: { vitest: '^5' } })
    pkg(join(root, 'node_modules', 'a'), { name: 'a', version: '1.0.0', license: 'MIT', dependencies: { c: '^1' } })
    pkg(join(root, 'node_modules', '@scope', 'b'), { name: '@scope/b', version: '2.1.0', licenses: [{ type: 'Apache-2.0' }], dependencies: { c: '^2' } })
    pkg(join(root, 'node_modules', 'c'), { name: 'c', version: '1.5.0', license: '(MIT OR Apache-2.0)' })
    pkg(join(root, 'node_modules', '@scope', 'b', 'node_modules', 'c'), { name: 'c', version: '2.0.0', license: { type: 'ISC' } })
    pkg(join(root, 'node_modules', 'vitest'), { name: 'vitest', version: '5.0.0', license: 'MIT' })

    expect(collectLicenses(root)).toEqual([
      { name: '@scope/b', version: '2.1.0', licenses: ['Apache-2.0'] },
      { name: 'a', version: '1.0.0', licenses: ['MIT'] },
      { name: 'c', version: '1.5.0', licenses: ['(MIT OR Apache-2.0)'] },
      { name: 'c', version: '2.0.0', licenses: ['ISC'] }
    ])
  })

  it('reads this frontend, hoisted dependencies of dependencies too, whatever the path looks like', () => {
    // the Vite config passes the directory with a trailing slash
    const names = collectLicenses(`${join(import.meta.dirname, '..')}/`).map(component => component.name)
    expect(names).toContain('vue')
    expect(names).toContain('@vue/runtime-core') // a dependency of vue, hoisted to the top
    expect(names).not.toContain('vitest')
  })
})

import { resolve } from 'node:path'
import ts from 'typescript'
import { beforeAll, describe, expect, it } from 'vitest'

/**
 * The services are typed against the generated contract (#39, step 2): a body or an answer that does
 * not fit `schema.d.ts` is a type error, a fitting one is not. Every snippet is one line of a
 * virtual module checked with the options of `tsconfig.strict.json`; nothing is executed.
 */

const ROOT = process.cwd() // vitest runs in frontend/
const MODULE = resolve(ROOT, 'src/services/api/__contract__.ts')
const SCHEMA = resolve(ROOT, 'src/api/schema.d.ts')

const IMPORTS = [
  'aboutService', 'articleService', 'backupService', 'customerService', 'documentService', 'equipmentService', 'exportService',
  'feedbackService', 'invoiceService', 'mailService', 'ownerService', 'searchService', 'teamService', 'templateService'
].map(name => `import ${name} from './${name}.js'`).concat([
  "import { uploadLogo } from './uploadService.js'",
  "import updateService from '../platform/updateService.js'",
  "import preferencesService from '../platform/preferencesService.js'"
])

/** service, usage that fits the contract, usage that does not */
const CASES: [string, string, string][] = [
  ['aboutService', "const [c] = await aboutService.backendComponents(); c.name.trim()", "const [c] = await aboutService.backendComponents(); c.title"],
  ['articleService article', "await articleService.createArticle({ name: 'x', salesPrice: 1 })", "await articleService.createArticle({ name: 'x', salesPrice: '1' })"],
  ['articleService renamed field', "await articleService.updateArticle(1, { salesPrice: 1 })", "await articleService.updateArticle(1, { price: 1 })"],
  ['articleService service', "await articleService.createService({ hourlyRate: 45 })", "await articleService.createService({ hourlyRate: '45' })"],
  ['articleService answer', "(await articleService.getArticles()).data[0].salesPrice?.toFixed(2)", "(await articleService.getArticles()).data[0].price"],
  ['articleService price adjustment', "await articleService.adjustPrices({ articleIds: [1], serviceIds: [], percent: 1, rounding: 'CENT', apply: true })", "await articleService.adjustPrices({ articleIds: [1], serviceIds: [], percent: 1, rounding: 'CENTS', apply: true })"],
  ['backupService settings', "await backupService.updateSettings({ keep: 3 })", "await backupService.updateSettings({ keep: '3' })"],
  ['backupService answer', "(await backupService.getStatus()).data.backups?.length", "(await backupService.getStatus()).data.files"],
  ['customerService customer', "await customerService.createCustomer({ lastName: 'x' })", "await customerService.createCustomer({ surname: 'x' })"],
  ['customerService answer', "(await customerService.getCustomer(1)).data.lastName?.trim()", "(await customerService.getCustomer(1)).data.surname"],
  ['documentService', "(await documentService.importDocument(new File([], 'x'))).data.sections.length", "(await documentService.importDocument(new File([], 'x'))).data.parts"],
  ['equipmentService', "await equipmentService.create({ purchaseValue: 1 })", "await equipmentService.create({ purchaseValue: '1' })"],
  ['exportService', "(await exportService.gobdExport('a', 'b', true)).data.size.toFixed()", "await exportService.gobdExport('a', 'b', 'yes')"],
  ['feedbackService', "(await feedbackService.state()).maxLength.toFixed()", "(await feedbackService.state()).limit"],
  ['invoiceService document', "await invoiceService.updateInvoice(1, { customerId: 1 })", "await invoiceService.updateInvoice(1, { customerId: '1' })"],
  ['invoiceService renamed field', "await invoiceService.updateInvoice(1, { invoiceNumber: 'x' })", "await invoiceService.updateInvoice(1, { number: 'x' })"],
  ['invoiceService payment', "await invoiceService.recordPayment(1, { amount: 1 })", "await invoiceService.recordPayment(1, { amount: '1' })"],
  ['invoiceService answer', "(await invoiceService.getInvoice(1)).data.invoiceNumber?.trim()", "(await invoiceService.getInvoice(1)).data.number"],
  ['mailService account', "await mailService.createAccount({ port: 587 })", "await mailService.createAccount({ port: '587' })"],
  ['mailService request', "await mailService.send(1, { to: ['a'] })", "await mailService.send(1, { to: 'a' })"],
  ['mailService answer', "(await mailService.accounts())[0].host?.trim()", "(await mailService.accounts())[0].password"],
  ['ownerService', "await ownerService.updateOwner(1, { companyName: 'x' })", "await ownerService.updateOwner(1, { company: 'x' })"],
  ['searchService', "(await searchService.search('x')).data.customers?.length", "(await searchService.search('x')).data.owners"],
  ['teamService', "(await teamService.members())[0].userId.trim()", "(await teamService.members())[0].id"],
  ['templateService', "await templateService.createTemplate({ marginTopMm: 1 })", "await templateService.createTemplate({ marginTopMm: '1' })"],
  ['templateService answer', "(await templateService.getTemplate(1)).data.blocks?.trim()", "(await templateService.getTemplate(1)).data.html"],
  ['uploadService', "(await uploadLogo(new File([], 'x'))).trim()", "await uploadLogo('x')"],
  ['updateService', "(await updateService.get()).current.trim()", "(await updateService.get()).version"],
  ['preferencesService', "(await preferencesService.get()).tourSeen.valueOf()", "(await preferencesService.get()).theme"]
]

let errors: Map<number, string[]>

/** Fields renamed in a copy of the schema, as a changed backend DTO would: the usage that must break. */
const RENAMED: [string, string][] = [
  ['salesPrice', "(await articleService.getArticles()).data[0].salesPrice"],
  ['hourlyRate', "await articleService.createService({ hourlyRate: 45 })"],
  ['lastName', "await customerService.createCustomer({ lastName: 'x' })"],
  ['purchaseValue', "await equipmentService.create({ purchaseValue: 1 })"],
  ['invoiceNumber', "(await invoiceService.getInvoice(1)).data.invoiceNumber"],
  ['attachXRechnung', "await mailService.send(1, { attachXRechnung: true })"],
  ['companyName', "await ownerService.createOwner({ companyName: 'x' })"],
  ['marginTopMm', "(await templateService.getTemplate(1)).data.marginTopMm"],
  ['restorePending', "(await backupService.getStatus()).data.restorePending"],
  ['packages', "(await searchService.search('x')).data.packages"]
]

/** One usage per line, after the imports. */
function moduleOf(usages: string[]): string {
  return [...IMPORTS, ...usages.map((code, index) => `export const usage${index} = async () => { ${code} }`)].join('\n')
}

/** Type errors of the virtual module by 0-based line, optionally with another schema. */
function check(source: string, changeSchema?: (schema: string) => string): Map<number, string[]> {
  const path = resolve(ROOT, 'tsconfig.strict.json')
  const { options } = ts.parseJsonConfigFileContent(ts.readConfigFile(path, ts.sys.readFile).config, ts.sys, ROOT)
  const host = ts.createCompilerHost(options)
  const { fileExists, readFile, getSourceFile } = host
  host.fileExists = file => file === MODULE || fileExists(file)
  host.readFile = file => (file === MODULE ? source : readFile(file))
  host.getSourceFile = (file, language, ...rest) => {
    if (file === MODULE) return ts.createSourceFile(file, source, language, true)
    if (file === SCHEMA && changeSchema) return ts.createSourceFile(file, changeSchema(readFile(file)!), language, true)
    return getSourceFile(file, language, ...rest)
  }
  const program = ts.createProgram([MODULE], options, host)
  const file = program.getSourceFile(MODULE)
  const found = new Map<number, string[]>()
  for (const diagnostic of [...program.getSyntacticDiagnostics(file), ...program.getSemanticDiagnostics(file)]) {
    const { line } = ts.getLineAndCharacterOfPosition(diagnostic.file!, diagnostic.start!)
    found.set(line, [...(found.get(line) ?? []), ts.flattenDiagnosticMessageText(diagnostic.messageText, '\n')])
  }
  return found
}

describe('contract of the legacy services (#39)', () => {
  beforeAll(() => {
    errors = check(moduleOf(CASES.flatMap(([, fits, breaks]) => [fits, breaks])))
  }, 120_000)

  it('resolves every service module', () => {
    expect(IMPORTS.flatMap((_line, index) => errors.get(index) ?? [])).toEqual([])
  })

  it.each(CASES.map(([name, fits, breaks], index) => ({ name, fits, breaks, line: IMPORTS.length + 2 * index })))(
    '$name: accepts `$fits`, refuses `$breaks`',
    ({ line }) => {
      expect(errors.get(line) ?? []).toEqual([])
      expect(errors.get(line + 1)).toHaveLength(1)
    }
  )

  it('notices a renamed DTO field in requests and answers', () => {
    const source = moduleOf(RENAMED.map(([, usage]) => usage))
    expect([...check(source).values()]).toEqual([])
    const broken = check(source, schema =>
      RENAMED.reduce((text, [field]) => text.replaceAll(new RegExp(`\\b${field}\\?:`, 'g'), `${field}Renamed?:`), schema))
    const unnoticed = RENAMED.filter((_case, index) => !broken.has(IMPORTS.length + index)).map(([field]) => field)
    expect(unnoticed).toEqual([])
  }, 120_000)
})

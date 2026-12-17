import { parseVariableText } from './variableText.js'

/** Build the same safe text nodes and labelled chips for an entire field or an inserted snippet. */
export function variableFragment(text: string, chip: (name: string) => HTMLElement): DocumentFragment {
  const fragment = document.createDocumentFragment()
  for (const segment of parseVariableText(text)) {
    fragment.appendChild(segment.type === 'var' ? chip(segment.name) : document.createTextNode(segment.value))
  }
  return fragment
}

/** Read the editable field back as plain text with variable names and browser line breaks. */
export function variableText(root: HTMLElement): string {
  let out = ''
  function walk(node: HTMLElement) {
    for (const child of node.childNodes) {
      if (child.nodeType === Node.TEXT_NODE) {
        out += child.textContent?.replace(/\u00a0/g, ' ') ?? ''
      } else if (child instanceof HTMLElement) {
        if (child.dataset.var) out += `{{${child.dataset.var}}}`
        else if (child.tagName === 'BR') out += '\n'
        else {
          const block = child.tagName === 'DIV' || child.tagName === 'P'
          if (block && out && !out.endsWith('\n')) out += '\n'
          walk(child)
        }
      }
    }
  }
  walk(root)
  return out
}

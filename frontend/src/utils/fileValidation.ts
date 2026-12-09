import { t } from '../i18n/index.js'

/**
 * Checks for the template import (DOCX / ODT) and the download of exported files.
 */

/** The file types the template import reads, by extension (phones often send no MIME type). */
export const IMPORT_EXTENSIONS = ['docx', 'odt']

/** The server's upload limit (`spring.servlet.multipart.max-file-size`). */
export const MAX_IMPORT_BYTES = 2 * 1024 * 1024

/** The outcome of {@link validateImportFile}: the messages are in the interface language. */
export interface FileCheck {
  isValid: boolean
  errors: string[]
}

/**
 * @param filename a file name
 * @returns the extension in lower case, without dot ('' when there is none)
 */
export function getFileExtension(filename: string | null | undefined): string {
  const name = String(filename || '')
  const dot = name.lastIndexOf('.')
  return dot > 0 ? name.slice(dot + 1).toLowerCase() : ''
}

/**
 * Checks a file before it is sent to the import.
 *
 * @param file the chosen file, if any
 * @returns whether it may be sent, and why not
 */
export function validateImportFile(file: File | null | undefined): FileCheck {
  if (!file) return { isValid: false, errors: [t('fileValidation.none')] }
  const errors: string[] = []
  if (!IMPORT_EXTENSIONS.includes(getFileExtension(file.name))) {
    errors.push(t('fileValidation.type'))
  }
  if (file.size > MAX_IMPORT_BYTES) {
    errors.push(t('fileValidation.size', { max: formatFileSize(MAX_IMPORT_BYTES) }))
  }
  return { isValid: errors.length === 0, errors }
}

/**
 * @param bytes a size in bytes
 * @returns the size for people, e.g. "2 MB"
 */
export function formatFileSize(bytes: number): string {
  if (!bytes) return '0 Bytes'
  const units = ['Bytes', 'KB', 'MB', 'GB']
  const i = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1)
  return `${parseFloat((bytes / Math.pow(1024, i)).toFixed(2))} ${units[i]}`
}

/**
 * Saves a blob as a download.
 *
 * @param blob the content
 * @param filename the name it is saved under
 */
export function downloadBlob(blob: Blob, filename: string): void {
  const url = window.URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.setAttribute('download', filename)
  document.body.appendChild(link)
  link.click()
  link.remove()
  window.URL.revokeObjectURL(url)
}

/**
 * Saves a downloaded file in the browser (the GoBD export, the company export): a temporary object
 * URL behind an invisible link, clicked once and released again. The desktop app does not use it;
 * its window has no download folder, the backend writes into a folder the user picked.
 * @param blob - the file
 * @param filename - the name the browser offers
 */
export function saveBlob(blob: Blob, filename: string): void {
  const url = window.URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  window.URL.revokeObjectURL(url)
}

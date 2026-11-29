import { afterEach, describe, expect, it, vi } from 'vitest'
import { canInstallUpdates, installUpdate, isDesktopApp, pickFolder, showInFolder } from './desktopApp.ts'

type TauriWindow = Window & { __TAURI__?: unknown }

describe('desktopApp', () => {
  afterEach(() => { delete (window as TauriWindow).__TAURI__ })

  it('is a browser without the shell: no native functions, nothing happens', async () => {
    expect(isDesktopApp()).toBe(false)
    expect(await pickFolder()).toBeNull()
    await expect(showInFolder('/tmp/x.zip')).resolves.toBeUndefined()
  })

  it('uses the folder dialog and the file manager of the desktop app', async () => {
    const open = vi.fn().mockResolvedValue('C:\\Belege')
    const revealItemInDir = vi.fn().mockResolvedValue(undefined)
    ;(window as TauriWindow).__TAURI__ = { dialog: { open }, opener: { revealItemInDir } }

    expect(isDesktopApp()).toBe(true)
    expect(await pickFolder('D:\\alt', 'Ordner')).toBe('C:\\Belege')
    expect(open).toHaveBeenCalledWith({ directory: true, multiple: false, defaultPath: 'D:\\alt', title: 'Ordner' })
    await showInFolder('C:\\Belege\\GoBD.zip')
    expect(revealItemInDir).toHaveBeenCalledWith('C:\\Belege\\GoBD.zip')
  })

  it('treats a cancelled dialog as no folder', async () => {
    ;(window as TauriWindow).__TAURI__ = { dialog: { open: vi.fn().mockResolvedValue(null) }, opener: { revealItemInDir: vi.fn() } }
    expect(await pickFolder()).toBeNull()
  })

  it('installs an update with the updater and reports the downloaded share', async () => {
    expect(canInstallUpdates()).toBe(false)
    expect(await installUpdate()).toBe('none')
    const downloadAndInstall = vi.fn(async (onEvent: (event: unknown) => void) => {
      onEvent({ event: 'Started', data: { contentLength: 200 } })
      onEvent({ event: 'Progress', data: { chunkLength: 50 } })
      onEvent({ event: 'Progress', data: { chunkLength: 150 } })
      onEvent({ event: 'Finished' })
    })
    const check = vi.fn().mockResolvedValue({ version: '0.4.0', downloadAndInstall })
    ;(window as TauriWindow).__TAURI__ = { updater: { check } }
    const shares: (number | null)[] = []
    expect(canInstallUpdates()).toBe(true)
    expect(await installUpdate(share => shares.push(share))).toBe('installed')
    expect(shares).toEqual([0, 0.25, 1, 1])
  })

  it('installs nothing when the updater finds no newer release', async () => {
    ;(window as TauriWindow).__TAURI__ = { updater: { check: vi.fn().mockResolvedValue(null) } }
    expect(await installUpdate()).toBe('none')
  })
})

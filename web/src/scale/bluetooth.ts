import { tr } from '../domain/lang'

/**
 * A 16-bit Bluetooth id as the full UUID text. Web Bluetooth also takes plain numbers, but Bluefy (iPhone) then refuses
 * the whole request and never shows its device list.
 */
export const fullUuid = (id: number): string => `${id.toString(16).padStart(8, '0')}-0000-1000-8000-00805f9b34fb`

/** What to tell the user when searching or connecting failed; null when they just closed the browser's list. */
export function bluetoothError(error: unknown): string | null {
  const { name, message } = (typeof error === 'object' && error !== null ? error : {}) as { name?: unknown; message?: unknown }
  if (name === 'NotFoundError') return null
  if (typeof message === 'string' && message) return message.slice(0, 200)
  // Bluefy rejects with a bare number instead of an Error, also when its list is closed.
  const code = typeof error === 'number' || typeof error === 'string' ? String(error).slice(0, 200) : '?'
  return tr('No device connected. Bluetooth reports: {code}', { code })
}

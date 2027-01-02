import { afterEach, describe, expect, it, vi } from 'vitest'
import { DecentConnection } from '../src/machine/decent'
import { bluetoothError, fullUuid } from '../src/scale/bluetooth'
import { PressureMonitor } from '../src/scale/pressure'
import { ScaleManager } from '../src/scale/scaleManager'

const DOT = '0000fff0-0000-1000-8000-00805f9b34fb'

/** Like Bluefy as reported by other projects: a number anywhere in the request is refused with a bare 2. */
function fakeBluefy(pick: () => Promise<unknown> = () => Promise.reject(2)) {
  const requestDevice = vi.fn((options: RequestDeviceOptions) =>
    /:\d|\[\d/.test(JSON.stringify(options)) ? Promise.reject(2) : pick())
  vi.stubGlobal('navigator', { bluetooth: { requestDevice } })
  return requestDevice
}

/** A Timemore Dot that, like Bluefy, only knows full UUIDs. */
function fakeDot() {
  const characteristic = {
    properties: { writeWithoutResponse: true }, addEventListener: vi.fn(),
    startNotifications: vi.fn(async () => {}), writeValueWithoutResponse: vi.fn(async () => {}),
  }
  const getCharacteristic = async (id: unknown) => {
    if (typeof id !== 'string') throw 2
    return characteristic
  }
  const getPrimaryService = async (id: unknown) => {
    if (id !== DOT) throw 2
    return { getCharacteristic }
  }
  return { name: 'TIMEMORE_Dot', addEventListener: vi.fn(), gatt: { connect: async () => ({ getPrimaryService }) } }
}

afterEach(() => { vi.unstubAllGlobals() })

describe('Web Bluetooth in Bluefy', () => {
  it('writes ids as full UUIDs', () => {
    expect(fullUuid(0xfff0)).toBe(DOT)
    expect(fullUuid(0x0ffe)).toBe('00000ffe-0000-1000-8000-00805f9b34fb')
  })

  it('finds and connects the Dot', async () => {
    fakeBluefy(async () => fakeDot())
    const scale = new ScaleManager(false, () => {})
    await scale.connect()
    expect(scale.state.get()).toMatchObject({ connection: 'connected', name: 'TIMEMORE_Dot', error: null, searchFailed: false })
  })

  it('asks for the sensor and the DE1 without numbers too', async () => {
    const requestDevice = fakeBluefy()
    await new PressureMonitor(true, false, () => {}).connect()
    await new DecentConnection().connect().catch(() => {})
    expect(requestDevice).toHaveBeenCalledTimes(2)
    for (const [options] of requestDevice.mock.calls) expect(JSON.stringify(options)).not.toMatch(/:\d|\[\d/)
  })

  it('says so when no device came back, and can then list all devices', async () => {
    const requestDevice = fakeBluefy()
    const scale = new ScaleManager(false, () => {})
    await scale.connect()
    expect(scale.state.get()).toMatchObject({ connection: 'idle', searchFailed: true })
    expect(scale.state.get().error).toContain('2')
    await scale.connect(true)
    const options = requestDevice.mock.calls[1][0]
    expect(options).toMatchObject({ acceptAllDevices: true })
    expect(options).not.toHaveProperty('filters')
    expect(options.optionalServices).toContain(DOT)
  })

  it('stays quiet only when the list was closed', () => {
    expect(bluetoothError(Object.assign(new Error('User cancelled'), { name: 'NotFoundError' }))).toBeNull()
    expect(bluetoothError(new Error('GATT failed'))).toBe('GATT failed')
    expect(bluetoothError(undefined)).toContain('?')
  })
})

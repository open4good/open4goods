import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import PwaBarcodeScanner from './PwaBarcodeScanner.vue'

const { zxingDecode, zxingLoaded } = vi.hoisted(() => ({
  zxingDecode: vi.fn(),
  zxingLoaded: vi.fn(),
}))

// Only the canvas work of the browser class is replaced: the DOM of the tests draws nothing.
vi.mock('@zxing/library', async importOriginal => {
  zxingLoaded()
  return {
    ...(await importOriginal<typeof import('@zxing/library')>()),
    BrowserCodeReader: class {
      decode = zxingDecode
    },
  }
})

const EAN = '5901234123457'
const stopTrack = vi.fn()
const getUserMedia = vi.fn()
const detect = vi.fn()

const stubNativeReader = (formats: string[]) =>
  vi.stubGlobal(
    'BarcodeDetector',
    class {
      static getSupportedFormats = async () => formats
      detect = detect
    }
  )

const mountScanner = (active = true) =>
  mount(PwaBarcodeScanner, {
    props: {
      active,
      loadingLabel: 'Loading…',
      errorLabel: 'Camera unavailable.',
    },
    global: { stubs: { VProgressCircular: true } },
  })

describe('PwaBarcodeScanner', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getUserMedia.mockResolvedValue({ getTracks: () => [{ stop: stopTrack }] })
    vi.stubGlobal('navigator', { mediaDevices: { getUserMedia } })
    vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue()
    vi.spyOn(HTMLMediaElement.prototype, 'srcObject', 'set').mockImplementation(
      () => {}
    )
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('reads with the native detector and never loads ZXing', async () => {
    stubNativeReader(['ean_13', 'qr_code'])
    detect.mockResolvedValue([{ rawValue: ` ${EAN} ` }])

    const wrapper = mountScanner()
    await vi.waitFor(() => expect(wrapper.emitted('decode')).toEqual([[EAN]]))

    expect(stopTrack).toHaveBeenCalledOnce()
    expect(zxingLoaded).not.toHaveBeenCalled()
  })

  it.each([
    ['without a native detector', null],
    ['when the native detector does not read EAN-13', []],
  ])('reads with ZXing %s', async (_, formats) => {
    if (formats) {
      stubNativeReader(formats)
    }
    const { NotFoundException } = await import('@zxing/library')
    zxingDecode
      .mockImplementationOnce(() => {
        throw new NotFoundException()
      })
      .mockReturnValue({ getText: () => EAN })
    const warn = vi.spyOn(console, 'warn')

    const wrapper = mountScanner()
    await vi.waitFor(() => expect(wrapper.emitted('decode')).toEqual([[EAN]]))

    // The first frame had no barcode: no noise, next frame.
    expect(zxingDecode).toHaveBeenCalledTimes(2)
    expect(warn).not.toHaveBeenCalled()
    expect(detect).not.toHaveBeenCalled()
  })

  it('keeps reading after a frame that fails', async () => {
    stubNativeReader(['ean_13'])
    detect
      .mockRejectedValueOnce(new Error('frame not ready'))
      .mockResolvedValue([{ rawValue: EAN }])
    vi.spyOn(console, 'warn').mockImplementation(() => {})

    const wrapper = mountScanner()

    await vi.waitFor(() => expect(wrapper.emitted('decode')).toEqual([[EAN]]))
  })

  it('says that the camera is unavailable', async () => {
    getUserMedia.mockRejectedValue(new Error('NotAllowedError'))
    vi.spyOn(console, 'error').mockImplementation(() => {})

    const wrapper = mountScanner()
    await flushPromises()

    expect(wrapper.get('[data-test="pwa-barcode-status"]').text()).toBe(
      'Camera unavailable.'
    )
    expect(wrapper.emitted('error')).toEqual([['Camera unavailable.']])
    expect(wrapper.find('[data-test="pwa-barcode-placeholder"]').exists()).toBe(
      false
    )
  })

  it('releases the camera granted after the scanner was closed', async () => {
    let grant = (_stream: unknown) => {}
    getUserMedia.mockReturnValue(new Promise(resolve => (grant = resolve)))

    const wrapper = mountScanner()
    await wrapper.setProps({ active: false })
    grant({ getTracks: () => [{ stop: stopTrack }] })
    await flushPromises()

    expect(stopTrack).toHaveBeenCalledOnce()
    expect(wrapper.emitted()).toEqual({})
  })

  it('leaves the camera alone while inactive', async () => {
    mountScanner(false)
    await flushPromises()

    expect(getUserMedia).not.toHaveBeenCalled()
  })
})

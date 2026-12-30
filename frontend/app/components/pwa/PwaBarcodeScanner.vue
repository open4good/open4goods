<template>
  <div class="pwa-barcode-scanner" data-test="pwa-barcode-scanner">
    <div class="pwa-barcode-scanner__viewport">
      <video
        ref="videoRef"
        class="pwa-barcode-scanner__video"
        :class="{ 'pwa-barcode-scanner__video--reading': isReading }"
        data-test="pwa-barcode-video"
        autoplay
        playsinline
        muted
      />
      <div
        v-if="isReading"
        class="pwa-barcode-scanner__frame"
        aria-hidden="true"
      />
      <div
        v-else-if="!statusMessage"
        class="pwa-barcode-scanner__placeholder"
        data-test="pwa-barcode-placeholder"
      >
        <v-progress-circular
          indeterminate
          size="32"
          color="primary"
          class="mr-2"
        />
        <p class="pwa-barcode-scanner__status">{{ loadingLabel }}</p>
      </div>
      <p
        v-else
        class="pwa-barcode-scanner__status"
        role="alert"
        data-test="pwa-barcode-status"
      >
        {{ statusMessage }}
      </p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

interface Props {
  active: boolean
  loadingLabel: string
  errorLabel: string
}

const props = defineProps<Props>()
const emit = defineEmits<{ (event: 'decode' | 'error', value: string): void }>()

/** The barcode in the current frame of the video, or null. */
type ReadFrame = (video: HTMLVideoElement) => Promise<string | null>

// Barcode Detection API, not yet in TypeScript's DOM lib: only what is used here.
interface NativeBarcodeDetector {
  detect(source: HTMLVideoElement): Promise<{ rawValue: string }[]>
}
interface NativeBarcodeDetectorConstructor {
  new (options: { formats: string[] }): NativeBarcodeDetector
  getSupportedFormats(): Promise<string[]>
}

const NATIVE_FORMATS = ['ean_13', 'ean_8', 'upc_a', 'code_128']
const FRAME_INTERVAL_MS = 100

const videoRef = ref<HTMLVideoElement | null>(null)
const isReading = ref(false)
const statusMessage = ref('')

let mediaStream: MediaStream | null = null
let nextFrame: ReturnType<typeof setTimeout> | undefined
// Changes at each start and stop: what an older start still awaits is then dropped.
let session = 0

/** The browser's own reader. Null without one, or when the device has no EAN-13 support behind the API. */
const nativeReader = async (): Promise<ReadFrame | null> => {
  const Detector = (
    window as typeof window & {
      BarcodeDetector?: NativeBarcodeDetectorConstructor
    }
  ).BarcodeDetector

  try {
    const supported = (await Detector?.getSupportedFormats()) ?? []
    if (!Detector || !supported.includes('ean_13')) {
      return null
    }
    const detector = new Detector({
      formats: NATIVE_FORMATS.filter(format => supported.includes(format)),
    })
    return async video => (await detector.detect(video))[0]?.rawValue ?? null
  } catch (error) {
    console.warn('Native barcode reader unavailable', error)
    return null
  }
}

/** ZXing, loaded only by the browsers without a native reader. */
const zxingReader = async (): Promise<ReadFrame> => {
  const {
    BarcodeFormat,
    BrowserCodeReader,
    ChecksumException,
    DecodeHintType,
    FormatException,
    MultiFormatOneDReader,
    NotFoundException,
  } = await import('@zxing/library')
  const hints = new Map([
    [
      DecodeHintType.POSSIBLE_FORMATS,
      [
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.CODE_128,
      ],
    ],
  ])
  // Not MultiFormatReader: it logs a stack trace per frame without a barcode.
  const reader = new BrowserCodeReader(
    new MultiFormatOneDReader(hints),
    FRAME_INTERVAL_MS,
    hints
  )
  return async video => {
    try {
      return reader.decode(video).getText()
    } catch (error) {
      if (
        error instanceof NotFoundException ||
        error instanceof ChecksumException ||
        error instanceof FormatException
      ) {
        return null
      }
      throw error
    }
  }
}

const stop = () => {
  session++
  clearTimeout(nextFrame)
  mediaStream?.getTracks().forEach(track => track.stop())
  mediaStream = null
  isReading.value = false
}

const start = async () => {
  stop()
  statusMessage.value = ''
  const current = session
  const isStale = () => current !== session

  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: false,
      video: { facingMode: { ideal: 'environment' } },
    })
    const video = videoRef.value
    if (isStale() || !video) {
      stream.getTracks().forEach(track => track.stop())
      return
    }
    mediaStream = stream
    video.srcObject = stream
    await video.play()

    const readFrame = (await nativeReader()) ?? (await zxingReader())
    if (isStale()) {
      return
    }
    isReading.value = true

    const readNext = async () => {
      let code: string | undefined
      try {
        code = (await readFrame(video))?.trim()
      } catch (error) {
        console.warn('Barcode detection failed', error)
      }
      if (isStale()) {
        return
      }
      if (code) {
        stop()
        emit('decode', code)
        return
      }
      nextFrame = setTimeout(readNext, FRAME_INTERVAL_MS)
    }
    await readNext()
  } catch (error) {
    if (isStale()) {
      return
    }
    console.error('Barcode scanner failed to start', error)
    stop()
    statusMessage.value = props.errorLabel
    emit('error', props.errorLabel)
  }
}

const toggle = (isActive: boolean) => (isActive ? start() : stop())

// Mounted first: the stream needs the <video> element.
onMounted(() => toggle(props.active))
watch(() => props.active, toggle)
onBeforeUnmount(stop)
</script>

<style scoped lang="sass">
.pwa-barcode-scanner__viewport
  position: relative
  overflow: hidden
  border-radius: 20px
  background: rgba(var(--v-theme-surface-glass), 0.95)
  min-height: 280px
  display: flex
  align-items: center
  justify-content: center

.pwa-barcode-scanner__video
  position: absolute
  inset: 0
  width: 100%
  height: 100%
  object-fit: cover
  background: #000
  // Not `display: none`: Safari on iOS may not play a video that has no box.
  opacity: 0

.pwa-barcode-scanner__video--reading
  opacity: 1

.pwa-barcode-scanner__frame
  position: absolute
  inset: 20%
  border: 2px solid #fff
  border-radius: 12px
  box-shadow: 0 0 0 100vmax rgba(0, 0, 0, 0.45)

.pwa-barcode-scanner__placeholder
  display: flex
  align-items: center
  justify-content: center
  gap: 8px
  flex-direction: column

.pwa-barcode-scanner__status
  text-align: center
  color: rgba(var(--v-theme-text-neutral-secondary), 0.9)
  margin: 0
  padding: 12px 16px
</style>

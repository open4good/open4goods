// vue-barcode-reader 1.0.3 ships plain .vue sources without type declarations.
declare module 'vue-barcode-reader' {
  import type { Component } from 'vue'

  export const StreamBarcodeReader: Component
  export const ImageBarcodeReader: Component
}

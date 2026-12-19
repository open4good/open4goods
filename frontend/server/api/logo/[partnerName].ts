import { sendApiAsset } from '../../utils/asset-proxy'

/** Partner logo served by front-api (`/logo/<partnerName>`). */
export default defineEventHandler(event =>
  sendApiAsset(event, 'logo', 'partnerName', useRuntimeConfig(event).apiUrl)
)

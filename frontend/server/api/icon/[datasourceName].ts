import { sendApiAsset } from '../../utils/asset-proxy'

/** Datasource icon served by front-api (`/icon/<datasourceName>`). */
export default defineEventHandler(event =>
  sendApiAsset(event, 'icon', 'datasourceName', useRuntimeConfig(event).apiUrl)
)

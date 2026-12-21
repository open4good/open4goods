import { relayMetriksEvents } from '../../utils/metriks-events'

export default defineEventHandler(event =>
  relayMetriksEvents(event, 'seo-templates')
)

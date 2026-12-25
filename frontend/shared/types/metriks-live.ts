/**
 * Response of api `GET /api/metriks/live` (`MetriksLiveResponse`, GOU-4573), relayed as is by the Nuxt route
 * `/api/metriks/live` (GOU-4575). api is not front-api: no generated client covers it, so the contract is
 * written here, field for field. Dates are `YYYY-MM-DD` days in `Europe/Paris`; a measure of a source in error
 * is `null`, never 0.
 */
export type MetriksSourceKind = 'traffic' | 'clicks' | 'revenue' | 'clicks_only'

export type MetriksSourceStatus = 'ok' | 'error' | 'disabled'

export interface MetriksLiveSource {
  id: string
  kind: MetriksSourceKind
  status: MetriksSourceStatus
  message: string | null
}

/** Traffic as Plausible received it, robot and other hosts included (GOU-5230). */
export interface MetriksLiveRawTraffic {
  visitors: number
  visits: number
  pageviews: number
}

export interface MetriksLiveDay {
  date: string
  visitors: number | null
  visits: number | null
  pageviews: number | null
  clicks: number | null
  commissionPending: number | null
  commissionValidated: number | null
  sales: number | null
  /** `null` when it cannot be read; the three traffic figures above leave the robot out. */
  raw: MetriksLiveRawTraffic | null
}

export interface MetriksLiveNetworkDay {
  date: string
  clicks: number | null
  commissionPending: number | null
  commissionValidated: number | null
  sales: number | null
}

export interface MetriksLiveNetwork {
  network: string
  days: MetriksLiveNetworkDay[]
}

export interface MetriksLiveTop {
  key: string
  visitors: number
  visits: number
  pageviews: number
}

export interface MetriksLiveWindow {
  start: string
  end: string
  visitors: number | null
  visits: number | null
  pageviews: number | null
  topSources: MetriksLiveTop[] | null
  topPages: MetriksLiveTop[] | null
  raw: MetriksLiveRawTraffic | null
}

export type MetriksWindowKey =
  '1d' | 'prev1d' | '7d' | 'prev7d' | '28d' | 'prev28d'

export interface MetriksLiveMerchantDay {
  date: string
  merchant: string
  network: string
  clicks: number | null
  commission: number | null
  sales: number | null
}

export interface MetriksLiveSale {
  date: string
  network: string
  merchant: string
  status: string
  commission: number | null
  origin: string | null
  gtins: string[]
}

export interface MetriksLiveOriginDay {
  date: string
  origin: string
  clicks: number
}

export interface MetriksLiveResponse {
  generatedAt: string
  zone: string
  firstDay: string
  lastDay: string
  sources: MetriksLiveSource[]
  days: MetriksLiveDay[]
  networks: MetriksLiveNetwork[]
  windows: Partial<Record<MetriksWindowKey, MetriksLiveWindow>>
  merchantDays: MetriksLiveMerchantDay[] | null
  sales: MetriksLiveSale[] | null
  originClicks: MetriksLiveOriginDay[] | null
}

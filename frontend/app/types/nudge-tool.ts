import type { VerticalConfigDto } from '~~/shared/api-client'

export type NudgeToolCategory = VerticalConfigDto & {
  externalLink?: string
  tooltip?: string
}

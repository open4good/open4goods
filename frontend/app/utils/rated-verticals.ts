import type { VerticalConfigDto } from '~~/shared/api-client'

type RatedVerticalFields = Partial<
  Pick<VerticalConfigDto, 'enabled' | 'verticalHomeUrl' | 'verticalHomeTitle'>
>

/**
 * Whether `CategoryIllustratedGrid` shows this vertical: enabled (a payload without the field counts as enabled),
 * with a home page and a title. A page that frames the grid with a heading asks the same question to hide both.
 */
export const isRatedVertical = (
  vertical: RatedVerticalFields | null | undefined
): boolean =>
  Boolean(
    vertical &&
    vertical.enabled !== false &&
    vertical.verticalHomeUrl?.trim().replace(/^\/+/, '') &&
    vertical.verticalHomeTitle?.trim()
  )

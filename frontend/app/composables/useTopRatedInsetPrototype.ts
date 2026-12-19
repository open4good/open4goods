// PROTOTYPE GOU-4526, NOT FOR MERGE. Picks the variant of the "top rated" inset (DA lot 3) from the
// `nudger-proto-encart` cookie (`a` or `b`); without it, articles and guides render unchanged.
export type TopRatedInsetVariant = 'a' | 'b'

export const useTopRatedInsetPrototype = () => {
  const cookie = useCookie<string | null>('nudger-proto-encart', {
    default: () => null,
  })

  return computed<TopRatedInsetVariant | null>(() =>
    cookie.value === 'a' || cookie.value === 'b' ? cookie.value : null
  )
}

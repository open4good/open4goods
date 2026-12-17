// PROTOTYPE GOU-4308, NOT FOR MERGE. Picks the list card variant from the `nudger-proto-carte`
// cookie (`a` or `b`); without it, the current cards render unchanged.
export type ListCardVariant = 'a' | 'b'

export const useListCardPrototype = () => {
  const cookie = useCookie<string | null>('nudger-proto-carte', {
    default: () => null,
  })

  return computed<ListCardVariant | null>(() =>
    cookie.value === 'a' || cookie.value === 'b' ? cookie.value : null
  )
}

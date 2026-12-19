// PROTOTYPE GOU-4593, NOT FOR MERGE. DA phase 4 board: the `nudger-proto` cookie picks the state of every page
// of the board: absent = current site, `p` = proposal, `b` = proposal plus the variant B where a page has one.
// One cookie for the whole board (instead of one per lot) so the end-to-end journey renders in one state.
export type ProtoPlancheState = 'p' | 'b' | null

export const useProtoPlanche = () => {
  const cookie = useCookie<string | null>('nudger-proto', {
    default: () => null,
  })
  const state = computed<ProtoPlancheState>(() =>
    cookie.value === 'p' || cookie.value === 'b' ? cookie.value : null
  )
  return {
    state,
    on: computed(() => state.value !== null),
    b: computed(() => state.value === 'b'),
  }
}

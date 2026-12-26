import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import CategoryDocumentationRail from './CategoryDocumentationRail.vue'

describe('CategoryDocumentationRail', () => {
  it('shows the real title of a guide, else its slug in words (GOU-5359)', async () => {
    const wrapper = await mountSuspended(CategoryDocumentationRail, {
      props: {
        wikiPages: [],
        verticalHomeUrl: 'kuehlschraenke',
        guideSlugs: ['nutzinhalt', 'froid-ventile', 'sans-titre', 'titre-vide'],
        guideTitles: {
          nutzinhalt: 'Welches Kühlschrank-Volumen wählen?',
          'froid-ventile': 'Froid ventilé ou froid statique ?',
          'titre-vide': ' ',
        },
      },
    })

    expect(
      wrapper
        .findAllComponents({ name: 'VListItem' })
        .map(item => [item.props('to'), item.text()])
    ).toEqual([
      ['/kuehlschraenke/nutzinhalt', 'Welches Kühlschrank-Volumen wählen?'],
      ['/kuehlschraenke/froid-ventile', 'Froid ventilé ou froid statique ?'],
      ['/kuehlschraenke/sans-titre', 'Sans Titre'],
      ['/kuehlschraenke/titre-vide', 'Titre Vide'],
    ])
  })
})

import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import ProductRelatedLinks from './ProductRelatedLinks.vue'

// Stubs expose the raw `to` prop: a real NuxtLink would resolve a relative
// target against the test route (/) and hide the bug this spec guards.
const LinkStub = {
  props: ['to'],
  template: '<a class="link-stub" :data-to="to"><slot /></a>',
}

const mountLinks = (verticalHomeUrl: string) =>
  mountSuspended(ProductRelatedLinks, {
    props: {
      products: [],
      subCategory: null,
      verticalHomeUrl,
      verticalTitle: 'réfrigérateurs',
      guides: ['quel-volume-de-frigo-selon-le-nombre-de-personnes'],
    },
    global: {
      stubs: { NuxtLink: LinkStub, VBtn: LinkStub },
    },
  })

describe('ProductRelatedLinks', () => {
  it.each(['frigos', '/frigos', '/frigos/', ' frigos '])(
    'links to the vertical home and its guides from the site root (%j)',
    async verticalHomeUrl => {
      const wrapper = await mountLinks(verticalHomeUrl)

      const targets = wrapper
        .findAll('.link-stub')
        .map(link => link.attributes('data-to'))

      expect(targets).toEqual([
        '/frigos',
        '/frigos/quel-volume-de-frigo-selon-le-nombre-de-personnes',
      ])
    }
  )

  it('renders no vertical or guide link without a vertical home', async () => {
    const wrapper = await mountLinks('  ')

    expect(wrapper.findAll('.link-stub')).toHaveLength(0)
  })
})

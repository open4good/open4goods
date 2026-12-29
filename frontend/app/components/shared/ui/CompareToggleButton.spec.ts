import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import frFR from '~~/i18n/locales/fr-FR.json'
import CompareToggleButton from './CompareToggleButton.vue'
import type { ProductDto } from '~~/shared/api-client'
import { useProductCompareStore } from '~/stores/useProductCompareStore'

const messages = frFR.products.compare
const product: ProductDto = {
  gtin: 1234567890123,
  identity: { bestName: 'Téléviseur test' },
} as ProductDto

// The button renders as plain HTML, its tooltip only once used (GOU-5558).
describe('CompareToggleButton', () => {
  beforeEach(() => {
    // Vuetify overlays listen to it; happy-dom has none.
    vi.stubGlobal('visualViewport', new EventTarget())
  })

  afterEach(() => {
    useProductCompareStore().clear()
    vi.unstubAllGlobals()
  })

  const mountButton = (
    props: Partial<InstanceType<typeof CompareToggleButton>['$props']> = {}
  ) =>
    mountSuspended(CompareToggleButton, {
      props: { product, ...props },
      attachTo: document.body,
    })

  it('renders a plain button named for the screen readers', async () => {
    const wrapper = await mountButton()
    const button = wrapper.get('[data-test="product-compare-toggle"]')

    expect(button.element.tagName).toBe('BUTTON')
    expect(button.attributes('type')).toBe('button')
    expect(button.attributes('aria-pressed')).toBe('false')
    expect(button.attributes('aria-label')).toBe(messages.addToList)
    expect(button.attributes('disabled')).toBeUndefined()
    expect(button.classes()).toEqual(
      expect.arrayContaining(['v-btn', 'v-btn--variant-flat', 'bg-primary'])
    )
    expect(button.find('svg path').attributes('d')).toBeTruthy()

    await wrapper.unmount()
  })

  it('creates its tooltip on the first hover or focus only', async () => {
    const wrapper = await mountButton()
    const button = wrapper.get('[data-test="product-compare-toggle"]')

    expect(wrapper.findComponent({ name: 'VTooltip' }).exists()).toBe(false)

    await button.trigger('mouseenter')
    const tooltip = wrapper.findComponent({ name: 'VTooltip' })
    expect(tooltip.props('text')).toBe(messages.addToList)
    expect(tooltip.props('modelValue')).toBe(true)
    expect(tooltip.props('activator')).toBe(button.element)

    await button.trigger('mouseleave')
    expect(tooltip.props('modelValue')).toBe(false)

    await wrapper.unmount()
  })

  it('opens its tooltip on a first keyboard focus', async () => {
    const wrapper = await mountButton()
    const button = wrapper.get('[data-test="product-compare-toggle"]')

    ;(button.element as HTMLButtonElement).focus()
    await nextTick()
    const tooltip = wrapper.findComponent({ name: 'VTooltip' })
    expect(tooltip.props('modelValue')).toBe(true)

    await button.trigger('blur')
    expect(tooltip.props('modelValue')).toBe(false)

    await wrapper.unmount()
  })

  it('toggles the product without letting the click reach the card', async () => {
    const wrapper = await mountButton()
    const button = wrapper.get('[data-test="product-compare-toggle"]')
    let cardClicks = 0
    const countCardClick = () => cardClicks++
    document.body.addEventListener('click', countCardClick)

    await button.trigger('click')
    await nextTick()

    expect(button.attributes('aria-pressed')).toBe('true')
    expect(button.attributes('aria-label')).toBe(
      messages.removeSingle.replace('{name}', 'Téléviseur test')
    )
    expect(wrapper.emitted('toggled')).toEqual([[product, true]])
    expect(cardClicks).toBe(0)

    await button.trigger('click')
    await nextTick()
    expect(button.attributes('aria-pressed')).toBe('false')

    document.body.removeEventListener('click', countCardClick)
    await wrapper.unmount()
  })

  it('is disabled when the product cannot be compared', async () => {
    const wrapper = await mountButton({ product: {} as ProductDto })
    const button = wrapper.get('[data-test="product-compare-toggle"]')

    expect(button.attributes('disabled')).toBeDefined()
    expect(button.classes()).toContain('v-btn--disabled')
    expect(button.attributes('aria-label')).toBe(messages.missingIdentifier)

    await button.trigger('click')
    expect(wrapper.emitted('toggled')).toBeUndefined()

    await wrapper.unmount()
  })

  it('shows a loader while a text button toggles', async () => {
    const wrapper = await mountButton({ variant: 'button-text' })
    const button = wrapper.get('[data-test="product-compare-toggle"]')

    expect(button.text()).toContain(messages.addButtonFull)

    await button.trigger('click')

    expect(button.attributes('aria-busy')).toBe('true')
    expect(button.attributes('tabindex')).toBe('-1')
    expect(button.find('.v-btn__loader').exists()).toBe(true)

    await vi.waitFor(() =>
      expect(button.attributes('aria-pressed')).toBe('true')
    )
    expect(button.attributes('aria-busy')).toBeUndefined()
    expect(button.find('.v-btn__loader').exists()).toBe(false)
    expect(button.text()).toContain(messages.removeButtonFull)

    await wrapper.unmount()
  })
})

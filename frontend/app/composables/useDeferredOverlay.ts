import { reactive, shallowReactive } from 'vue'

const isFocusVisible = (element: HTMLElement) => {
  try {
    return element.matches(':focus-visible')
  } catch {
    // A DOM without the selector (tests): the focus counts as a keyboard one.
    return true
  }
}

/**
 * Tooltips and menus of plain HTML elements, created on their first use (GOU-5558).
 *
 * A `v-tooltip` or `v-menu` with an activator slot is a whole component on every card the server renders, though
 * a visitor opens few of them. Here the element is plain HTML: its first hover, keyboard focus or click mounts the
 * overlay with that element as its `activator`, already open; Vuetify then binds its own events to the element
 * (hover, focus, click, `Escape`, focus return) for the next uses.
 */
export const useDeferredOverlay = () => {
  const activators = shallowReactive(new Map<string, HTMLElement>())
  const open = reactive<Record<string, boolean>>({})

  /** Mounts the overlay of `key` on the element of the event, open. A focus opens it only from the keyboard. */
  const activate = (key: string, event: Event) => {
    const element = event.currentTarget
    if (activators.has(key) || !(element instanceof HTMLElement)) {
      return
    }
    if (event.type === 'focus' && !isFocusVisible(element)) {
      return
    }
    activators.set(key, element)
    open[key] = true
  }

  /** Closes a tooltip the pointer or the focus leaves before Vuetify has bound its own events. */
  const close = (key: string) => {
    open[key] = false
  }

  return { activators, open, activate, close }
}

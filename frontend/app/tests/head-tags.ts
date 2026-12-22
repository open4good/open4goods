import { injectHead, useNuxtApp } from '#imports'

/** A tag of `document.head`, in the shape the specs read. */
export interface RenderedHeadTag {
  tag: string
  props: Record<string, string>
  textContent: string
  innerHTML: string
}

/**
 * Tags unhead writes into `document.head` for the pages mounted by a spec. unhead v3 has no
 * `head.resolveTags()` any more: render, then read the DOM. Nuxt holds that render until a page is
 * loaded, which a component mounted alone never reports: `page:finish` releases it. unhead then
 * writes the tags in the next task.
 */
export const renderedHeadTags = async (): Promise<RenderedHeadTag[]> => {
  const head = injectHead()
  await useNuxtApp().callHook('page:finish')
  head.render()
  await new Promise(resolve => setTimeout(resolve, 0))
  return [...document.head.children].map(element => ({
    tag: element.tagName.toLowerCase(),
    props: Object.fromEntries(
      [...element.attributes].map(({ name, value }) => [name, value])
    ),
    textContent: element.textContent ?? '',
    innerHTML: element.innerHTML,
  }))
}

<template>
  <article class="buying-guide">
    <v-progress-linear
      class="buying-guide__progress"
      color="primary"
      :model-value="readingProgress"
      height="3"
      :aria-label="t('buyingGuide.article.progressAria')"
    />

    <v-container v-if="doc.draft" class="pb-0">
      <ContentDraftBanner
        data-test="guide-draft-banner"
        :message="t('buyingGuide.article.draftBanner')"
      />
    </v-container>
    <PageBanner
      :detached="doc.draft === true"
      :title="doc.title ?? ''"
      :heading-id="headingId"
      :breadcrumbs="bannerBreadcrumbs"
      :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
      :meta="bannerMeta"
    >
      <template v-if="doc.description" #intro>
        <p>{{ doc.description }}</p>
      </template>
    </PageBanner>
    <v-container class="buying-guide__container">
      <div class="buying-guide__layout">
        <aside
          v-if="tocItems.length"
          class="buying-guide__toc-rail d-none d-md-block"
        >
          <StickySectionNavigation
            :sections="tocSections"
            :active-section="activeSection"
            :aria-label="t('buyingGuide.article.tocAria')"
            @navigate="navigateToSection"
          />
        </aside>

        <main class="buying-guide__reader">
          <v-expansion-panels
            v-if="tocItems.length"
            variant="accordion"
            class="buying-guide__mobile-toc d-md-none"
          >
            <v-expansion-panel>
              <v-expansion-panel-title expand-icon="mdi-chevron-down">
                {{ t('docs.labels.toc') }}
              </v-expansion-panel-title>
              <v-expansion-panel-text>
                <StickySectionNavigation
                  :sections="tocSections"
                  :active-section="activeSection"
                  :aria-label="t('buyingGuide.article.tocAria')"
                  orientation="horizontal"
                  :sticky="false"
                  @navigate="navigateToSection"
                />
              </v-expansion-panel-text>
            </v-expansion-panel>
          </v-expansion-panels>

          <v-alert
            v-if="!doc.body"
            type="info"
            variant="tonal"
            class="buying-guide__empty"
          >
            {{ t('docs.errors.load') }}
          </v-alert>

          <div
            v-else
            ref="contentRoot"
            class="buying-guide__content docs-prose"
            role="article"
            :aria-label="t('docs.labels.article')"
          >
            <ContentRenderer
              :value="renderedDoc"
              :components="resolvedComponents"
            />
          </div>
        </main>
      </div>
    </v-container>
  </article>
</template>

<script setup lang="ts">
import {
  computed,
  defineAsyncComponent,
  h,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
} from 'vue'

import { createContentComponents } from '~/components/docs/content-components'
import ContentDraftBanner from '~/components/shared/ui/ContentDraftBanner.vue'
import StickySectionNavigation from '~/components/shared/ui/StickySectionNavigation.vue'
import {
  provideGuideContext,
  type GuideContext,
} from '~/composables/useGuideContext'
import type { DocsDoc } from '~/composables/useDocsContent'
import { SECTION_SCROLL_OFFSET_PX } from '~/constants/scroll'
import { defineLazyHydratedComponent } from '~/utils/_lazy-hydrated-component'
import type { BlogMinimarkNode } from '~~/shared/utils/blog-document'
import {
  insertAfterStandfirst,
  resolveTopRatedInsetVertical,
  topRatedInsetNode,
} from '~~/shared/utils/top-rated-inset'

// Async: a static import would move the banner stylesheet to other CSS chunks (config/style-chunks.ts).
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

type TocItem = {
  id: string
  text?: string
  title?: string
  depth: number
}

const props = defineProps<{
  doc: DocsDoc
  guideContext: GuideContext
  breadcrumbs: Array<{ title?: string; link?: string; to?: string }>
}>()

const { t, locale } = useI18n()

provideGuideContext(props.guideContext)

// A draft served for review on beta (NUXT_BLOG_SHOW_DRAFTS=true): never indexed, never cached.
useSeoMeta({
  robots: () => (props.doc.draft ? 'noindex, nofollow' : undefined),
})
useDraftHtmlCacheOptOut(Boolean(props.doc.draft))

const activeSection = ref('')
const readingProgress = ref(0)
const contentRoot = ref<HTMLElement | null>(null)
let observer: IntersectionObserver | null = null

// DA v1: white banner with a rule (docs/design/bandeau-en-tete.md): the page breadcrumb, the title, one meta
// line (update · reading time) and the description; no eyebrow, tags, hero image nor entrance animation.
const headingId = useId()

const bannerBreadcrumbs = computed(() =>
  props.breadcrumbs.map(item => ({
    title: item.title ?? '',
    link: item.to ?? item.link,
  }))
)

const bannerMeta = computed(() =>
  [
    props.doc.updatedAt
      ? t('buyingGuide.article.updated', { date: formattedDate.value })
      : null,
    readingTimeLabel.value,
  ]
    .filter(Boolean)
    .join(' · ')
)

const formattedDate = computed(() => {
  if (!props.doc.updatedAt) {
    return ''
  }

  const parsed = new Date(props.doc.updatedAt)

  if (Number.isNaN(parsed.getTime())) {
    return props.doc.updatedAt
  }

  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
  }).format(parsed)
})

const tocItems = computed<TocItem[]>(() => {
  const body = props.doc.body as { toc?: { links?: TocItem[] } } | undefined
  const items = body?.toc?.links ?? []

  return items.filter(item => item.id && item.depth <= 3)
})

const tocSections = computed(() =>
  tocItems.value.map(item => ({
    id: item.id,
    label: item.text ?? item.title ?? item.id,
  }))
)

const plainBodyText = computed(() => collectPlainText(props.doc.body))

const readingTimeMinutes = computed(() => {
  const wordCount = plainBodyText.value.split(/\s+/u).filter(Boolean).length

  if (!wordCount) {
    return 0
  }

  return Math.max(1, Math.ceil(wordCount / 220))
})

const readingTimeLabel = computed(() => {
  if (!readingTimeMinutes.value) {
    return ''
  }

  return t('buyingGuide.article.readingTime', {
    minutes: readingTimeMinutes.value,
  })
})

const navigateToSection = (sectionId: string) => {
  activeSection.value = sectionId

  if (!import.meta.client) {
    return
  }

  const target = document.getElementById(sectionId)

  if (!target) {
    return
  }

  window.scrollTo({
    top:
      target.getBoundingClientRect().top +
      window.scrollY -
      SECTION_SCROLL_OFFSET_PX,
    behavior: 'smooth',
  })
}

const updateReadingProgress = () => {
  if (!import.meta.client || !contentRoot.value) {
    return
  }

  const rect = contentRoot.value.getBoundingClientRect()
  const start = window.scrollY + rect.top - SECTION_SCROLL_OFFSET_PX
  const end = start + contentRoot.value.offsetHeight - window.innerHeight
  const scrolled = window.scrollY - start
  const progress = end <= start ? 100 : (scrolled / (end - start)) * 100

  readingProgress.value = Math.min(100, Math.max(0, progress))
}

const updateActiveSectionFromScroll = () => {
  if (!import.meta.client || !tocItems.value.length) {
    return
  }

  const current = tocItems.value
    .map(item => document.getElementById(item.id))
    .filter((element): element is HTMLElement => Boolean(element))
    .reverse()
    .find(element => element.getBoundingClientRect().top <= 120)

  if (current) {
    activeSection.value = current.id
  }
}

const handleScroll = () => {
  updateReadingProgress()
  updateActiveSectionFromScroll()
}

const setupScrollSpy = async () => {
  if (!import.meta.client) {
    return
  }

  await nextTick()
  updateReadingProgress()
  updateActiveSectionFromScroll()

  if (observer) {
    observer.disconnect()
  }

  if ('IntersectionObserver' in window) {
    observer = new IntersectionObserver(
      entries => {
        const visibleEntry = entries
          .filter(entry => entry.isIntersecting)
          .sort(
            (first, second) =>
              first.boundingClientRect.top - second.boundingClientRect.top
          )[0]

        if (visibleEntry?.target.id) {
          activeSection.value = visibleEntry.target.id
        }
      },
      {
        rootMargin: `-${SECTION_SCROLL_OFFSET_PX}px 0px -65% 0px`,
        threshold: 0.01,
      }
    )

    tocItems.value.forEach(item => {
      const heading = document.getElementById(item.id)

      if (heading) {
        observer?.observe(heading)
      }
    })
  }

  window.addEventListener('scroll', handleScroll, { passive: true })
  window.addEventListener('resize', updateReadingProgress, { passive: true })
}

onMounted(() => {
  void setupScrollSpy()
})

onBeforeUnmount(() => {
  observer?.disconnect()

  if (import.meta.client) {
    window.removeEventListener('scroll', handleScroll)
    window.removeEventListener('resize', updateReadingProgress)
  }
})

// "Top rated" inset of DA lot 3 (GOU-4642): after the standfirst, for the vertical of the guide's
// category. Server rendered, hydrated on scroll; behind `topRatedInsetEnabled`, never prefetched
// (`config/manifest-preload.ts`).
const TopRatedInsetOnScroll = defineLazyHydratedComponent(
  () => import('~/components/product/TopRatedInset.vue')
)
const runtimeConfig = useRuntimeConfig()
const renderedDoc = computed(() => {
  const body = props.doc.body as
    { type: 'minimark'; value?: BlogMinimarkNode[] } | undefined
  const vertical = runtimeConfig.public.topRatedInsetEnabled
    ? resolveTopRatedInsetVertical({
        pageType: 'guide',
        verticalId: props.guideContext.verticalId,
      })
    : null
  if (!vertical || !Array.isArray(body?.value)) {
    return props.doc
  }
  return {
    ...props.doc,
    body: {
      ...body,
      value: insertAfterStandfirst(
        body.value,
        topRatedInsetNode({
          vertical,
          categoryTitle: props.guideContext.categoryTitle,
        })
      ),
    },
  }
})
const resolvedComponents = {
  ...createContentComponents(),
  TopRatedInset: (attrs: Record<string, unknown>) =>
    attrs.vertical
      ? h(TopRatedInsetOnScroll, {
          vertical: String(attrs.vertical),
          pageType: 'guide',
          categoryTitle: attrs.categoryTitle
            ? String(attrs.categoryTitle)
            : undefined,
        })
      : null,
}

const collectPlainText = (value: unknown): string => {
  if (!value) {
    return ''
  }

  if (typeof value === 'string') {
    return value
  }

  if (Array.isArray(value)) {
    return value.map(item => collectPlainText(item)).join(' ')
  }

  if (typeof value === 'object') {
    const record = value as Record<string, unknown>

    return Object.entries(record)
      .filter(([key]) => !['toc', 'props', 'id', 'tag', 'type'].includes(key))
      .map(([, item]) => collectPlainText(item))
      .join(' ')
  }

  return ''
}
</script>

<style scoped>
.buying-guide {
  background: rgb(var(--v-theme-surface-default));
  color: rgb(var(--v-theme-text-neutral-strong));
}

.buying-guide__progress {
  position: sticky;
  top: 64px;
  z-index: 12;
}

.buying-guide__container {
  padding-top: clamp(1.25rem, 3vw, 2.5rem);
  padding-bottom: clamp(2.5rem, 5vw, 4rem);
}

.buying-guide__layout {
  display: grid;
  grid-template-columns: minmax(11rem, 15rem) minmax(0, 74ch);
  gap: clamp(2rem, 4vw, 4rem);
  align-items: start;
  justify-content: center;
}

.buying-guide__toc-rail {
  min-width: 0;
}

.buying-guide__reader {
  min-width: 0;
  width: 100%;
}

.buying-guide__mobile-toc {
  margin-bottom: 1rem;
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.2);
  border-radius: 8px;
  overflow: hidden;
}

.buying-guide__content {
  max-width: 74ch;
}

.buying-guide__content :deep(.buying-guide__markdown-title--duplicate) {
  display: none;
}

.buying-guide__content :deep(> h1:first-child) {
  display: none;
}

.buying-guide__empty {
  max-width: 76ch;
}

@media (max-width: 959px) {
  .buying-guide__layout {
    display: block;
  }

  .buying-guide__progress {
    top: 56px;
  }
}
</style>

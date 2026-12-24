<template>
  <div class="product-gallery-wrapper" v-bind="$attrs">
    <div v-if="galleryItems.length" class="product-gallery">
      <div
        v-if="heroMedia"
        class="product-gallery__stage"
        :class="{ 'product-gallery__stage--video': heroMediaIsVideo }"
        data-testid="product-gallery-stage"
      >
        <button
          v-if="!heroMediaIsVideo"
          type="button"
          class="product-gallery__stage-trigger"
          :aria-label="stageAriaLabel"
          @click="openGallery(activeMediaIndex)"
          @keydown.enter.prevent="openGallery(activeMediaIndex)"
          @keydown.space.prevent="openGallery(activeMediaIndex)"
        >
          <NuxtImg
            v-if="heroMedia.type === 'image'"
            :src="heroMedia.previewUrl"
            :alt="heroMedia.alt"
            :sizes="HERO_IMAGE_SIZES"
            format="webp"
            :width="heroMedia.width"
            :height="heroMedia.height"
            class="product-gallery__stage-media"
            :preload="activeMediaIndex === initialMediaIndex"
            :loading="activeMediaIndex === initialMediaIndex ? 'eager' : 'lazy'"
            :fetchpriority="
              activeMediaIndex === initialMediaIndex ? 'high' : 'auto'
            "
            @error="handleImageError"
          />
          <NuxtImg
            v-else-if="heroMedia.posterUrl"
            :src="heroMedia.posterUrl"
            :alt="heroMedia.alt"
            format="webp"
            :width="heroMedia.width"
            :height="heroMedia.height"
            class="product-gallery__stage-media"
            loading="lazy"
            fetchpriority="low"
            @error="handleImageError"
          />
          <div
            v-if="heroMedia.type === 'video'"
            class="product-gallery__stage-overlay"
          >
            <v-icon
              :icon="mdiPlayCircleOutline"
              size="56"
              class="product-gallery__stage-icon"
            />
            <span class="product-gallery__sr-only">{{
              $t('product.hero.videoBadge')
            }}</span>
          </div>
        </button>
        <div v-else class="product-gallery__stage-video">
          <video
            ref="heroVideoElement"
            class="product-gallery__video"
            controls
            playsinline
            preload="metadata"
            :poster="heroMedia.posterUrl || heroMedia.previewUrl"
          >
            <source :src="heroMedia.videoUrl" />
          </video>
          <button
            type="button"
            class="product-gallery__video-badge"
            :aria-label="$t('product.hero.videoBadge')"
            @click="playHeroVideo"
            @keydown.enter.prevent="playHeroVideo"
            @keydown.space.prevent="playHeroVideo"
          >
            <v-icon :icon="mdiPlayCircleOutline" size="24" />
            <span>{{ $t('product.hero.videoBadge') }}</span>
          </button>
          <div
            class="product-gallery__stage-overlay product-gallery__stage-overlay--inline"
            aria-hidden="true"
          >
            <span class="product-gallery__sr-only">{{
              $t('product.hero.videoBadge')
            }}</span>
          </div>
          <button
            type="button"
            class="product-gallery__video-gallery-btn"
            :aria-label="stageAriaLabel"
            @click="openGalleryFromVideo(activeMediaIndex)"
            @keydown.enter.prevent="openGalleryFromVideo(activeMediaIndex)"
            @keydown.space.prevent="openGalleryFromVideo(activeMediaIndex)"
          >
            <v-icon :icon="mdiArrowExpand" size="18" />
            <span>{{ galleryButtonLabel }}</span>
          </button>
        </div>
      </div>

      <div
        class="product-gallery__thumbnails"
        :class="{
          'product-gallery__thumbnails--nav': showThumbnailNavigation,
        }"
        role="group"
        :aria-label="thumbnailGroupLabel"
      >
        <button
          v-if="showThumbnailNavigation"
          type="button"
          class="product-gallery__thumbnails-arrow product-gallery__thumbnails-arrow--prev"
          :aria-label="previousThumbnailsLabel"
          :disabled="!canScrollThumbnailsLeft"
          @click="scrollThumbnails('left')"
        >
          <v-icon :icon="mdiChevronLeft" size="22" />
        </button>

        <div
          ref="thumbnailViewport"
          class="product-gallery__thumbnails-viewport"
          @scroll="handleThumbnailScroll"
        >
          <ul
            ref="thumbnailList"
            class="product-gallery__thumbnails-list"
            role="list"
          >
            <li
              v-for="(item, index) in galleryItems"
              :key="item.id"
              class="product-gallery__thumbnail"
            >
              <button
                type="button"
                class="product-gallery__thumbnail-button"
                :class="{
                  'product-gallery__thumbnail-button--active':
                    index === activeMediaIndex,
                }"
                data-testid="product-gallery-thumbnail"
                :aria-label="thumbnailAriaLabel(item, index)"
                :aria-pressed="index === activeMediaIndex"
                @click="setActiveMedia(index)"
                @dblclick="openGallery(index)"
                @keydown.enter.prevent="openGallery(index)"
                @keydown.space.prevent="openGallery(index)"
              >
                <NuxtImg
                  :src="item.thumbnailUrl"
                  :alt="item.alt"
                  sizes="96px"
                  loading="lazy"
                  format="webp"
                  :width="item.thumbnailWidth"
                  :height="item.thumbnailHeight"
                  class="product-gallery__thumbnail-image"
                  @error="handleImageError"
                />
                <span
                  v-if="item.type === 'video'"
                  class="product-gallery__thumbnail-badge"
                  aria-hidden="true"
                >
                  <v-icon :icon="mdiVideoOutline" size="18" />
                </span>
              </button>
            </li>
          </ul>
        </div>

        <button
          v-if="showThumbnailNavigation"
          type="button"
          class="product-gallery__thumbnails-arrow product-gallery__thumbnails-arrow--next"
          :aria-label="nextThumbnailsLabel"
          :disabled="!canScrollThumbnailsRight"
          @click="scrollThumbnails('right')"
        >
          <v-icon :icon="mdiChevronRight" size="22" />
        </button>
      </div>
    </div>
    <div v-else-if="heroFallbackImage" class="product-gallery__fallback">
      <NuxtImg
        :src="heroFallbackImage"
        :alt="title"
        :sizes="HERO_IMAGE_SIZES"
        format="webp"
        :width="960"
        :height="720"
        class="product-hero__fallback"
        @error="handleImageError"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
  type PropType,
} from 'vue'
import { useI18n } from 'vue-i18n'
import {
  mdiPlayCircleOutline,
  mdiArrowExpand,
  mdiChevronLeft,
  mdiVideoOutline,
  mdiChevronRight,
} from '@mdi/js'
import type { ProductDto } from '~~/shared/api-client'
import {
  useProductGallery,
  type ProductGalleryItem,
} from '~/composables/useProductGallery'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  product: {
    type: Object as PropType<ProductDto>,
    required: true,
  },
  title: {
    type: String,
    required: true,
  },
})

const emit = defineEmits<{
  (e: 'open-inline-gallery', index: number): void
}>()

const heroVideoElement = ref<HTMLVideoElement | null>(null)
const thumbnailViewport = ref<HTMLDivElement | null>(null)
const thumbnailList = ref<HTMLUListElement | null>(null)

const showThumbnailNavigation = ref(false)
const canScrollThumbnailsLeft = ref(false)
const canScrollThumbnailsRight = ref(false)

const { t, te } = useI18n()
// `@nuxt/image` syntax (`screen:size`, screens of `nuxt.config.ts`), not the HTML one. Up to 960px the stage is 240px
// high at most, so an image is never wider than about 360px; from 1281px on, the stage is about 580px wide.
const HERO_IMAGE_SIZES = 'xs:360px lg:580px'
const FALLBACK_IMAGE_SRC = '/images/no-image.png'

const { galleryItems, heroFallbackImage } = useProductGallery(
  computed(() => props.product),
  props.title
)

const thumbnailGroupLabel = computed(() =>
  te('product.hero.thumbnails.groupLabel')
    ? t('product.hero.thumbnails.groupLabel')
    : 'Product media thumbnails'
)

const previousThumbnailsLabel = computed(() =>
  te('product.hero.thumbnails.previous')
    ? t('product.hero.thumbnails.previous')
    : 'Scroll thumbnails backward'
)

const nextThumbnailsLabel = computed(() =>
  te('product.hero.thumbnails.next')
    ? t('product.hero.thumbnails.next')
    : 'Scroll thumbnails forward'
)

// Thumbnail helpers
type ThumbnailScrollDirection = 'left' | 'right'
let thumbnailResizeObserver: ResizeObserver | null = null

const updateThumbnailOverflow = () => {
  const viewport = thumbnailViewport.value
  if (!viewport) {
    showThumbnailNavigation.value = false
    canScrollThumbnailsLeft.value = false
    canScrollThumbnailsRight.value = false
    return
  }

  const totalWidth = viewport.scrollWidth
  const visibleWidth = viewport.clientWidth
  const maxScrollLeft = Math.max(totalWidth - visibleWidth, 0)

  showThumbnailNavigation.value = totalWidth - visibleWidth > 1
  canScrollThumbnailsLeft.value = viewport.scrollLeft > 0
  canScrollThumbnailsRight.value = viewport.scrollLeft < maxScrollLeft - 1
}

const handleThumbnailScroll = () => {
  updateThumbnailOverflow()
}

const scrollThumbnails = (direction: ThumbnailScrollDirection) => {
  const viewport = thumbnailViewport.value
  if (!viewport) return

  const scrollAmount = Math.max(viewport.clientWidth * 0.8, 120)
  const delta = direction === 'left' ? -scrollAmount : scrollAmount

  viewport.scrollBy({ left: delta, behavior: 'smooth' })
}

const scrollActiveThumbnailIntoView = () => {
  const viewport = thumbnailViewport.value
  const list = thumbnailList.value
  if (!viewport || !list) return

  const activeItem = list.children[activeMediaIndex.value] as
    HTMLElement | undefined
  if (!activeItem) return

  const itemStart = activeItem.offsetLeft
  const itemEnd = itemStart + activeItem.offsetWidth
  const viewportStart = viewport.scrollLeft
  const viewportEnd = viewportStart + viewport.clientWidth

  if (itemStart < viewportStart) {
    viewport.scrollTo({ left: itemStart, behavior: 'smooth' })
    return
  }

  if (itemEnd > viewportEnd) {
    viewport.scrollTo({
      left: itemEnd - viewport.clientWidth,
      behavior: 'smooth',
    })
  }
}

const observeThumbnailElements = () => {
  if (!import.meta.client) return

  if (!thumbnailResizeObserver) {
    thumbnailResizeObserver = new ResizeObserver(() => {
      updateThumbnailOverflow()
      scrollActiveThumbnailIntoView()
    })
  }

  thumbnailResizeObserver.disconnect()
  const viewport = thumbnailViewport.value
  const list = thumbnailList.value

  if (viewport) thumbnailResizeObserver.observe(viewport)
  if (list) thumbnailResizeObserver.observe(list)

  updateThumbnailOverflow()
}

const handleImageError = (event: string | Event) => {
  if (!import.meta.client || typeof event === 'string') return
  const target = event.target as HTMLImageElement | null
  if (!target || target.dataset.fallbackApplied === 'true') return
  target.dataset.fallbackApplied = 'true'
  target.src = FALLBACK_IMAGE_SRC
  target.srcset = ''
}

// The stage opens on the first product image, even when a video comes first:
// its poster, discovered late, was the LCP element of the product page
// (GOU-3586). The video stays first among the thumbnails.
const initialMediaIndex = computed(() =>
  Math.max(
    galleryItems.value.findIndex(item => item.type === 'image'),
    0
  )
)

const activeMediaIndex = ref(initialMediaIndex.value)

watch(
  galleryItems,
  items => {
    if (!items.length) {
      activeMediaIndex.value = 0
      void nextTick(() => {
        observeThumbnailElements()
        updateThumbnailOverflow()
      })
      return
    }

    if (activeMediaIndex.value >= items.length) {
      activeMediaIndex.value = items.length - 1
    }

    void nextTick(() => {
      observeThumbnailElements()
      scrollActiveThumbnailIntoView()
    })
  },
  { immediate: true }
)

const heroMedia = computed(
  () => galleryItems.value[activeMediaIndex.value] ?? null
)

const heroMediaIsVideo = computed(
  () => heroMedia.value?.type === 'video' && Boolean(heroMedia.value.videoUrl)
)

const stageAriaLabel = computed(() => {
  const media = heroMedia.value
  if (!media) return t('product.hero.openGalleryFallback')

  const label = media.caption || media.alt || props.title
  return media.type === 'video'
    ? t('product.hero.openGalleryVideo', { label })
    : t('product.hero.openGalleryImage', { label })
})

const thumbnailAriaLabel = (item: ProductGalleryItem, index: number) => {
  const label = item.caption || item.alt || props.title
  const typeKey = item.type === 'video' ? 'video' : 'image'

  return t('product.hero.thumbnailLabel', {
    type: t(`product.hero.mediaType.${typeKey}`),
    index: index + 1,
    total: galleryItems.value.length,
    label,
  })
}

const setActiveMedia = (index: number) => {
  if (index >= 0 && index < galleryItems.value.length) {
    activeMediaIndex.value = index
    void nextTick(() => {
      scrollActiveThumbnailIntoView()
      updateThumbnailOverflow()
    })
  }
}

// Logic for opening gallery
const openGallery = (index: number) => {
  if (!galleryItems.value.length) return
  emit('open-inline-gallery', index)
}

const pauseHeroVideo = () => {
  const element = heroVideoElement.value
  if (element) {
    element.pause()
    element.currentTime = 0
  }
}

const playHeroVideo = () => {
  const element = heroVideoElement.value
  if (!element) return
  void element.play()
}

const galleryButtonLabel = computed(() =>
  te('product.hero.openGalleryCta')
    ? t('product.hero.openGalleryCta')
    : 'Open gallery'
)

const openGalleryFromVideo = (index: number) => {
  pauseHeroVideo()
  openGallery(index)
}

onMounted(async () => {
  await nextTick()
  observeThumbnailElements()
  scrollActiveThumbnailIntoView()
})

watch([thumbnailViewport, thumbnailList], () => {
  observeThumbnailElements()
})

watch(activeMediaIndex, () => {
  void nextTick(() => {
    scrollActiveThumbnailIntoView()
    updateThumbnailOverflow()
  })
})

onBeforeUnmount(() => {
  thumbnailResizeObserver?.disconnect()
  thumbnailResizeObserver = null
  pauseHeroVideo()
})

// Expose active methods just in case parent needs them
defineExpose({
  setActiveMedia,
})
</script>

<style scoped>
.product-gallery-wrapper {
  position: relative;
  background: #ffffff;
  display: flex;
  width: 100%;
  padding: 1rem;
  min-width: 0;
  overflow: visible;
  border-radius: 24px;
  flex-direction: column; /* Ensure vertical stacking if needed */
}

.product-gallery {
  display: flex;
  flex-direction: column;
  position: relative;
  width: 100%;
  height: 100%;
  flex: 1 1 auto;
}

.product-gallery__stage {
  position: relative;
  border-radius: 20px;
  overflow: hidden;
  width: 100%;
  max-width: 100%;
  background: rgba(var(--v-theme-legacy-slate), 0.04);
  flex: 1 1 auto;
  aspect-ratio: 4 / 3;
  min-height: 0;
  max-height: min(60vh, 500px);
  margin-bottom: 2rem; /* Add spacing below image for thumbnails */
}

.product-gallery__stage--video {
  background: transparent;
}

.product-gallery__stage-trigger {
  border: none;
  background: transparent;
  padding: 0;
  width: 100%;
  height: 100%;
  cursor: zoom-in;
  display: block;
  position: relative;
}

.product-gallery__stage-video {
  position: relative;
  width: 100%;
  height: 100%;
  border-radius: inherit;
  overflow: hidden;
  background: #000;
}

.product-gallery__video {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  background: #000;
}

.product-gallery__video-badge {
  position: absolute;
  top: 16px;
  left: 16px;
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  padding: 0.35rem 0.75rem;
  border-radius: 999px;
  background: rgba(var(--v-theme-legacy-slate), 0.7);
  color: rgb(var(--v-theme-text-on-inverse));
  font-size: 0.9rem;
  font-weight: 600;
  border: none;
  cursor: pointer;
}

.product-gallery__video-badge:focus-visible {
  outline: 2px solid rgba(var(--v-theme-accent-primary-highlight), 0.6);
  outline-offset: 3px;
}

.product-gallery__video-gallery-btn {
  position: absolute;
  right: 16px;
  bottom: 16px; /* Moved back to bottom right since thumbnails are no longer overlaying */
  top: auto;
  border: none;
  border-radius: 999px;
  background: rgba(var(--v-theme-legacy-slate), 0.85);
  color: rgb(var(--v-theme-text-on-inverse));
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  padding: 0.5rem 1rem;
  cursor: pointer;
  box-shadow: var(
    --shadow-2,
    0 8px 20px rgba(var(--v-theme-legacy-slate), 0.35)
  );
  transition:
    background-color 0.2s ease,
    transform 0.2s ease;
  z-index: 10;
}

.product-gallery__video-gallery-btn:hover,
.product-gallery__video-gallery-btn:focus-visible {
  background: rgba(var(--v-theme-legacy-slate), 0.95);
  transform: translateY(-1px);
}

.product-gallery__video-gallery-btn:focus-visible {
  outline: 2px solid rgba(var(--v-theme-accent-primary-highlight), 0.6);
  outline-offset: 3px;
}

.product-gallery__stage-media,
.product-hero__fallback {
  width: 100%;
  max-width: 100%;
  height: 100%;
  object-fit: contain;
  background: white;
  display: block;
}

.product-gallery__stage-media {
  object-fit: contain;
  padding: 2rem;
}

.product-gallery__stage-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: transparent;
  pointer-events: none;
}

.product-gallery__stage--video .product-gallery__stage-overlay {
  background: linear-gradient(
    0deg,
    rgba(var(--v-theme-legacy-slate), 0.75),
    rgba(var(--v-theme-legacy-slate), 0.25)
  );
}

.product-gallery__stage-overlay--inline {
  background: transparent;
}

.product-gallery__stage-icon {
  color: rgba(var(--v-theme-text-on-inverse), 0.9);
  filter: drop-shadow(0 4px 12px rgba(0, 0, 0, 0.5));
}

.product-gallery__thumbnails {
  display: flex;
  align-items: center;
  gap: 1rem; /* More space for footer style */
  width: 100%;
  justify-content: center; /* Center initially, or space-between if navigation needed */
  margin-top: 0;
  min-width: 0;

  /* Footer layout specific - reset position */
  position: relative;
  bottom: auto;
  left: auto;
  transform: none;
  z-index: auto;
  background: transparent;
  backdrop-filter: none;
  padding: 4px 0; /* Minimal vertical padding */
  border-radius: 0;
  box-shadow: none;
}

.product-gallery__thumbnails--nav {
  padding-inline: 0; /* Align with edges */
  justify-content: space-between;
}

.product-gallery__thumbnails-viewport {
  flex: 1 1 auto; /* Take available width */
  overflow: hidden;
  scroll-behavior: smooth;
  min-width: 0;
  /* Hide scrollbar */
  scrollbar-width: none;
  margin: 0 0.5rem; /* Space from arrows */
}
.product-gallery__thumbnails-viewport::-webkit-scrollbar {
  display: none;
}

.product-gallery__thumbnails-list {
  list-style: none;
  display: flex;
  gap: 0.75rem; /* Standard gap */
  padding: 0;
  margin: 0;
  justify-content: center; /* Center thumbnails if they fit */
}
/* If thumbnails overflow, justification handles itself via scroll, but flex alignment helps */

.product-gallery__thumbnail {
  flex: 0 0 auto;
}

.product-gallery__thumbnails-arrow {
  border: none;
  background: rgba(var(--v-theme-surface-default), 1);
  color: rgb(var(--v-theme-text-primary));
  width: 40px; /* Standard accessible size */
  height: 40px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition:
    background-color 0.2s ease,
    color 0.2s ease,
    box-shadow 0.2s ease,
    opacity 0.2s ease;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08); /* Subtle float effect */
}

.product-gallery__thumbnails-arrow:hover:not(:disabled) {
  background: rgba(var(--v-theme-surface-default), 1);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.12);
  transform: translateY(-1px);
}

.product-gallery__thumbnails-arrow:disabled {
  opacity: 0.4;
  cursor: default;
  box-shadow: none;
  transform: none;
}

.product-gallery__thumbnail-button {
  position: relative;
  display: inline-flex;
  border: none;
  padding: 0;
  border-radius: 12px;
  overflow: hidden;
  cursor: pointer;
  background: transparent;
  transition:
    box-shadow 0.2s ease,
    transform 0.2s ease,
    opacity 0.2s ease;
  opacity: 0.7;
}

.product-gallery__thumbnail-button:hover {
  transform: translateY(-2px);
  opacity: 1;
}

.product-gallery__thumbnail-button:focus-visible {
  outline: 2px solid rgba(var(--v-theme-accent-primary-highlight), 0.6);
  outline-offset: 2px;
}

.product-gallery__thumbnail-button--active {
  box-shadow: 0 0 0 2px rgba(var(--v-theme-accent-primary-highlight), 1);
  opacity: 1;
}

.product-gallery__thumbnail-image {
  width: 64px; /* Larger footer thumbs */
  height: 64px;
  object-fit: cover;
  display: block;
}

.product-gallery__thumbnail-badge {
  position: absolute;
  top: 4px;
  right: 4px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  padding: 0.15rem;
  background: rgba(var(--v-theme-legacy-slate), 0.75);
  color: rgb(var(--v-theme-text-on-inverse));
  transform: scale(0.9);
}

/* DA v1: the dark veils of the gallery take surface.inverse, under text.on-inverse. */
.v-theme--nudger-v1 .product-gallery__video-badge,
.v-theme--dark-v1 .product-gallery__video-badge {
  background: rgba(var(--v-theme-surface-inverse), 0.7);
}

.v-theme--nudger-v1 .product-gallery__video-gallery-btn,
.v-theme--dark-v1 .product-gallery__video-gallery-btn {
  background: rgba(var(--v-theme-surface-inverse), 0.85);
}

.v-theme--nudger-v1 .product-gallery__video-gallery-btn:hover,
.v-theme--dark-v1 .product-gallery__video-gallery-btn:hover,
.v-theme--nudger-v1 .product-gallery__video-gallery-btn:focus-visible,
.v-theme--dark-v1 .product-gallery__video-gallery-btn:focus-visible {
  background: rgba(var(--v-theme-surface-inverse), 0.95);
}

.v-theme--nudger-v1
  .product-gallery__stage--video
  .product-gallery__stage-overlay,
.v-theme--dark-v1
  .product-gallery__stage--video
  .product-gallery__stage-overlay {
  background: linear-gradient(
    0deg,
    rgba(var(--v-theme-surface-inverse), 0.75),
    rgba(var(--v-theme-surface-inverse), 0.25)
  );
}

.v-theme--nudger-v1 .product-gallery__thumbnail-badge,
.v-theme--dark-v1 .product-gallery__thumbnail-badge {
  background: rgba(var(--v-theme-surface-inverse), 0.75);
}

/* Lightbox styles are removed as it is now inline */
.product-gallery__sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  border: 0;
}

.product-gallery__fallback {
  border-radius: 20px;
  overflow: hidden;
  aspect-ratio: 4 / 3;
  background: #fff;
  padding: 2rem;
}

@media (max-width: 768px) {
  .product-gallery__stage {
    aspect-ratio: 4 / 3;
    max-height: none;
    min-height: 0;
    height: auto;
  }

  .product-gallery__stage-media {
    width: 100%;
    height: 100%;
    max-height: 60vh;
    object-fit: contain;
    padding: 0.5rem;
  }

  .product-gallery-wrapper {
    padding: 0.75rem;
  }

  .product-gallery__video-gallery-btn {
    right: 16px;
    bottom: 16px;
  }

  .product-gallery__thumbnails {
    padding: 0;
    gap: 0.5rem;
  }

  .product-gallery__thumbnail-image {
    width: 56px;
    height: 56px;
  }
}

@media (max-width: 1280px) {
  .product-gallery-wrapper {
    min-height: clamp(214px, 27vw, 240px);
  }

  .product-gallery__stage {
    min-height: clamp(150px, 20vw, 214px);
    max-height: clamp(174px, 23vw, 227px);
  }
}

@media (max-width: 960px) {
  .product-gallery-wrapper {
    min-height: 180px;
  }

  .product-gallery__stage {
    min-height: 140px;
    max-height: 180px;
  }

  .product-gallery__thumbnails {
    gap: 0.5rem;
  }

  .product-gallery__thumbnail-image {
    width: 48px;
    height: 48px;
  }

  /* Compact mobile fold gallery (owner-approved bold reorder): the
   * carousel is now mid-page, not the first thing users see, so it drops
   * the thumbnail row and caps at ~240px instead of competing for the
   * fold with price/CTA content above it. */
  .product-gallery__stage {
    max-height: 240px;
    margin-bottom: 0;
  }

  .product-gallery__thumbnails {
    display: none;
  }
}
</style>

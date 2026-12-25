<template>
  <div
    ref="pageRef"
    class="compare-page"
    :class="{ 'compare-page--v2': headerV2 }"
  >
    <PageHeader
      :title="heroTitle"
      :eyebrow="t('compare.hero.eyebrow')"
      layout="single-column"
      container="lg"
      background="image"
      :meta="heroMeta"
      :meta-link="heroMetaLink"
      :class="{ 'mb-8': !headerV2 }"
    >
      <template v-if="!headerV2" #subtitle>
        <p class="page-header__subtitle">{{ heroSubtitle }}</p>
      </template>

      <template v-if="heroBackLink && !headerV2" #actions>
        <v-btn
          :to="heroBackLink"
          variant="text"
          prepend-icon="mdi-arrow-left"
          class="mb-4 compare-page__hero-back"
        >
          {{ heroBackLabel }}
        </v-btn>
      </template>
    </PageHeader>

    <v-alert
      v-if="loadError"
      type="error"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
      :tabindex="headerV2 ? -1 : undefined"
    >
      {{ loadError }}
    </v-alert>

    <v-alert
      v-else-if="invalidReason"
      type="warning"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
      :tabindex="headerV2 ? -1 : undefined"
    >
      {{ invalidReason }}
    </v-alert>

    <v-alert
      v-else-if="hasMixedVerticals && !showSkeleton"
      type="warning"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
    >
      {{ t('compare.alerts.verticalMismatch') }}
    </v-alert>

    <v-container v-if="showSkeleton" fluid>
      <CompareProductsHeader loading />
    </v-container>

    <v-progress-linear
      v-else-if="loading"
      indeterminate
      color="primary"
      class="mb-10"
      :aria-label="t('compare.states.loading')"
    />

    <div v-else-if="!products.length" class="compare-page__empty">
      <v-icon
        icon="mdi-compare-horizontal"
        size="64"
        class="compare-page__empty-icon"
      />
      <h2 class="compare-page__empty-title">{{ t('compare.empty.title') }}</h2>
      <p class="compare-page__empty-text">
        {{ emptyDescription }}
      </p>
    </div>

    <v-container
      v-else-if="canDisplayComparison"
      fluid
      class="compare-page__content"
      :style="headerV2 ? { '--compare-columns': productCount } : undefined"
    >
      <CompareProductsHeader
        v-if="headerV2"
        :entries="products"
        :criteria-sets-differ="criteriaSetsDiffer"
        :mixed-verticals="hasMixedVerticals"
        :criteria-label="criteriaCountLabel"
        :updated-label="provenanceUpdatedLabel"
        @remove="handleRemove"
      />
      <section v-else class="compare-section">
        <h2 class="compare-section__title">
          {{ explicitComparisonTitle }}
        </h2>
        <div class="compare-grid" role="table">
          <div class="compare-grid__media" role="row" aria-hidden="true">
            <div
              class="compare-grid__feature compare-grid__feature--media"
              role="presentation"
            >
              <span class="sr-only">{{ t('compare.a11y.featureColumn') }}</span>
            </div>
            <div class="compare-grid__products" role="presentation">
              <div
                v-for="product in products"
                :key="`media-${product.gtin}`"
                class="compare-grid__product-media"
              >
                <NuxtLink
                  v-if="productLink(product)"
                  :to="productLink(product)"
                  class="compare-grid__product-link"
                  :aria-label="
                    t('compare.a11y.viewProduct', { name: product.title })
                  "
                >
                  <NuxtImg
                    v-if="product.coverImage"
                    :src="product.coverImage"
                    :alt="product.title"
                    width="180"
                    height="180"
                    format="webp"
                    class="compare-grid__product-image"
                  />
                  <div
                    v-else
                    class="compare-grid__product-placeholder"
                    aria-hidden="true"
                  >
                    {{ productInitials(product.title) }}
                  </div>
                </NuxtLink>
                <template v-else>
                  <NuxtImg
                    v-if="product.coverImage"
                    :src="product.coverImage"
                    :alt="product.title"
                    width="180"
                    height="180"
                    format="webp"
                    class="compare-grid__product-image"
                  />
                  <div
                    v-else
                    class="compare-grid__product-placeholder"
                    aria-hidden="true"
                  >
                    {{ productInitials(product.title) }}
                  </div>
                </template>
              </div>
            </div>
          </div>
          <v-alert
            v-if="criteriaSetsDiffer"
            type="warning"
            variant="tonal"
            density="compact"
            class="compare-grid__criteria-warning"
            role="status"
          >
            {{ t('components.impactScore.v2.differentCriteria') }}
          </v-alert>
          <div class="compare-grid__header" role="row">
            <div
              class="compare-grid__feature compare-grid__feature--header"
              role="columnheader"
            >
              <span class="sr-only">{{ t('compare.a11y.featureColumn') }}</span>
            </div>
            <div class="compare-grid__products" role="rowgroup">
              <article
                v-for="product in products"
                :key="product.gtin"
                class="compare-grid__product"
                role="columnheader"
              >
                <ImpactScoreNote
                  size="card"
                  class="compare-grid__product-impact"
                  v-bind="resolveImpactScoreNote(product.product)"
                />
                <p
                  v-if="criteriaCountLabel(product)"
                  class="compare-grid__product-criteria"
                >
                  {{ criteriaCountLabel(product) }}
                </p>
                <NuxtLink
                  v-if="productLink(product)"
                  :to="productLink(product)"
                  class="compare-grid__product-model compare-grid__product-model--link"
                  :aria-label="
                    t('compare.a11y.viewProduct', { name: product.title })
                  "
                >
                  {{ productModelLabel(product) }}
                </NuxtLink>
                <p v-else class="compare-grid__product-model">
                  {{ productModelLabel(product) }}
                </p>
                <p class="compare-grid__product-brand">
                  {{ product.brand ?? '—' }}
                </p>
                <div
                  v-if="product.country"
                  class="compare-grid__product-country"
                >
                  <v-tooltip :text="product.country.name" location="bottom">
                    <template #activator="{ props: tooltipProps }">
                      <span
                        class="compare-grid__product-country-flag"
                        v-bind="tooltipProps"
                      >
                        <NuxtImg
                          v-if="product.country.flag"
                          :src="product.country.flag"
                          :alt="product.country.name"
                          width="24"
                          height="16"
                          class="compare-grid__flag"
                        />
                        <span class="compare-grid__country-label">{{
                          product.country.name
                        }}</span>
                      </span>
                    </template>
                  </v-tooltip>
                </div>
                <v-btn
                  variant="text"
                  size="small"
                  color="state-error-text"
                  class="compare-grid__product-remove"
                  :aria-label="
                    t('compare.actions.remove', { name: product.title })
                  "
                  @click="handleRemove(product.gtin)"
                >
                  {{ t('compare.actions.removeShort') }}
                </v-btn>
                <dl class="compare-grid__product-provenance">
                  <dt>{{ t('compare.provenance.sourceLabel') }}</dt>
                  <dd>{{ provenanceSourceLabel(product) }}</dd>
                  <template v-if="provenanceUpdatedLabel(product)">
                    <dt>{{ t('compare.provenance.updatedLabel') }}</dt>
                    <dd>{{ provenanceUpdatedLabel(product) }}</dd>
                  </template>
                </dl>
              </article>
            </div>
          </div>
        </div>
      </section>

      <section class="compare-section">
        <h2 class="compare-section__title">
          {{ t('compare.sections.pricing') }}
        </h2>
        <div class="compare-grid compare-grid--compact" role="table">
          <div
            v-for="row in priceRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span v-if="headerV2" class="sr-only">
                  {{ productName(product) }},
                </span>
                <div v-else-if="product" class="compare-grid__value-mobile">
                  <ClientOnly>
                    <NuxtLink
                      v-if="productLink(product)"
                      :to="productLink(product)"
                      class="compare-grid__value-mobile-media compare-grid__value-mobile-media--link"
                      :aria-label="
                        t('compare.a11y.viewProduct', { name: product.title })
                      "
                    >
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </NuxtLink>
                    <div v-else class="compare-grid__value-mobile-media">
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </div>
                  </ClientOnly>
                  <div class="compare-grid__value-mobile-details">
                    <p class="compare-grid__value-mobile-brand">
                      {{ product.brand ?? '—' }}
                    </p>
                    <p class="compare-grid__value-mobile-model">
                      {{ productModelLabel(product) }}
                    </p>
                  </div>
                </div>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section class="compare-section">
        <h2 class="compare-section__title">
          {{ t('compare.sections.ecological') }}
        </h2>
        <div class="compare-grid compare-grid--compact" role="table">
          <div
            v-for="row in ecologicalScoreRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span v-if="headerV2" class="sr-only">
                  {{ productName(product) }},
                </span>
                <div v-else-if="product" class="compare-grid__value-mobile">
                  <ClientOnly>
                    <NuxtLink
                      v-if="productLink(product)"
                      :to="productLink(product)"
                      class="compare-grid__value-mobile-media compare-grid__value-mobile-media--link"
                      :aria-label="
                        t('compare.a11y.viewProduct', { name: product.title })
                      "
                    >
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </NuxtLink>
                    <div v-else class="compare-grid__value-mobile-media">
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </div>
                  </ClientOnly>
                  <div class="compare-grid__value-mobile-details">
                    <p class="compare-grid__value-mobile-brand">
                      {{ product.brand ?? '—' }}
                    </p>
                    <p class="compare-grid__value-mobile-model">
                      {{ productModelLabel(product) }}
                    </p>
                  </div>
                </div>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div
            v-for="row in ecologicalAttributeRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span v-if="headerV2" class="sr-only">
                  {{ productName(product) }},
                </span>
                <div v-else-if="product" class="compare-grid__value-mobile">
                  <ClientOnly>
                    <NuxtLink
                      v-if="productLink(product)"
                      :to="productLink(product)"
                      class="compare-grid__value-mobile-media compare-grid__value-mobile-media--link"
                      :aria-label="
                        t('compare.a11y.viewProduct', { name: product.title })
                      "
                    >
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </NuxtLink>
                    <div v-else class="compare-grid__value-mobile-media">
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </div>
                  </ClientOnly>
                  <div class="compare-grid__value-mobile-details">
                    <p class="compare-grid__value-mobile-brand">
                      {{ product.brand ?? '—' }}
                    </p>
                    <p class="compare-grid__value-mobile-model">
                      {{ productModelLabel(product) }}
                    </p>
                  </div>
                </div>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section class="compare-section">
        <h2 class="compare-section__title">
          {{ t('compare.sections.technical') }}
        </h2>
        <div class="compare-grid compare-grid--compact" role="table">
          <div
            v-for="row in popularAttributeRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span v-if="headerV2" class="sr-only">
                  {{ productName(product) }},
                </span>
                <div v-else-if="product" class="compare-grid__value-mobile">
                  <ClientOnly>
                    <NuxtLink
                      v-if="productLink(product)"
                      :to="productLink(product)"
                      class="compare-grid__value-mobile-media compare-grid__value-mobile-media--link"
                      :aria-label="
                        t('compare.a11y.viewProduct', { name: product.title })
                      "
                    >
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </NuxtLink>
                    <div v-else class="compare-grid__value-mobile-media">
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </div>
                  </ClientOnly>
                  <div class="compare-grid__value-mobile-details">
                    <p class="compare-grid__value-mobile-brand">
                      {{ product.brand ?? '—' }}
                    </p>
                    <p class="compare-grid__value-mobile-model">
                      {{ productModelLabel(product) }}
                    </p>
                  </div>
                </div>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div
            v-for="row in indexedAttributeRows"
            :key="row.key"
            class="compare-grid__row"
            role="row"
          >
            <div class="compare-grid__feature" role="rowheader">
              <v-icon
                :icon="row.icon"
                size="20"
                class="compare-grid__feature-icon"
              />
              <span class="compare-grid__feature-label">{{ row.label }}</span>
            </div>
            <div class="compare-grid__values" role="cell">
              <div
                v-for="(product, index) in products"
                :key="`${row.key}-${product.gtin}`"
                :class="[
                  'compare-grid__value',
                  {
                    'compare-grid__value--highlight': row.highlight.has(index),
                  },
                ]"
              >
                <span v-if="headerV2" class="sr-only">
                  {{ productName(product) }},
                </span>
                <div v-else-if="product" class="compare-grid__value-mobile">
                  <ClientOnly>
                    <NuxtLink
                      v-if="productLink(product)"
                      :to="productLink(product)"
                      class="compare-grid__value-mobile-media compare-grid__value-mobile-media--link"
                      :aria-label="
                        t('compare.a11y.viewProduct', { name: product.title })
                      "
                    >
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </NuxtLink>
                    <div v-else class="compare-grid__value-mobile-media">
                      <NuxtImg
                        v-if="product.coverImage"
                        :src="product.coverImage"
                        :alt="product.title"
                        width="88"
                        height="88"
                        format="webp"
                        class="compare-grid__value-mobile-image"
                      />
                      <div
                        v-else
                        class="compare-grid__value-mobile-placeholder"
                        aria-hidden="true"
                      >
                        {{ productInitials(product.title) }}
                      </div>
                    </div>
                  </ClientOnly>
                  <div class="compare-grid__value-mobile-details">
                    <p class="compare-grid__value-mobile-brand">
                      {{ product.brand ?? '—' }}
                    </p>
                    <p class="compare-grid__value-mobile-model">
                      {{ productModelLabel(product) }}
                    </p>
                  </div>
                </div>

                <div class="compare-grid__value-content">
                  <span v-if="row.highlight.has(index)" class="sr-only">{{
                    t('compare.a11y.bestValue')
                  }}</span>
                  <div class="compare-grid__value-inner">
                    <v-icon
                      v-if="row.highlight.has(index)"
                      :icon="highlightIcon"
                      class="compare-grid__value-badge"
                      size="20"
                      aria-hidden="true"
                    />
                    <!-- eslint-disable vue/no-v-html -->
                    <p
                      v-if="hasMeaningfulCellValue(row.values[index])"
                      class="compare-grid__value-text"
                      v-html="row.values[index]"
                    />
                    <!-- eslint-enable vue/no-v-html -->
                    <p v-else class="compare-grid__value-text">
                      {{ t('compare.textual.empty') }}
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div
            v-for="group in classifiedAttributeGroups"
            :key="group.name"
            class="compare-grid__group"
          >
            <h3 class="compare-grid__group-title">{{ group.name }}</h3>
            <div
              v-for="row in group.rows"
              :key="row.key"
              class="compare-grid__row"
              role="row"
            >
              <div class="compare-grid__feature" role="rowheader">
                <v-icon
                  :icon="row.icon"
                  size="20"
                  class="compare-grid__feature-icon"
                />
                <span class="compare-grid__feature-label">{{ row.label }}</span>
              </div>
              <div class="compare-grid__values" role="cell">
                <div
                  v-for="(product, index) in products"
                  :key="`${row.key}-${product.gtin}`"
                  :class="[
                    'compare-grid__value',
                    {
                      'compare-grid__value--highlight':
                        row.highlight.has(index),
                    },
                  ]"
                >
                  <span v-if="headerV2" class="sr-only">
                    {{ productName(product) }},
                  </span>
                  <div v-else-if="product" class="compare-grid__value-mobile">
                    <ClientOnly>
                      <NuxtLink
                        v-if="productLink(product)"
                        :to="productLink(product)"
                        class="compare-grid__value-mobile-media compare-grid__value-mobile-media--link"
                        :aria-label="
                          t('compare.a11y.viewProduct', { name: product.title })
                        "
                      >
                        <NuxtImg
                          v-if="product.coverImage"
                          :src="product.coverImage"
                          :alt="product.title"
                          width="88"
                          height="88"
                          format="webp"
                          class="compare-grid__value-mobile-image"
                        />
                        <div
                          v-else
                          class="compare-grid__value-mobile-placeholder"
                          aria-hidden="true"
                        >
                          {{ productInitials(product.title) }}
                        </div>
                      </NuxtLink>
                      <div v-else class="compare-grid__value-mobile-media">
                        <NuxtImg
                          v-if="product.coverImage"
                          :src="product.coverImage"
                          :alt="product.title"
                          width="88"
                          height="88"
                          format="webp"
                          class="compare-grid__value-mobile-image"
                        />
                        <div
                          v-else
                          class="compare-grid__value-mobile-placeholder"
                          aria-hidden="true"
                        >
                          {{ productInitials(product.title) }}
                        </div>
                      </div>
                    </ClientOnly>
                    <div class="compare-grid__value-mobile-details">
                      <p class="compare-grid__value-mobile-brand">
                        {{ product.brand ?? '—' }}
                      </p>
                      <p class="compare-grid__value-mobile-model">
                        {{ productModelLabel(product) }}
                      </p>
                    </div>
                  </div>

                  <div class="compare-grid__value-content">
                    <span v-if="row.highlight.has(index)" class="sr-only">{{
                      t('compare.a11y.bestValue')
                    }}</span>
                    <div class="compare-grid__value-inner">
                      <v-icon
                        v-if="row.highlight.has(index)"
                        :icon="highlightIcon"
                        class="compare-grid__value-badge"
                        size="20"
                        aria-hidden="true"
                      />
                      <!-- eslint-disable vue/no-v-html -->
                      <p
                        v-if="hasMeaningfulCellValue(row.values[index])"
                        class="compare-grid__value-text"
                        v-html="row.values[index]"
                      />
                      <!-- eslint-enable vue/no-v-html -->
                      <p v-else class="compare-grid__value-text">
                        {{ t('compare.textual.empty') }}
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import CompareProductsHeader from '~/components/compare/CompareProductsHeader.vue'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { formatAttributeText } from '~/utils/_number-formatting'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import {
  haveDifferentCriteriaSets,
  isImpactScoreNotRated,
  resolveCriteriaCount,
  resolveImpactScoreV2,
} from '~/utils/_impact-score-v2'
import {
  createCompareService,
  type CompareProductEntry,
} from '~/services/compare/CompareService'
import { useProductCompareStore } from '~/stores/useProductCompareStore'
import {
  productInitials,
  productModelLabel,
  productName,
  resolveBestColumns,
  resolveBetterDirection,
  resolveFilledCriteria,
} from '~/utils/_compare-product'
import { buildCompareHash, parseCompareHash } from '~/utils/_compare-url'
import {
  formatBestPrice,
  formatOfferPrice,
  formatOffersCount,
} from '~/utils/_product-pricing'
import {
  formatAttributeValue,
  resolveAttributeRawValueByKey,
  resolveAttributeValueLabelByKey,
  type ResolvedProductAttribute,
} from '~/utils/_product-attributes'
import { nameInSentence } from '~/utils/_name-in-sentence'
import { resolveScoreNumericValue } from '~/utils/score-values'
import { usePluralizedTranslation } from '~/composables/usePluralizedTranslation'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import { isRefurbished } from '~~/shared/utils/offer-condition'
import type {
  AttributeConfigDto,
  ProductDto,
  ProductScoreDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'

interface AttributeRow {
  key: string
  icon: string
  label: string
  values: Array<string | null>
  highlight: Set<number>
  availability: boolean[]
}

interface ClassifiedGroup {
  name: string
  rows: AttributeRow[]
}

const service = createCompareService()
const compareStore = useProductCompareStore()

const { t, locale, n } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const router = useRouter()
const route = useRoute()
// const heroId = useId()

// Path only: the compared GTINs live in the query and must not mint one
// canonical per comparison.
const canonicalUrl = useCanonicalUrl(() =>
  resolveLocalizedRoutePath('compare', locale.value)
)

useHead(() => ({
  link: canonicalUrl.value
    ? [
        {
          rel: 'canonical',
          href: canonicalUrl.value,
        },
      ]
    : [],
}))

useSeoMeta({
  ogUrl: () => canonicalUrl.value || undefined,
})

definePageMeta({
  name: 'compare',
  ssr: false,
})

// DA phase 4, lot 6: products header (6a, GOU-4977), columns of the table on a phone (6b, GOU-4981).
const headerV2 = Boolean(useRuntimeConfig().public.compareHeaderV2Enabled)

// v2: the server and the hydration render the skeleton, the hash is only read once mounted.
const loading = ref(headerV2)
const showSkeleton = computed(() => headerV2 && loading.value)
const loadError = ref<string | null>(null)
const products = ref<CompareProductEntry[]>([])
// Configuration of each category compared, the one of the first product first.
const verticalConfigs = ref<VerticalConfigFullDto[]>([])
const verticalConfig = computed(() => verticalConfigs.value[0] ?? null)
const requestedGtins = ref<string[]>([])
const unresolvedProductsCount = ref(0)

const comparePath = computed(() =>
  resolveLocalizedRoutePath('compare', locale.value)
)

const productCount = computed(() => products.value.length)

const canDisplayComparison = computed(() => productCount.value >= 2)

const missingProductsCount = computed(() => {
  const missing = unresolvedProductsCount.value
  return missing > 0 ? missing : 0
})

const invalidReason = computed(() => {
  if (!requestedGtins.value.length || loading.value || loadError.value) {
    return null
  }

  if (missingProductsCount.value > 0) {
    return t(
      'compare.errors.incomplete',
      { count: missingProductsCount.value },
      missingProductsCount.value
    )
  }

  if (!canDisplayComparison.value) {
    return t('compare.errors.invalidNotEnoughProducts')
  }

  return null
})

const emptyDescription = computed(() => {
  if (!requestedGtins.value.length) {
    return t('compare.empty.description')
  }

  if (invalidReason.value) {
    return invalidReason.value
  }

  return t('compare.empty.description')
})

const explicitComparisonTitle = computed(() =>
  t('compare.sections.explicitTitle', { count: productCount.value })
)

const compareSummary = computed(() => {
  if (!productCount.value) {
    return ''
  }

  return translatePlural(
    'category.products.compare.itemsCount',
    productCount.value,
    {
      count: productCount.value,
    }
  )
})

const rawVerticalTitle = computed(
  () => verticalConfig.value?.verticalHomeTitle?.trim() ?? ''
)

const normalizedVerticalTitle = computed(() =>
  nameInSentence(rawVerticalTitle.value, locale.value)
)

// v2: the category goes from the title to the meta, as a link to its page. The meta line is kept while the products
// load.
const heroCategory = computed(() =>
  headerV2 && !loading.value && productCount.value && !hasMixedVerticals.value
    ? rawVerticalTitle.value
    : ''
)

const heroMetaLink = computed(() =>
  heroCategory.value && heroBackLink.value
    ? { label: heroCategory.value, to: heroBackLink.value }
    : undefined
)

const heroMeta = computed(() => {
  if (!headerV2) {
    return productCount.value ? compareSummary.value : undefined
  }

  if (loading.value || !productCount.value) {
    return '\u00A0'
  }

  return [heroMetaLink.value ? '' : heroCategory.value, compareSummary.value]
    .filter(Boolean)
    .join(' · ')
})

const heroTitle = computed(() => {
  if (headerV2) {
    return t('compare.title')
  }

  if (normalizedVerticalTitle.value) {
    return t('compare.hero.title', {
      verticalTitle: normalizedVerticalTitle.value,
    })
  }

  return t('compare.title')
})

const heroSubtitle = computed(() => {
  if (normalizedVerticalTitle.value) {
    return t('compare.hero.subtitle', {
      verticalTitle: normalizedVerticalTitle.value,
    })
  }

  return t('compare.subtitle')
})

const heroBackLink = computed(() => {
  const raw = verticalConfig.value?.verticalHomeUrl?.trim()
  if (!raw) {
    return null
  }

  if (/^https?:\/\//iu.test(raw)) {
    return raw
  }

  return raw.startsWith('/') ? raw : `/${raw}`
})

const heroBackLabel = computed(() => {
  if (normalizedVerticalTitle.value) {
    return t('compare.hero.backToCategory', {
      verticalTitle: normalizedVerticalTitle.value,
    })
  }

  return t('compare.hero.backFallback')
})

const highlightIcon = 'mdi-crown'

const hasMixedVerticals = computed(() =>
  service.hasMixedVerticals(products.value)
)

const productEntries = computed(() => products.value)

// V1 products have no V2 status: every helper below then returns nothing.
const impactStatusOf = (entry: { product: ProductDto }) =>
  resolveImpactScoreV2(entry.product.scores)

const isNotRated = (entry: { product: ProductDto }) =>
  isImpactScoreNotRated(impactStatusOf(entry))

const criteriaCountLabel = (
  entry: { product: ProductDto },
  short = false
): string | null => {
  // A not rated product already states its counter in its reason.
  if (isNotRated(entry)) return null
  const counts = resolveCriteriaCount(impactStatusOf(entry))
  return counts
    ? t(
        short
          ? 'compare.header.criteriaShort'
          : 'components.impactScore.v2.criteria',
        { count: counts.count, total: counts.total },
        counts.count
      )
    : null
}

const criteriaSetsDiffer = computed(() => {
  const rated = productEntries.value.filter(entry => !isNotRated(entry))
  // The matrix is the one of the first product: with several categories, only the counts are compared.
  const weights =
    headerV2 && !hasMixedVerticals.value
      ? verticalConfig.value?.impactScoreConfig?.criteriasPonderation
      : null
  return haveDifferentCriteriaSets(
    rated.map(impactStatusOf),
    rated.map(entry => resolveFilledCriteria(entry.product.scores, weights))
  )
})

const attributeConfigs = computed(
  () => verticalConfig.value?.attributesConfig?.configs ?? []
)

// Label, unit and icon of the attributes of every category compared; the first category wins on a shared key.
const attributeConfigMap = computed(() => {
  const configs = verticalConfigs.value.flatMap(
    config => config.attributesConfig?.configs ?? []
  )
  return configs.reduce<Map<string, AttributeConfigDto>>((map, config) => {
    if (config?.key && !map.has(config.key)) {
      map.set(config.key, config)
    }
    return map
  }, new Map<string, AttributeConfigDto>())
})

const popularAttributeConfigs = computed(
  () => verticalConfig.value?.popularAttributes ?? []
)

const scoringAttributeConfigs = computed(() =>
  attributeConfigs.value.filter(config => config.asScore && config.key)
)

const normalizeNumericValue = (value: unknown): number | null => {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value
  }

  if (typeof value === 'boolean') {
    return value ? 1 : 0
  }

  if (typeof value === 'string') {
    const normalised = value.replace(/[^0-9,.-]/g, '').replace(',', '.')
    const parsed = Number.parseFloat(normalised)
    return Number.isFinite(parsed) ? parsed : null
  }

  return null
}

/** Columns framed and crowned in a row of the table; `labels` are its displayed values, read by v2 only. */
const computeHighlightSet = (
  values: Array<number | null>,
  labels: Array<string | null>,
  preference: 'higher' | 'lower'
): Set<number> => {
  if (headerV2) return resolveBestColumns(values, labels, preference)

  const entries = values
    .map((value, index) => ({ index, value }))
    .filter(
      (entry): entry is { index: number; value: number } => entry.value != null
    )

  if (!entries.length) {
    return new Set()
  }

  const targetValue =
    preference === 'higher'
      ? Math.max(...entries.map(entry => entry.value))
      : Math.min(...entries.map(entry => entry.value))

  return new Set(
    entries
      .filter(entry => entry.value === targetValue)
      .map(entry => entry.index)
  )
}

/**
 * Same, for a row whose scale or better direction belongs to a category: scores, attributes. v2 crowns none of them
 * across categories, where the direction would be the one of the first product, or a default. Without direction
 * (`null`), no version does.
 */
const computeCategoryHighlightSet = (
  values: Array<number | null>,
  labels: Array<string | null>,
  preference: 'higher' | 'lower' | null
): Set<number> =>
  !preference || (headerV2 && hasMixedVerticals.value)
    ? new Set()
    : computeHighlightSet(values, labels, preference)

const hasMeaningfulCellValue = (value: unknown): boolean => {
  if (value == null) {
    return false
  }

  if (Array.isArray(value)) {
    return value.some(entry => hasMeaningfulCellValue(entry))
  }

  if (typeof value === 'string') {
    return value.trim().length > 0
  }

  if (typeof value === 'number') {
    return Number.isFinite(value)
  }

  if (typeof value === 'boolean') {
    return true
  }

  return true
}

const hasEnoughAvailability = (availability: boolean[]): boolean => {
  const missing = availability.filter(value => !value).length
  return missing < 2
}

const filterSparseAttributeRows = (rows: AttributeRow[]): AttributeRow[] => {
  return rows.filter(row => hasEnoughAvailability(row.availability))
}

const resolveScoreValue = (
  score: ProductScoreDto | null | undefined
): { display: string | null; numeric: number | null } => {
  const resolved = resolveScoreNumericValue(score)

  if (resolved) {
    const formatOptions =
      resolved.source === 'percent'
        ? { maximumFractionDigits: 0 }
        : resolved.source === 'relative' || resolved.source === 'legacyRelative'
          ? { maximumFractionDigits: 2 }
          : { maximumFractionDigits: 1 }

    return {
      display: n(resolved.value, formatOptions),
      numeric: resolved.value,
    }
  }

  // Both are texts of the API, with a decimal point in every language.
  const text = score?.absoluteValue ?? score?.relativeValue

  return {
    display: text == null ? null : formatAttributeText(text, n),
    numeric: null,
  }
}

/**
 * Configuration of each category compared, loaded once each. The first one frames the page and must load; without
 * another one, its attributes only lose their unit.
 */
const loadVerticalConfigs = async (
  entries: CompareProductEntry[]
): Promise<VerticalConfigFullDto[]> => {
  const verticalIds = Array.from(
    new Set(entries.flatMap(entry => entry.verticalId || []))
  )
  const configs = await Promise.all(
    verticalIds.map(async (verticalId, index) => {
      try {
        return await service.loadVertical(verticalId)
      } catch (error) {
        if (index === 0) throw error
        console.warn(`Failed to load category ${verticalId}`, error)
        return null
      }
    })
  )
  return configs.filter(config => config !== null)
}

const syncHash = async (hash: string) => {
  loading.value = true
  loadError.value = null

  try {
    const parsedGtins = parseCompareHash(hash)
    requestedGtins.value = parsedGtins

    if (!parsedGtins.length) {
      products.value = []
      verticalConfigs.value = []
      compareStore.clear()
      loading.value = false
      return
    }

    const loadedProducts = await service.loadProducts(parsedGtins)
    unresolvedProductsCount.value = Math.max(
      parsedGtins.length - loadedProducts.length,
      0
    )
    const uniqueProducts = loadedProducts.filter((entry, index, entries) => {
      const uniqueId = String(entry.product.gtin ?? entry.gtin)
      return (
        entries.findIndex(candidate => {
          return String(candidate.product.gtin ?? candidate.gtin) === uniqueId
        }) === index
      )
    })
    products.value = uniqueProducts

    compareStore.clear()
    uniqueProducts.forEach(entry => {
      compareStore.addProduct(entry.product)
    })

    verticalConfigs.value = await loadVerticalConfigs(uniqueProducts)
  } catch (error) {
    console.error('Failed to load comparison', error)
    loadError.value = t('compare.errors.loadFailed')
    products.value = []
    verticalConfigs.value = []
    unresolvedProductsCount.value = 0
  } finally {
    loading.value = false
  }
}

const provenanceSourceLabel = (entry: CompareProductEntry): string => {
  const datasourceCodes = entry.product.datasources?.datasourceCodes
  if (!datasourceCodes) {
    return t('compare.provenance.unknown')
  }

  const sources = Object.keys(datasourceCodes)
    .map(source => source.trim())
    .filter(source => source.length > 0)

  if (!sources.length) {
    return t('compare.provenance.unknown')
  }

  return sources.join(', ')
}

const provenanceUpdatedLabel = (
  entry: CompareProductEntry,
  short = false
): string | null => {
  const updatedAt = entry.product.base?.lastChange
  if (typeof updatedAt !== 'number' || !Number.isFinite(updatedAt)) {
    return null
  }

  if (short) {
    const isThisYear =
      new Date(updatedAt).getFullYear() === new Date().getFullYear()
    return new Intl.DateTimeFormat(locale.value, {
      day: 'numeric',
      month: 'short',
      year: isThisYear ? undefined : 'numeric',
    }).format(updatedAt)
  }

  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(updatedAt)
}

onMounted(async () => {
  await syncHash(route.hash)
})

watch(
  () => route.hash,
  async next => {
    await syncHash(next)
    await restoreFocusAfterRemoval()
  }
)

const priceRows = computed<AttributeRow[]>(() => {
  const newPrices = productEntries.value.map(
    entry => entry.product.offers?.bestNewOffer?.price ?? null
  )
  const occasionPrices = productEntries.value.map(
    entry => entry.product.offers?.bestOccasionOffer?.price ?? null
  )
  const offersCounts = productEntries.value.map(
    entry => entry.product.offers?.offersCount ?? null
  )

  const newPriceLabels = productEntries.value.map(
    entry =>
      formatOfferPrice(
        entry.product.offers?.bestNewOffer,
        n,
        entry.product.offers?.bestPrice?.currency
      ) ??
      // v2: the best price can be the one of a used offer, never shown as a new price.
      (headerV2
        ? t('compare.header.noNewOffer')
        : formatBestPrice(entry.product, t, n))
  )
  const occasionPriceLabels = productEntries.value.map(entry => {
    const offer = entry.product.offers?.bestOccasionOffer
    const price = formatOfferPrice(
      offer,
      n,
      entry.product.offers?.bestPrice?.currency
    )
    return price && isRefurbished(offer?.condition)
      ? `${price} · ${t('product.price.condition.REFURBISHED')}`
      : price
  })
  const offersCountLabels = productEntries.value.map(entry =>
    formatOffersCount(entry.product, translatePlural)
  )

  const rows: AttributeRow[] = [
    {
      key: 'new-price',
      icon: 'mdi-currency-eur',
      label: t('compare.pricing.newPrice'),
      values: newPriceLabels,
      highlight: computeHighlightSet(newPrices, newPriceLabels, 'lower'),
      availability: newPrices.map(value => value != null),
    },
    {
      key: 'occasion-price',
      icon: 'mdi-rotate-orbit',
      label: t('compare.pricing.occasionPrice'),
      values: occasionPriceLabels,
      highlight: computeHighlightSet(
        occasionPrices,
        occasionPriceLabels,
        'lower'
      ),
      availability: occasionPrices.map(value => value != null),
    },
    {
      key: 'offers-count',
      icon: 'mdi-store-outline',
      label: t('compare.pricing.offersCount'),
      values: offersCountLabels,
      highlight: computeHighlightSet(offersCounts, offersCountLabels, 'higher'),
      availability: offersCounts.map(value => value != null),
    },
  ]

  return filterSparseAttributeRows(rows)
})

const ecologicalScoreRows = computed<AttributeRow[]>(() => {
  const ecoscoreData = productEntries.value.map(entry =>
    resolveScoreValue(entry.product.scores?.ecoscore ?? null)
  )
  const brandScoreData = productEntries.value.map(entry =>
    resolveScoreValue(
      entry.product.scores?.scores?.BRAND_SUSTAINABILITY ?? null
    )
  )
  const dataQualityData = productEntries.value.map(entry =>
    resolveScoreValue(entry.product.scores?.scores?.DATA_QUALITY ?? null)
  )

  const highlightOf = (data: ReturnType<typeof resolveScoreValue>[]) =>
    computeCategoryHighlightSet(
      data.map(entry => entry.numeric),
      data.map(entry => entry.display),
      'higher'
    )

  const rows: AttributeRow[] = [
    {
      key: 'ecoscore',
      icon: 'mdi-leaf',
      label: t('compare.ecological.ecoscore'),
      values: ecoscoreData.map(entry => entry.display),
      // v2: scores on different criteria do not compare.
      highlight:
        headerV2 && criteriaSetsDiffer.value
          ? new Set()
          : highlightOf(ecoscoreData),
      availability: ecoscoreData.map(entry => entry.display != null),
    },
    {
      key: 'brand-sustainability',
      icon: 'mdi-earth',
      label: t('compare.ecological.brandSustainability'),
      values: brandScoreData.map(entry => entry.display),
      highlight: highlightOf(brandScoreData),
      availability: brandScoreData.map(entry => entry.display != null),
    },
    {
      key: 'data-quality',
      icon: 'mdi-shield-check-outline',
      label: t('compare.ecological.dataQuality'),
      values: dataQualityData.map(entry => entry.display),
      highlight: highlightOf(dataQualityData),
      availability: dataQualityData.map(entry => entry.display != null),
    },
  ]

  return filterSparseAttributeRows(rows)
})

const resolveAttributeRow = (
  config: AttributeConfigDto | null,
  key: string,
  label?: string
): AttributeRow => {
  const icon = config?.icon ?? 'mdi-tune'
  const betterIs = resolveBetterDirection(key, config)

  const rawValues = productEntries.value.map(entry =>
    resolveAttributeRawValueByKey(entry.product, key)
  )
  const resolvedAttributes = productEntries.value.map<ResolvedProductAttribute>(
    (entry, index) => ({
      key,
      label: label ?? config?.name ?? key,
      rawValue: rawValues[index],
      unit: config?.unit,
      icon: config?.icon,
      suffix: config?.suffix ?? null,
      valueLabel: resolveAttributeValueLabelByKey(
        entry.product,
        key,
        rawValues[index]
      ),
    })
  )

  const formattedValues = resolvedAttributes.map(attribute =>
    formatAttributeValue(attribute, t, n, locale.value)
  )
  const numericValues = rawValues.map(raw => normalizeNumericValue(raw))
  const availability = rawValues.map(raw => hasMeaningfulCellValue(raw))

  return {
    key,
    icon,
    label: label ?? config?.name ?? key,
    values: formattedValues,
    highlight: computeCategoryHighlightSet(
      numericValues,
      formattedValues,
      betterIs
    ),
    availability,
  }
}

const ecologicalAttributeRows = computed<AttributeRow[]>(() => {
  const rows = scoringAttributeConfigs.value.map(config =>
    resolveAttributeRow(config, config.key ?? '', config.name)
  )

  return filterSparseAttributeRows(rows)
})

const popularAttributeRows = computed<AttributeRow[]>(() => {
  const rows = popularAttributeConfigs.value.map(config =>
    resolveAttributeRow(config, config.key ?? '', config.name)
  )

  return filterSparseAttributeRows(rows)
})

const indexedAttributeRows = computed<AttributeRow[]>(() => {
  const seenKeys = new Set<string>()
  const popularKeys = new Set(
    popularAttributeConfigs.value
      .map(config => config.key)
      .filter(Boolean) as string[]
  )

  // Name given by the product, for a key no loaded category describes.
  const indexedNames = new Map<string, string>()

  productEntries.value.forEach(entry => {
    const indexed = entry.product.attributes?.indexedAttributes ?? {}
    Object.entries(indexed).forEach(([key, attribute]) => {
      if (!popularKeys.has(key)) {
        seenKeys.add(key)
      }
      if (attribute.name) {
        indexedNames.set(key, attribute.name)
      }
    })
  })

  const configKeys = Array.from(attributeConfigMap.value.keys())
  const orderedKeys = Array.from(seenKeys).sort((a, b) => {
    const indexA = configKeys.indexOf(a)
    const indexB = configKeys.indexOf(b)

    if (indexA === -1 && indexB === -1) {
      return a.localeCompare(b)
    }

    if (indexA === -1) {
      return 1
    }

    if (indexB === -1) {
      return -1
    }

    return indexA - indexB
  })

  const rows = orderedKeys.map(key =>
    resolveAttributeRow(
      attributeConfigMap.value.get(key) ?? null,
      key,
      attributeConfigMap.value.get(key)?.name ?? indexedNames.get(key) ?? key
    )
  )

  return filterSparseAttributeRows(rows)
})

const classifiedAttributeGroups = computed<ClassifiedGroup[]>(() => {
  const groups = new Map<
    string,
    { name: string; rows: Map<string, AttributeRow> }
  >()

  productEntries.value.forEach((entry, index) => {
    const groupEntries = entry.product.attributes?.classifiedAttributes ?? []
    groupEntries.forEach(group => {
      const groupName =
        group.name ?? t('compare.sections.technicalGroupFallback')
      if (!groups.has(groupName)) {
        groups.set(groupName, { name: groupName, rows: new Map() })
      }

      const currentGroup = groups.get(groupName)!
      const attributes = group.attributes ?? []

      attributes.forEach(attribute => {
        const attributeName = attribute?.name ?? attribute?.value ?? '—'
        const key = `${groupName}:${attributeName}`
        if (!currentGroup.rows.has(key)) {
          const config =
            attributeConfigMap.value.get(attributeName ?? '') ?? null
          currentGroup.rows.set(key, {
            key,
            icon: config?.icon ?? 'mdi-tune',
            label: attributeName,
            values: Array<string | null>(productCount.value).fill(null),
            highlight: new Set(),
            availability: Array(productCount.value).fill(false),
          })
        }

        const row = currentGroup.rows.get(key)!
        const rawValue = attribute?.value ?? null
        const normalizedValue =
          typeof rawValue === 'string'
            ? rawValue.trim().length > 0
              ? rawValue.trim()
              : null
            : rawValue

        row.values[index] =
          normalizedValue == null ? null : String(normalizedValue)
        row.availability[index] = hasMeaningfulCellValue(normalizedValue)

        const numericValues = row.values.map(value =>
          normalizeNumericValue(value)
        )
        const preference = resolveBetterDirection(
          attributeName,
          attributeConfigMap.value.get(attributeName)
        )
        row.highlight = computeCategoryHighlightSet(
          numericValues,
          row.values,
          preference
        )
      })
    })
  })

  return Array.from(groups.values())
    .map(group => ({
      name: group.name,
      rows: filterSparseAttributeRows(Array.from(group.rows.values())),
    }))
    .filter(group => group.rows.length > 0)
})

const pageRef = ref<HTMLElement | null>(null)
// Column of the product just removed in v2: "Retirer" leaves the page with it, and the focus with "Retirer".
const removedColumn = ref<number | null>(null)

/** Focus on the "Retirer" of the product that took the place, else on the alert that ends the comparison. */
const restoreFocusAfterRemoval = async () => {
  const column = removedColumn.value
  if (column === null || loading.value) return
  removedColumn.value = null
  await nextTick()
  const buttons = pageRef.value?.querySelectorAll<HTMLElement>(
    '[data-compare-remove]'
  )
  const target = buttons?.length
    ? buttons[Math.min(column, buttons.length - 1)]
    : pageRef.value?.querySelector<HTMLElement>('[role="alert"]')
  target?.focus({ preventScroll: true })
}

const handleRemove = (gtin: string) => {
  if (headerV2) {
    removedColumn.value = products.value.findIndex(entry => entry.gtin === gtin)
  }
  compareStore.removeById(gtin)
  const remaining = requestedGtins.value.filter(value => value !== gtin)
  const hash = buildCompareHash(remaining)

  router.replace(hash ? `${comparePath.value}${hash}` : comparePath.value)
}

const productLink = (entry: CompareProductEntry) => {
  return entry.product.fullSlug ?? undefined
}
</script>

<style scoped lang="sass">
.compare-page
  --compare-grid-sticky-offset: var(--v-layout-top, 0px)
  display: flex
  flex-direction: column
  gap: 2.5rem
  padding-bottom: 3rem

// Every state (skeleton, comparison, empty, error) fills the window: the footer never enters it nor leaves it.
.compare-page--v2
  gap: 0
  min-height: 100vh

  .compare-page__content
    gap: 2rem

  // Vuetify lets an alert grow (`flex: 1 1`): in this column, alone on the page, it would fill the window.
  > .v-alert
    flex: none
    margin: var(--space-16) var(--space-16) 0

.compare-page__hero-back
  display: inline-flex
  align-items: center
  gap: 0.5rem
  padding: 0.4rem 0.95rem
  border-radius: 999px
  background: rgba(var(--v-theme-hero-overlay-soft), 0.18)
  color: rgba(var(--v-theme-text-primary), 0.96)
  font-weight: 600
  text-decoration: none
  transition: background 0.2s ease, transform 0.2s ease

.compare-page__hero-back:hover,
.compare-page__hero-back:focus-visible
  background: rgba(var(--v-theme-hero-overlay-soft), 0.26)
  transform: translateY(-1px)

.compare-page__hero-back:focus-visible
  outline: 2px solid rgba(var(--v-theme-hero-overlay-strong), 0.4)
  outline-offset: 3px

.compare-page__content
  display: flex
  flex-direction: column
  gap: 3rem

.compare-page__empty
  display: flex
  flex-direction: column
  align-items: center
  text-align: center
  gap: 1rem
  padding-block: 4rem
  color: rgba(var(--v-theme-text-secondary), 0.85)

.compare-page__empty-icon
  color: rgb(var(--v-theme-text-accent))

.compare-page__empty-title
  font-size: 1.5rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.compare-page__empty-text
  max-width: 480px

.compare-section
  display: flex
  flex-direction: column
  gap: 1.5rem

.compare-section__title
  font-size: clamp(1.5rem, 2.2vw, 2rem)
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.compare-grid
  position: relative
  overflow-x: auto
  background: rgb(var(--v-theme-surface-glass))
  border-radius: 20px
  padding: 0 1.5rem 1.5rem
  display: flex
  flex-direction: column
  gap: 1rem

.compare-grid__media
  display: grid
  grid-template-columns: minmax(180px, 220px) repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem
  padding-top: 1.5rem

.compare-grid__feature--media
  display: flex
  align-items: center
  justify-content: center

.compare-grid--compact
  padding-inline: 1rem

.compare-grid__header
  display: grid
  grid-template-columns: minmax(180px, 220px) repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem
  position: sticky
  top: var(--compare-grid-sticky-offset)
  z-index: 4
  background: rgba(var(--v-theme-surface-glass), 0.94)
  border: 1px solid rgba(var(--v-theme-border-subtle), 0.2)
  border-radius: 16px
  padding: 1rem
  box-shadow: 0 22px 48px -32px rgba(var(--v-theme-shadow-primary-600), 0.35)
  backdrop-filter: blur(16px)

.compare-grid__feature--header
  display: flex
  align-items: center
  justify-content: center

.compare-grid__products
  display: grid
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem

.compare-grid__product
  display: flex
  flex-direction: column
  align-items: center
  gap: 0.5rem
  text-align: center

.compare-grid__product-media
  display: flex
  align-items: center
  justify-content: center
  width: 100%
  height: 180px
  background: rgb(var(--v-theme-surface-page))
  border-radius: 16px
  overflow: hidden

.compare-grid__product-link
  display: flex
  align-items: center
  justify-content: center
  width: 100%
  height: 100%
  border-radius: inherit
  text-decoration: none
  color: inherit
  transition: transform 0.2s ease, box-shadow 0.2s ease

.compare-grid__product-link:hover,
.compare-grid__product-link:focus-visible
  transform: scale(1.02)
  box-shadow: 0 12px 30px rgba(var(--v-theme-shadow-primary-600), 0.18)

.compare-grid__product-link:focus-visible
  outline: 2px solid rgba(var(--v-theme-text-accent), 0.6)
  outline-offset: 2px

.compare-grid__product-image
  object-fit: contain
  max-width: 100%
  max-height: 100%

.compare-grid__product-placeholder
  font-size: 2rem
  font-weight: 600
  color: rgba(var(--v-theme-text-tertiary), 0.75)

.compare-grid__product-impact
  margin-top: 0.25rem

.compare-grid__product-criteria
  margin: 0.25rem 0 0
  font-size: 0.75rem
  color: rgba(var(--v-theme-text-tertiary), 0.9)

// DA v1: text.tertiary at 90 % is 4.49:1 on surface.card (docs/design/couleurs.md § 1), so the v1 themes use the full role.
.v-theme--nudger-v1 .compare-grid__product-criteria,
.v-theme--dark-v1 .compare-grid__product-criteria
  color: rgb(var(--v-theme-text-tertiary))

.compare-grid__criteria-warning
  margin-bottom: 0.75rem

.compare-grid__product-model
  font-weight: 600
  margin: 0

.compare-grid__product-model--link
  text-decoration: none
  color: rgb(var(--v-theme-text-primary))
  transition: color 0.2s ease

.compare-grid__product-model--link:hover,
.compare-grid__product-model--link:focus-visible
  color: rgb(var(--v-theme-text-accent))

.compare-grid__product-brand
  color: rgba(var(--v-theme-text-secondary), 0.85)
  margin: 0

.compare-grid__product-country
  display: flex
  justify-content: center

.compare-grid__product-country-flag
  display: inline-flex
  align-items: center
  gap: 0.5rem
  color: rgb(var(--v-theme-text-secondary))

.compare-grid__flag
  border-radius: 4px

.compare-grid__product-remove
  margin-top: 0.5rem

.compare-grid__row
  display: grid
  grid-template-columns: minmax(180px, 220px) repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem
  align-items: stretch

.compare-grid__group
  display: flex
  flex-direction: column
  gap: 0.75rem
  padding-top: 1rem
  border-top: 1px solid rgba(var(--v-theme-border-subtle), 0.4)

.compare-grid__group-title
  font-size: 1.1rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))
  margin: 0

.compare-grid__feature
  display: flex
  align-items: flex-start
  gap: 0.75rem
  font-weight: 600
  color: rgb(var(--v-theme-text-primary))

.compare-grid__feature-icon
  color: rgb(var(--v-theme-text-accent))

.compare-grid__values
  display: grid
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr))
  gap: 1rem

.compare-grid__value
  background: rgb(var(--v-theme-surface-page))
  border-radius: 16px
  padding: 1rem 1.25rem
  min-height: 100%
  display: flex
  flex-direction: column
  align-items: stretch
  justify-content: flex-start
  gap: 1rem

.compare-grid__value-content
  display: flex
  flex-direction: column
  align-items: center
  justify-content: center
  text-align: center
  gap: 0.75rem
  width: 100%

.compare-grid__value-mobile
  display: none
  align-items: center
  gap: 0.75rem

.compare-grid__value-mobile-media
  display: flex
  align-items: center
  justify-content: center
  width: 72px
  height: 72px
  border-radius: 16px
  background: rgb(var(--v-theme-surface-page))
  overflow: hidden

.compare-grid__value-mobile-media--link
  text-decoration: none

.compare-grid__value-mobile-image
  width: 100%
  height: 100%
  object-fit: cover

.compare-grid__value-mobile-placeholder
  display: flex
  align-items: center
  justify-content: center
  width: 100%
  height: 100%
  border-radius: inherit
  background: rgba(var(--v-theme-surface-primary-080), 0.7)
  color: rgb(var(--v-theme-text-tertiary))
  font-weight: 600
  font-size: 1rem
  text-transform: uppercase

.compare-grid__value-mobile-details
  display: flex
  flex-direction: column
  gap: 0.25rem
  text-align: left

.compare-grid__value-mobile-brand
  margin: 0
  font-size: 0.85rem
  color: rgb(var(--v-theme-text-tertiary))

.compare-grid__value-mobile-model
  margin: 0
  font-weight: 600
  font-size: 1rem
  color: rgb(var(--v-theme-text-primary))

.compare-grid__value-inner
  display: inline-flex
  align-items: center
  justify-content: center
  gap: 0.5rem
  width: 100%

.compare-grid__value-badge
  color: rgb(var(--v-theme-text-accent))

.compare-grid__value--highlight
  border: 2px solid rgba(var(--v-theme-text-accent), 0.6)
  box-shadow: 0 0 0 2px rgba(var(--v-theme-text-accent), 0.2)

.compare-grid__value-text
  margin: 0
  color: rgb(var(--v-theme-text-secondary))

.compare-grid__values > .compare-grid__value
  min-height: 120px

.sr-only
  position: absolute
  width: 1px
  height: 1px
  padding: 0
  margin: -1px
  overflow: hidden
  clip: rect(0, 0, 0, 0)
  white-space: nowrap
  border: 0

@media (min-width: 960px)
  .compare-page__hero-back
    align-self: flex-start

@media (max-width: 960px)
  .compare-grid__header
    display: none

  .compare-grid__row
    grid-template-columns: 1fr

  .compare-grid__values
    grid-template-columns: 1fr

  .compare-grid__value
    min-height: auto
    display: grid
    grid-template-columns: minmax(0, 1.1fr) minmax(0, 1fr)
    align-items: stretch
    gap: 1rem

  .compare-grid__value-mobile
    display: flex

  .compare-grid__value-content
    align-items: flex-start
    text-align: left

  .compare-grid__value-inner
    justify-content: flex-start

  .compare-grid__products
    grid-template-columns: 1fr

  // v2 (lot 6b, GOU-4981): the values of a row side by side, one column per product, under the header that names them.
  .compare-page--v2
    .compare-section
      gap: var(--space-12)

    .compare-section__title
      font-size: 1.25rem

    .compare-grid
      padding: var(--space-12) var(--space-8)
      gap: var(--space-12)

    .compare-grid__row
      gap: var(--space-4)

    .compare-grid__feature
      gap: var(--space-8)
      font-size: 0.875rem

    .compare-grid__values
      grid-template-columns: repeat(var(--compare-columns), minmax(0, 1fr))
      gap: var(--space-8)

    .compare-grid__values > .compare-grid__value
      display: flex
      justify-content: center
      min-height: 0
      padding: var(--space-8)
      border-radius: var(--radius-control, 8px)

    .compare-grid__value-text
      font-size: 0.875rem
      line-height: 1.35

  // The rows share the columns of their section, never narrower than their longest word: no value is cut, and a section
  // that no longer fits scrolls sideways under its labels, not the page.
  @supports (grid-template-columns: subgrid)
    .compare-page--v2
      .compare-grid
        display: grid
        grid-template-columns: repeat(var(--compare-columns), minmax(min-content, 1fr))
        column-gap: var(--space-8)

      .compare-grid__group,
      .compare-grid__row,
      .compare-grid__values
        display: grid
        grid-column: 1 / -1
        grid-template-columns: subgrid

      .compare-grid__feature,
      .compare-grid__group-title
        position: sticky
        left: 0
        grid-column: 1 / -1
        justify-self: start

// v2 on a phone: the crown above the value leaves it the width of the column.
@media (max-width: 599px)
  .compare-page--v2 .compare-grid__value-inner
    flex-direction: column
    align-items: flex-start
    gap: 2px
</style>

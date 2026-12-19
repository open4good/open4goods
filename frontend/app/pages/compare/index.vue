<template>
  <div
    class="compare-page"
    :style="protoPlanche.on.value ? { '--proto-cols': String(Math.max(productCount, 2)) } : undefined"
  >
    <PageHeader
      :title="heroTitle"
      :eyebrow="t('compare.hero.eyebrow')"
      layout="single-column"
      container="lg"
      background="image"
      background-image-asset-key="compareBackground"
      :meta="protoPlanche.on.value ? protoMeta : productCount ? compareSummary : undefined"
      class="mb-8"
    >
      <template #subtitle>
        <p v-if="!protoPlanche.on.value" class="page-header__subtitle">{{ heroSubtitle }}</p>
        <p
          v-if="productCount && !designV1Enabled"
          class="d-flex align-center justify-center gap-2 mt-2 text-medium-emphasis"
        >
          <v-icon
            icon="mdi-package-variant-closed"
            size="18"
            aria-hidden="true"
          />
          <span>{{ compareSummary }}</span>
        </p>
      </template>

      <template v-if="heroBackLink && !protoPlanche.on.value" #actions>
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
    >
      {{ invalidReason }}
    </v-alert>

    <v-alert
      v-else-if="hasMixedVerticals"
      type="warning"
      variant="tonal"
      border="start"
      class="mb-6"
      role="alert"
    >
      {{ t('compare.alerts.verticalMismatch') }}
    </v-alert>

    <!--
      PROTOTYPE GOU-4593 (lot 6) : en-tête produits (vignette, note, modèle, marque, meilleur prix, lien marchand)
      et repères tirés des champs existants. Rendu serveur : un squelette de même hauteur réserve la place
      (le hash n'arrive jamais au serveur), pour que rien ne bouge au chargement.
    -->
    <v-container v-if="protoPlanche.on.value" class="proto-cmp">
      <div v-if="!protoReady" class="proto-cmp__skeleton" aria-busy="true">
        <div class="proto-cmp__head">
          <div v-for="n in 2" :key="n" class="proto-cmp__card proto-cmp__card--skeleton" />
        </div>
        <div class="proto-cmp__verdict proto-cmp__verdict--skeleton" />
        <div v-for="n in 6" :key="`row-${n}`" class="proto-cmp__skeleton-row" />
      </div>
      <template v-else-if="canDisplayComparison">
        <div class="proto-cmp__head" role="list" aria-label="Produits comparés">
          <article
            v-for="product in products"
            :key="product.gtin"
            class="proto-cmp__card proto-cmp__product"
            role="listitem"
          >
            <NuxtLink
              v-if="productLink(product)"
              :to="productLink(product)"
              class="proto-cmp__media"
              :aria-label="t('compare.a11y.viewProduct', { name: product.title })"
            >
              <img
                v-if="product.coverImage"
                :src="product.coverImage"
                alt=""
                width="88"
                height="88"
                decoding="async"
              />
            </NuxtLink>
            <ImpactScoreNote
              size="list"
              class="proto-cmp__score"
              v-bind="resolveImpactScoreNote(product.product)"
            />
            <p class="proto-cmp__brand">{{ product.brand ?? '—' }}</p>
            <NuxtLink
              v-if="productLink(product)"
              :to="productLink(product)"
              class="proto-cmp__model"
            >{{ productModelLabel(product) }}</NuxtLink>
            <p v-else class="proto-cmp__model">{{ productModelLabel(product) }}</p>
            <template v-if="protoOffer(product)">
              <p class="proto-cmp__price">{{ protoPrice(protoOffer(product)!.price) }}</p>
              <p class="proto-cmp__merchant">{{ protoOffer(product)!.datasourceName }}</p>
              <a
                :href="protoOffer(product)!.url"
                class="proto-cmp__offer"
                rel="nofollow sponsored noopener"
                target="_blank"
              >Voir l'offre</a>
            </template>
            <p v-else class="proto-cmp__price proto-cmp__price--none">Pas d'offre neuve</p>
            <p v-if="product.product.offers?.bestOccasionOffer?.price" class="proto-cmp__used">
              Occasion dès {{ protoPrice(product.product.offers.bestOccasionOffer.price) }}
            </p>
            <button
              type="button"
              class="proto-cmp__remove"
              :aria-label="t('compare.actions.remove', { name: product.title })"
              @click="handleRemove(product.gtin)"
            >
              {{ t('compare.actions.removeShort') }}
            </button>
          </article>
        </div>
        <p class="proto-cmp__verdict" role="note">
          <span v-for="line in protoVerdict" :key="line">{{ line }}</span>
        </p>
        <v-alert
          v-if="criteriaSetsDiffer"
          type="warning"
          variant="tonal"
          density="compact"
          class="mb-4"
          role="status"
        >
          {{ t('components.impactScore.v2.differentCriteria') }}
        </v-alert>
      </template>
    </v-container>

    <v-progress-linear
      v-if="loading && !protoPlanche.on.value"
      indeterminate
      color="primary"
      class="mb-10"
      :aria-label="t('compare.states.loading')"
    />

    <div
      v-else-if="!products.length && (!protoPlanche.on.value || protoReady)"
      class="compare-page__empty"
    >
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
      v-else-if="canDisplayComparison && (!protoPlanche.on.value || protoReady)"
      fluid
      class="compare-page__content"
    >
      <section class="compare-section">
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
                  v-if="designV1Enabled"
                  size="card"
                  class="compare-grid__product-impact"
                  v-bind="resolveImpactScoreNote(product.product)"
                />
                <ImpactScoreNotRated
                  v-else-if="isNotRated(product)"
                  :status="impactStatusOf(product)!"
                  class="compare-grid__product-impact"
                />
                <ImpactScore
                  v-else-if="product.impactScore !== null"
                  :score="product.impactScore"
                  :max="20"
                  size="medium"
                  class="compare-grid__product-impact"
                  flat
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
                <div v-if="product" class="compare-grid__value-mobile">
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
                <div v-if="product" class="compare-grid__value-mobile">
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
                <div v-if="product" class="compare-grid__value-mobile">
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
                <div v-if="product" class="compare-grid__value-mobile">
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
                <div v-if="product" class="compare-grid__value-mobile">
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
                  <div v-if="product" class="compare-grid__value-mobile">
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
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'

import PageHeader from '~/components/shared/header/PageHeader.vue'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNotRated from '~/components/shared/ui/ImpactScoreNotRated.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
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
import { buildCompareHash, parseCompareHash } from '~/utils/_compare-url'
import { formatBestPrice, formatOffersCount } from '~/utils/_product-pricing'
import {
  formatAttributeValue,
  resolveAttributeRawValueByKey,
  resolveAttributeValueLabelByKey,
  type ResolvedProductAttribute,
} from '~/utils/_product-attributes'
import { resolveScoreNumericValue } from '~/utils/score-values'
import { usePluralizedTranslation } from '~/composables/usePluralizedTranslation'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import type {
  AttributeConfigDto,
  ProductAggregatedPriceDto,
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

const loading = ref(false)
const loadError = ref<string | null>(null)
const products = ref<CompareProductEntry[]>([])
const verticalConfig = ref<VerticalConfigFullDto | null>(null)
const requestedGtins = ref<string[]>([])
const unresolvedProductsCount = ref(0)

const comparePath = computed(() =>
  resolveLocalizedRoutePath('compare', locale.value)
)

const productCount = computed(() => products.value.length)
// DA v1: the count moves to the banner meta line (PageHeader `meta`).
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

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
    return t('compare.errors.incomplete', { count: missingProductsCount.value })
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

const normalizedVerticalTitle = computed(() => {
  if (!rawVerticalTitle.value) {
    return ''
  }

  try {
    return rawVerticalTitle.value.toLocaleLowerCase(locale.value ?? undefined)
  } catch {
    return rawVerticalTitle.value.toLowerCase()
  }
})

const heroTitle = computed(() => {
  // PROTOTYPE GOU-4593 : titre fixe (le nom de catégorie part dans la méta) pour qu'il ne change pas au chargement.
  if (protoPlanche.on.value) {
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

const criteriaCountLabel = (entry: { product: ProductDto }): string | null => {
  // A not rated product already states its counter in its reason.
  if (isNotRated(entry)) return null
  const counts = resolveCriteriaCount(impactStatusOf(entry))
  return counts
    ? t(
        'components.impactScore.v2.criteria',
        { count: counts.count, total: counts.total },
        counts.count
      )
    : null
}

const criteriaSetsDiffer = computed(() =>
  haveDifferentCriteriaSets(
    productEntries.value
      .filter(entry => !isNotRated(entry))
      .map(entry => impactStatusOf(entry))
  )
)

const attributeConfigs = computed(
  () => verticalConfig.value?.attributesConfig?.configs ?? []
)

const attributeConfigMap = computed(() => {
  return attributeConfigs.value.reduce<Map<string, AttributeConfigDto>>(
    (map, config) => {
      if (config?.key) {
        map.set(config.key, config)
      }
      return map
    },
    new Map<string, AttributeConfigDto>()
  )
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

const computeHighlightSet = (
  values: Array<number | null>,
  preference: 'higher' | 'lower'
): Set<number> => {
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

const formatPrice = (
  offer: ProductAggregatedPriceDto | undefined,
  product: ProductDto
): string | null => {
  if (!offer) {
    return null
  }

  const price = offer.price
  const currency = offer.currency ?? product.offers?.bestPrice?.currency
  const shortPrice = offer.shortPrice?.trim()

  if (shortPrice) {
    if (currency && !/[^0-9.,\s-]/u.test(shortPrice)) {
      return `${shortPrice} ${currency}`.trim()
    }

    return shortPrice
  }

  if (price == null) {
    return null
  }

  if (currency) {
    try {
      return n(price, { style: 'currency', currency })
    } catch {
      return `${n(price, { minimumFractionDigits: 2, maximumFractionDigits: 2 })} ${currency}`.trim()
    }
  }

  return n(price, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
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

  return {
    display: score?.absoluteValue ?? score?.relativeValue ?? null,
    numeric: null,
  }
}

const syncHash = async (hash: string) => {
  loading.value = true
  loadError.value = null

  try {
    const parsedGtins = parseCompareHash(hash)
    requestedGtins.value = parsedGtins

    if (!parsedGtins.length) {
      products.value = []
      verticalConfig.value = null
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

    const verticalId =
      uniqueProducts.find(entry => entry.verticalId)?.verticalId ?? null
    verticalConfig.value = await service.loadVertical(verticalId)
  } catch (error) {
    console.error('Failed to load comparison', error)
    loadError.value = t('compare.errors.loadFailed')
    products.value = []
    verticalConfig.value = null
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

const provenanceUpdatedLabel = (entry: CompareProductEntry): string | null => {
  const updatedAt = entry.product.base?.lastChange
  if (typeof updatedAt !== 'number' || !Number.isFinite(updatedAt)) {
    return null
  }

  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(updatedAt)
}

onMounted(async () => {
  await syncHash(route.hash)
  protoReady.value = true
})

// PROTOTYPE GOU-4593 (lot 6).
const protoPlanche = useProtoPlanche()
const protoReady = ref(false)
const protoPriceFormat = new Intl.NumberFormat('fr-FR', {
  style: 'currency',
  currency: 'EUR',
})
const protoPrice = (value?: number | null) =>
  typeof value === 'number' ? protoPriceFormat.format(value) : '—'
const protoOffer = (entry: CompareProductEntry) => {
  const offer = entry.product.offers?.bestNewOffer
  return offer?.url && typeof offer.price === 'number' ? offer : null
}
const protoMeta = computed(() =>
  protoReady.value && productCount.value
    ? [
        normalizedVerticalTitle.value
          ? normalizedVerticalTitle.value.charAt(0).toUpperCase() +
            normalizedVerticalTitle.value.slice(1)
          : '',
        `${productCount.value} produits`,
      ]
        .filter(Boolean)
        .join(' · ')
    : '\u00a0'
)
// Repères : seulement des champs existants (meilleure note, prix neuf le plus bas), aucun avis rédigé.
const protoVerdict = computed(() => {
  const entries = products.value
  // Notes sur des critères différents : pas de « meilleure note », seulement le prix.
  const scored = criteriaSetsDiffer.value
    ? []
    : entries.filter(entry => typeof entry.impactScore === 'number')
  const priced = entries.filter(entry => protoOffer(entry))
  const best = scored.length
    ? scored.reduce((a, b) => ((b.impactScore ?? 0) > (a.impactScore ?? 0) ? b : a))
    : null
  const cheapest = priced.length
    ? priced.reduce((a, b) => (protoOffer(b)!.price! < protoOffer(a)!.price! ? b : a))
    : null
  const name = (entry: CompareProductEntry) =>
    [entry.brand, productModelLabel(entry)].filter(Boolean).join(' ')
  if (best && cheapest && best.gtin === cheapest.gtin) {
    return [`${name(best)} : meilleure note et prix neuf le plus bas.`]
  }
  const lines: string[] = []
  if (best) lines.push(`Meilleure note : ${name(best)}.`)
  if (cheapest)
    lines.push(
      `Prix neuf le plus bas : ${name(cheapest)}, ${protoPrice(protoOffer(cheapest)!.price)}.`
    )
  return lines
})

watch(
  () => route.hash,
  async next => {
    await syncHash(next)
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

  const rows: AttributeRow[] = [
    {
      key: 'new-price',
      icon: 'mdi-currency-eur',
      label: t('compare.pricing.newPrice'),
      values: productEntries.value.map(
        entry =>
          formatPrice(entry.product.offers?.bestNewOffer, entry.product) ??
          formatBestPrice(entry.product, t, n)
      ),
      highlight: computeHighlightSet(newPrices, 'lower'),
      availability: newPrices.map(value => value != null),
    },
    {
      key: 'occasion-price',
      icon: 'mdi-rotate-orbit',
      label: t('compare.pricing.occasionPrice'),
      values: productEntries.value.map(entry =>
        formatPrice(entry.product.offers?.bestOccasionOffer, entry.product)
      ),
      highlight: computeHighlightSet(occasionPrices, 'lower'),
      availability: occasionPrices.map(value => value != null),
    },
    {
      key: 'offers-count',
      icon: 'mdi-store-outline',
      label: t('compare.pricing.offersCount'),
      values: productEntries.value.map(entry =>
        formatOffersCount(entry.product, translatePlural)
      ),
      highlight: computeHighlightSet(offersCounts, 'higher'),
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

  const rows: AttributeRow[] = [
    {
      key: 'ecoscore',
      icon: 'mdi-leaf',
      label: t('compare.ecological.ecoscore'),
      values: ecoscoreData.map(entry => entry.display),
      highlight: computeHighlightSet(
        ecoscoreData.map(entry => entry.numeric),
        'higher'
      ),
      availability: ecoscoreData.map(entry => entry.display != null),
    },
    {
      key: 'brand-sustainability',
      icon: 'mdi-earth',
      label: t('compare.ecological.brandSustainability'),
      values: brandScoreData.map(entry => entry.display),
      highlight: computeHighlightSet(
        brandScoreData.map(entry => entry.numeric),
        'higher'
      ),
      availability: brandScoreData.map(entry => entry.display != null),
    },
    {
      key: 'data-quality',
      icon: 'mdi-shield-check-outline',
      label: t('compare.ecological.dataQuality'),
      values: dataQualityData.map(entry => entry.display),
      highlight: computeHighlightSet(
        dataQualityData.map(entry => entry.numeric),
        'higher'
      ),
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
  const betterIs = config?.userBetterIs === 'LOWER' ? 'lower' : 'higher'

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
    formatAttributeValue(attribute, t, n)
  )
  const numericValues = rawValues.map(raw => normalizeNumericValue(raw))
  const availability = rawValues.map(raw => hasMeaningfulCellValue(raw))

  return {
    key,
    icon,
    label: label ?? config?.name ?? key,
    values: formattedValues,
    highlight: computeHighlightSet(numericValues, betterIs),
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

  productEntries.value.forEach(entry => {
    const indexed = entry.product.attributes?.indexedAttributes ?? {}
    Object.keys(indexed).forEach(key => {
      if (!popularKeys.has(key)) {
        seenKeys.add(key)
      }
    })
  })

  const orderedKeys = Array.from(seenKeys).sort((a, b) => {
    const indexA = attributeConfigs.value.findIndex(config => config.key === a)
    const indexB = attributeConfigs.value.findIndex(config => config.key === b)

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
      attributeConfigMap.value.get(key)?.name ?? key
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
        const preference =
          attributeConfigMap.value.get(attributeName ?? '')?.userBetterIs ===
          'LOWER'
            ? 'lower'
            : 'higher'
        row.highlight = computeHighlightSet(numericValues, preference)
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

const handleRemove = (gtin: string) => {
  compareStore.removeById(gtin)
  const remaining = requestedGtins.value.filter(value => value !== gtin)
  const hash = buildCompareHash(remaining)

  router.replace(hash ? `${comparePath.value}${hash}` : comparePath.value)
}

const productLink = (entry: CompareProductEntry) => {
  return entry.product.fullSlug ?? undefined
}

const productModelLabel = (entry: CompareProductEntry) => {
  return entry.model ?? entry.title ?? '—'
}

const productInitials = (title: string) => {
  return title
    .split(/\s+/)
    .filter(Boolean)
    .map(part => part[0]?.toUpperCase())
    .slice(0, 2)
    .join('')
}
</script>

<style scoped lang="sass">
.compare-page
  --compare-grid-sticky-offset: var(--v-layout-top, 0px)
  display: flex
  flex-direction: column
  gap: 2.5rem
  padding-bottom: 3rem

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
</style>

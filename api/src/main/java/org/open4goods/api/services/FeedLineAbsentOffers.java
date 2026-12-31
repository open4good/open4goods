package org.open4goods.api.services;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.open4goods.api.services.FeedLineRegistryFiles.Header;
import org.open4goods.api.services.FeedLineRegistryFiles.RecordReader;
import org.open4goods.api.services.FeedLineRegistryFiles.RecordWriter;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.NOPLogger;
import org.springframework.beans.BeanUtils;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;

/**
 * Offers of the GTINs the feed line registry no longer holds (GOU-5708, ADR 0030). An offer whose unchanged line is
 * skipped lives up to 8 days by its {@code expiresAt}. Once the registry lets its GTIN go, absent from a complete pass
 * or not seen for 48 h, the offer loses this {@code expiresAt} and comes back to the rules of every offer: 2 days after
 * it was seen, or the read of its feed ({@link OfferExpiryByFeedRead}). The prices of its product are computed again
 * ({@link PriceAggregationService#refreshPrices}) and written by the guarded script of the expired price sweep
 * ({@link PriceExpirySweepService#UPDATE_SCRIPT}): a product changed since it was read is left as it is, and tried again.
 *
 * <p>Each merge of the registry leaves its GTINs in a file ({@link #SUFFIX}), kept until every product is done: a
 * restart or Elasticsearch down loses none. Only the offers of the group seen before the merge are touched, never one
 * written by a run that goes on.
 */
public class FeedLineAbsentOffers {

	private static final Logger logger = LoggerFactory.getLogger(FeedLineAbsentOffers.class);

	/** End of the name of the files of GTINs, after the name of their group, the id of their run and the date of their merge. */
	static final String SUFFIX = ".absent";

	/** Products read and written at once. */
	static final int PAGE = 500;

	/** Products handled per call, so that the scheduler of the api is held a few seconds at most. */
	static final int MAX_PRODUCTS = 20_000;

	/** A product still not written this long after its merge is given up: its offer ends with its {@code expiresAt}. */
	static final Duration GIVE_UP = Duration.ofHours(24);

	private final Path folder;

	private final ProductRepository productRepository;

	private final ElasticsearchClient client;

	private final String index;

	/** Same rule as the realtime aggregation; per-offer lines not logged. */
	private final PriceAggregationService priceAggregation;

	/**
	 * @param folder            folder of the files of the registry
	 * @param productRepository reads the products
	 * @param client            writes the updates
	 * @param index             products index
	 * @param offerExpiry       expiry of offers by feed read of the realtime aggregation
	 */
	public FeedLineAbsentOffers(Path folder, ProductRepository productRepository, ElasticsearchClient client, String index,
			OfferExpiryByFeedRead offerExpiry) {
		this.folder = Objects.requireNonNull(folder, "folder");
		this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
		this.client = Objects.requireNonNull(client, "client");
		this.index = Objects.requireNonNull(index, "index");
		this.priceAggregation = new PriceAggregationService(NOPLogger.NOP_LOGGER, null, offerExpiry);
	}

	/**
	 * Handles the files left by the merges, oldest first, up to {@link #MAX_PRODUCTS} products. A failure is logged:
	 * its file stays and is taken again by the next call.
	 *
	 * @param now current time, epoch millis
	 * @return the products written
	 */
	public long unfollowPending(long now) {
		long budget = MAX_PRODUCTS;
		long updated = 0;
		for (Path file : pending()) {
			if (budget <= 0) {
				break;
			}
			try {
				Done done = unfollow(file, budget, now);
				budget -= done.handled();
				updated += done.updated();
			} catch (IOException | RuntimeException e) {
				logger.error("Cannot take the longer validity away from the offers of {}: tried again later",
						file.getFileName(), e);
			}
		}
		return updated;
	}

	private Set<Path> pending() {
		Set<Path> files = new TreeSet<>();
		if (Files.isDirectory(folder)) {
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*" + SUFFIX)) {
				stream.forEach(files::add);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		return files;
	}

	/**
	 * Handles one file, then rewrites it with the products to try again and those not reached, or deletes it.
	 *
	 * @return what was done
	 */
	private Done unfollow(Path file, long budget, long now) throws IOException {
		Header header = FeedLineRegistryFiles.header(file, FeedLineRegistryFiles.ABSENT_MAGIC,
				FeedLineRegistryFiles.CONFIRMED_VERSION);
		if (header == null) {
			logger.warn("File {} of the feed line registry is not read: deleted", file.getFileName());
			Files.deleteIfExists(file);
			return new Done(0, 0);
		}
		long handled = 0;
		long updated = 0;
		List<Long> again = new ArrayList<>();
		Path rest = folder.resolve(file.getFileName() + ".tmp");
		boolean left;
		try (RecordReader reader = new RecordReader(file, FeedLineRegistryFiles.HEADER, 0)) {
			List<Long> page = new ArrayList<>(PAGE);
			left = reader.next();
			boolean failed = false;
			while (left && handled < budget && !failed) {
				page.add(reader.gtin);
				handled++;
				left = reader.next();
				if (page.size() == PAGE || !left || handled == budget) {
					try {
						updated += unfollow(header, page, now, again);
					} catch (IOException | ElasticsearchException e) {
						// Elasticsearch unavailable or overloaded: the page and the rest wait for the next call
						logger.warn("Offers of {} not written, tried again later: {}", header.group(), e.getMessage());
						again.addAll(page);
						failed = true;
					}
					page.clear();
				}
			}
			if (!left && !again.isEmpty() && now - header.first() > GIVE_UP.toMillis()) {
				logger.error("Feed line registry of {}: {} products could not be written in {}, the offers of their GTINs no "
						+ "longer held end with their expiresAt", header.group(), again.size(), GIVE_UP);
				again.clear();
			}
			if (left || !again.isEmpty()) {
				try (RecordWriter writer = new RecordWriter(rest, header)) {
					for (long gtin : again) {
						writer.write(gtin, 0, 0);
					}
					while (left) {
						writer.write(reader.gtin, 0, 0);
						left = reader.next();
					}
					writer.finish();
				}
			}
		}
		if (Files.exists(rest)) {
			Files.move(rest, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} else {
			Files.delete(file);
		}
		logger.info("Feed line registry of {}: {} GTINs no longer held handled, {} products written, {} to try again",
				header.group(), handled, updated, again.size());
		return new Done(handled, updated);
	}

	/**
	 * @param handled GTINs taken from a file
	 * @param updated among them, products written
	 */
	private record Done(long handled, long updated) {
	}

	/**
	 * Takes the {@code expiresAt} away from the offers of a group on a page of products, and writes those it changed.
	 * Each product first takes its newer offer state still in the indexation queues, as the sweeps do: its update then
	 * waits for the queue to write it.
	 *
	 * @param again receives the products to try again: changed since they were read, or not read
	 * @return the products written
	 */
	private long unfollow(Header header, List<Long> page, long now, List<Long> again) throws IOException {
		AggregationLookup lookup = productRepository.multiGetForAggregation(page);
		again.addAll(lookup.failedIds());
		List<Product> products = new ArrayList<>(lookup.found().values());
		productRepository.applyNewerOfferStates(products);
		Predicate<AggregatedPrice> ofGroup = offer -> offer.getExpiresAt() != null && offer.getTimeStamp() != null
				&& offer.getTimeStamp() < header.first()
				&& header.group().equals(FeedKeys.datasourceConfigName(offer.getFeedKey()));
		List<ScriptedUpdate> updates = new ArrayList<>();
		for (Product product : products) {
			if (product.getPrice() == null) {
				continue;
			}
			long readVersion = product.getLastChange();
			// A queued state shares its prices with the product waiting in the queue: change copies
			AggregatedPrices prices = BatchOfferMerger.copyOf(product.getPrice());
			boolean changed = false;
			for (AggregatedPrices market : prices.everyMarket()) {
				changed |= unfollow(market.getOffers(), ofGroup);
				changed |= unfollow(market.getFeedOffers(), ofGroup);
			}
			if (changed) {
				product.setPrice(prices);
				priceAggregation.refreshPrices(product, now);
				Map<String, JsonData> params = new LinkedHashMap<>();
				params.put("lastChange", JsonData.of(readVersion));
				params.put("price", JsonData.of(product.getPrice()));
				params.put("offersCount", JsonData.of(product.getOffersCount()));
				updates.add(new ScriptedUpdate(String.valueOf(product.getId()), product.getVertical(),
						PriceExpirySweepService.UPDATE_SCRIPT, params));
			}
		}
		long updated = 0;
		if (!updates.isEmpty()) {
			for (BulkResponseItem item : productRepository.getIndexWriter().update(client, index, updates,
					PriceExpirySweepService.RETRY_ON_CONFLICT, Refresh.False)) {
				if (item.error() == null && !"noop".equals(item.result())) {
					updated++;
				} else if (item.status() != 404) {
					again.add(Long.valueOf(item.id()));
				}
			}
		}
		return updated;
	}

	/** Replaces the offers of the group by copies without {@code expiresAt}. @return whether one was */
	private static boolean unfollow(Set<AggregatedPrice> offers, Predicate<AggregatedPrice> ofGroup) {
		if (offers == null || offers.stream().noneMatch(ofGroup)) {
			return false;
		}
		Set<AggregatedPrice> kept = new HashSet<>();
		for (AggregatedPrice offer : offers) {
			if (ofGroup.test(offer)) {
				AggregatedPrice copy = new AggregatedPrice();
				BeanUtils.copyProperties(offer, copy);
				copy.setExpiresAt(null);
				kept.add(copy);
			} else {
				kept.add(offer);
			}
		}
		offers.clear();
		offers.addAll(kept);
		return true;
	}
}

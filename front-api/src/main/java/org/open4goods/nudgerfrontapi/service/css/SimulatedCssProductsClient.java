package org.open4goods.nudgerfrontapi.service.css;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.shopping.css.v1.CssProduct;
import com.google.shopping.css.v1.CssProductInput;
import com.google.shopping.css.v1.CssProductStatus;
import com.google.shopping.css.v1.ListCssProductsResponse;
import com.google.shopping.css.v1.ListQuotaGroupsResponse;

/**
 * Client that never calls the network (GOU-2081): records the calls, logs them, and can be told to fail for chosen
 * identifiers. Used by the tests and by {@code front.css.sync.simulated=true}. Its list holds the products given to
 * {@link #hold(CssProduct)}, then each inserted one, pending in its feed label, all on one page.
 */
public class SimulatedCssProductsClient implements CssProductsClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(SimulatedCssProductsClient.class);

    private final List<CssProductInput> inserted = Collections.synchronizedList(new ArrayList<>());
    private final List<String> deleted = Collections.synchronizedList(new ArrayList<>());
    private final Set<String> failing = Collections.synchronizedSet(new HashSet<>());
    private final List<CssProduct> held = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean failLists;

    @Override
    public void insert(CssProductInput input) {
        failIfRequested(input.getRawProvidedId());
        inserted.add(input);
        LOGGER.info("CSS simulated insert {}", input.getRawProvidedId());
    }

    @Override
    public void delete(String rawProvidedId, String contentLanguage, String feedLabel) {
        failIfRequested(rawProvidedId);
        deleted.add(rawProvidedId);
        LOGGER.info("CSS simulated delete {}", rawProvidedId);
    }

    @Override
    public ListCssProductsResponse listProducts(int pageSize, String pageToken) {
        failListsIfRequested();
        ListCssProductsResponse.Builder page = ListCssProductsResponse.newBuilder();
        synchronized (held) {
            page.addAllCssProducts(held);
        }
        for (CssProductInput input : inserted()) {
            page.addCssProducts(CssProduct.newBuilder().setRawProvidedId(input.getRawProvidedId())
                    .setContentLanguage(input.getContentLanguage()).setFeedLabel(input.getFeedLabel())
                    .setCssProductStatus(CssProductStatus.newBuilder().addDestinationStatuses(
                            CssProductStatus.DestinationStatus.newBuilder().addPendingCountries(input.getFeedLabel())))
                    .build());
        }
        LOGGER.info("CSS simulated products list: {} products", page.getCssProductsCount());
        return page.build();
    }

    @Override
    public ListQuotaGroupsResponse listQuotaGroups(String pageToken) {
        failListsIfRequested();
        return ListQuotaGroupsResponse.getDefaultInstance();
    }

    /**
     * @param product product returned by {@link #listProducts(int, String)}, as if Google held it
     */
    public void hold(CssProduct product) {
        held.add(product);
    }

    /**
     * @param fail true to make the reads ({@code listProducts}, {@code listQuotaGroups}) fail
     */
    public void failLists(boolean fail) {
        failLists = fail;
    }

    private void failListsIfRequested() {
        if (failLists) {
            throw new CssClientException("SIMULATED_FAILURE", "Simulated failure of a list", null);
        }
    }

    /**
     * @param rawProvidedId identifier whose calls fail until {@link #stopFailing()}
     */
    public void failFor(String rawProvidedId) {
        failing.add(rawProvidedId);
    }

    /** Stops every simulated failure. */
    public void stopFailing() {
        failing.clear();
    }

    /**
     * @return a copy of the inputs inserted so far
     */
    public List<CssProductInput> inserted() {
        synchronized (inserted) {
            return new ArrayList<>(inserted);
        }
    }

    /**
     * @return a copy of the identifiers deleted so far
     */
    public List<String> deleted() {
        synchronized (deleted) {
            return new ArrayList<>(deleted);
        }
    }

    private void failIfRequested(String rawProvidedId) {
        if (failing.contains(rawProvidedId)) {
            throw new CssClientException("SIMULATED_FAILURE", "Simulated failure for " + rawProvidedId, null);
        }
    }
}

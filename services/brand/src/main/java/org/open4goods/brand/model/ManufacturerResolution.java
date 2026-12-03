package org.open4goods.brand.model;

import java.util.List;

/**
 * Real manufacturer of a brand for one vertical, with its group.
 *
 * @param manufacturer the company building the brand's products in the vertical,
 *        never {@code null}; when its JSON could not be loaded, only its id and
 *        the referential company name are known
 * @param group the {@code parentCompanyId} company of the manufacturer, or
 *        {@code null} when the manufacturer declares no parent
 * @param categorySpecific true when the manufacturer comes from a
 *        {@code manufacturers} entry listing the vertical, false when it is the
 *        brand-wide {@code company-id} fallback
 * @param sources sources of the {@code manufacturers} entry, empty for the
 *        fallback
 */
public record ManufacturerResolution(Company manufacturer, Company group, boolean categorySpecific,
        List<SourcedReference> sources) {

    public ManufacturerResolution {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}

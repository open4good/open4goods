package org.open4goods.nudgerfrontapi.service;

import java.util.List;
import java.util.Objects;

import org.open4goods.model.priceevents.Event;
import org.open4goods.nudgerfrontapi.config.properties.PriceRestitutionProperties;
import org.open4goods.nudgerfrontapi.dto.event.CommercialEventDto;
import org.open4goods.model.localization.Edition;
import org.springframework.stereotype.Service;

/**
 * Service responsible for mapping configured commercial events to DTOs consumed
 * by the REST API.
 */
@Service
public class CommercialEventService {

    private final PriceRestitutionProperties priceRestitutionProperties;

    public CommercialEventService(PriceRestitutionProperties priceRestitutionProperties) {
        this.priceRestitutionProperties = priceRestitutionProperties;
    }

    /**
     * Retrieve the commercial events of an edition. They depend on the market:
     * the French ones are not those of another edition in French.
     *
     * @param edition edition of the site
     * @return commercial events converted to DTOs
     */
    public List<CommercialEventDto> commercialEvents(Edition edition) {
        return resolveEvents(edition).stream()
                .filter(Objects::nonNull)
                .map(this::toDto)
                .toList();
    }

    private List<Event> resolveEvents(Edition edition) {
        List<Event> events = edition.localiseForMarket(priceRestitutionProperties.getEvents());
        return events == null ? List.of() : events;
    }

    private CommercialEventDto toDto(Event event) {
        return new CommercialEventDto(event.getLabel(), event.getStartDate(), event.getEndDate());
    }
}

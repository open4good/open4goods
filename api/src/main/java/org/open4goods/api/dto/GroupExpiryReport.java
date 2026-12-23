package org.open4goods.api.dto;

import java.util.Map;

import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.FeedReadSweepService.GroupSweep;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * Measure of the expiry of offers by feed read for a group, served on {@code GET /feeds/expiry} (GOU-4803, GOU-4953).
 *
 * @param datasourceConfigName datasource configuration of the feeds of the group
 * @param incompletePasses     passes that made nothing expire, by cause, among the last passes the journal keeps
 * @param lastSweep            counters of its last sweep, written at the same level as the other fields; {@code null}
 *                             when none ended yet
 */
public record GroupExpiryReport(String datasourceConfigName, Map<PassIncompleteCause, Long> incompletePasses,
		@JsonUnwrapped @JsonIgnoreProperties("datasourceConfigName") GroupSweep lastSweep) {
}

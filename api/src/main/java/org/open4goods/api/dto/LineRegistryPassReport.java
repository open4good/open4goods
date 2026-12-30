package org.open4goods.api.dto;

import java.util.List;

/**
 * Measure of one run of the feed line registry for a group (GOU-5704, ADR 0030), served on
 * {@code GET /feeds/line-registry} and logged at each commit. A run is the reads of a group by one feed pass, or one
 * read outside a pass. Lines are counted by distinct fingerprint of a GTIN: two identical lines of a GTIN count once.
 *
 * @param datasourceConfigName datasource configuration of the group
 * @param datasourceName       name of its datasource
 * @param runId                start of the pass, or of the read outside a pass (epoch ms)
 * @param kind                 {@code PASS_COMPLETE}, {@code PASS_INCOMPLETE} or {@code OFF_PASS}
 * @param committedAt          date of the commit (epoch ms)
 * @param afterRestart         the run went on after a stop of the api: its counters of reads and refused lines only
 *                             cover the reads since
 * @param startedFrom          state the run was compared to: {@code state}, else why there was none ({@code missing},
 *                             {@code checksum}, {@code version 0}...)
 * @param files                feed files read
 * @param filesNotReimported   among them, files whose network import date is the one of their previous OK read
 * @param linesRefused         lines refused at the read, never in the registry
 * @param linesWithoutGtin     lines sent without a valid GTIN, never in the registry
 * @param lines                lines recorded
 * @param gtins                GTINs of these lines
 * @param identical            lines whose fingerprint is in the state
 * @param changed              lines whose GTIN has, in the state, a fingerprint the run did not see
 * @param added                lines of a GTIN with more fingerprints than in the state
 * @param absent               entries of the state not seen by the run, not counted outside a pass
 * @param removed              entries of the state removed by the commit
 * @param keptAbsent           entries not seen but kept, last seen less than 48 h before (incomplete pass)
 * @param entries              entries of the new state
 * @param linesInCategory      lines of a product in one of our categories, {@code null} when unknown
 * @param identicalInCategory  identical lines of a product in one of our categories, {@code null} when unknown
 * @param multiLineGtins       GTINs with several lines, in this run or in the state
 * @param multiLineLines       lines of these GTINs
 * @param multiLinePartlyChanged among them, GTINs with an identical line and a changed, new or absent one
 * @param otherGroupGtins      GTINs also in the state of another group of the same datasource
 * @param otherGroupLines      lines of these GTINs in this run
 * @param otherGroupChanged    among them, GTINs with a changed, new or absent line in this group
 * @param sampledGtins         GTINs of the sample of lines kept to compare columns
 * @param sampledChanged       sampled GTINs with one line, changed since the previous sample
 * @param changedColumns       columns that differ most in those lines, most frequent first
 * @param fingerprintMs        time spent computing fingerprints, by the workers
 * @param observationMs        time spent recording the lines, by the workers
 * @param commitMs             time spent sorting and merging at the commit
 * @param stateBytes           size of the file of the new state
 */
public record LineRegistryPassReport(String datasourceConfigName, String datasourceName, long runId, String kind,
		long committedAt, boolean afterRestart, String startedFrom, long files, long filesNotReimported, long linesRefused,
		long linesWithoutGtin, long lines, long gtins, long identical, long changed, long added, long absent, long removed,
		long keptAbsent, long entries, Long linesInCategory, Long identicalInCategory, long multiLineGtins,
		long multiLineLines, long multiLinePartlyChanged, long otherGroupGtins, long otherGroupLines,
		long otherGroupChanged, long sampledGtins, long sampledChanged, List<ColumnChange> changedColumns,
		long fingerprintMs, long observationMs, long commitMs, long stateBytes) {

	/**
	 * A column that differs between two reads of the same sampled line.
	 *
	 * @param column name of the column
	 * @param lines  sampled lines where it differs
	 */
	public record ColumnChange(String column, long lines) {
	}
}

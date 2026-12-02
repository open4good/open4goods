package org.open4goods.api.services.reference;

import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.ReferenceDatasetProvider;

/** Reference source of the projection tests: no download, records set by the test. */
class TestReferenceProvider implements ReferenceDatasetProvider {

	static final String ID = "fr-indice-durabilite";

	List<ReferenceRecord> records = List.of();
	int reads;

	static ReferenceRecord record(String id, String gtin, String vertical, String durabilityIndex) {
		return new ReferenceRecord(id, gtin == null ? Set.of() : Set.of(gtin), "ACME", Set.of("WM-" + id), vertical,
				Map.of("DURABILITY_INDEX", durabilityIndex), Map.of(), "https://example.org/" + id,
				Instant.parse("2026-11-30T00:00:00Z"), RecordState.ACTIVE);
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public List<URI> resolveDownloadUrls() {
		return List.of();
	}

	@Override
	public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) {
		reads++;
		return records.stream().peek(record -> report.lineRead());
	}
}

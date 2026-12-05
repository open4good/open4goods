package org.open4goods.model.util;

import org.springframework.data.elasticsearch.core.query.FetchSourceFilter;

/**
 * The only factory of Elasticsearch source projections, shared by the product repository and the EPREL service.
 *
 * <p>{@code fetchSource} is left unset: Spring Data Elasticsearch sends {@code "_source": true} as soon as it is set
 * and drops the includes and the excludes, so the whole document was read (GOU-2956, GOU-2960).
 * {@code SourceFilterFactoryGuardTest} fails when a projection is built anywhere else.
 */
public final class SourceFilters {

	private SourceFilters() {
	}

	/**
	 * Builds a validated source projection.
	 *
	 * @param includes fields to include, or {@code null}
	 * @param excludes fields to exclude, or {@code null}
	 * @return the projection, with {@code fetchSource} unset
	 * @throws IllegalArgumentException when no field is given, or a path is blank, has a wildcard or {@code ..}
	 */
	public static FetchSourceFilter projection(String[] includes, String[] excludes) {
		validatePaths(includes);
		validatePaths(excludes);
		String[] fields = emptyToNull(includes);
		String[] omitted = emptyToNull(excludes);
		if (fields == null && omitted == null) {
			throw new IllegalArgumentException("A projection needs at least one field");
		}
		return new FetchSourceFilter(null, fields, omitted);
	}

	/**
	 * @param paths source paths, or {@code null}
	 * @return true when there is no path
	 */
	public static boolean isEmpty(String[] paths) {
		return paths == null || paths.length == 0;
	}

	private static String[] emptyToNull(String[] values) {
		return isEmpty(values) ? null : values.clone();
	}

	private static void validatePaths(String[] paths) {
		if (paths == null) {
			return;
		}
		for (String path : paths) {
			if (path == null || path.isBlank() || path.contains("*") || path.contains("..")) {
				throw new IllegalArgumentException("Invalid source filter path: " + path);
			}
		}
	}
}

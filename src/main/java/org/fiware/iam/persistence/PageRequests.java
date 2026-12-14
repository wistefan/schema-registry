package org.fiware.iam.persistence;

import io.micronaut.data.model.Pageable;
import io.micronaut.data.model.Sort;

/** Deterministic sort orders for the paged finders and the EBSI page-number mapping. */
public final class PageRequests {

	/** Schema list order; {@code id} breaks ties between equal timestamps. */
	public static final Sort SCHEMA_ORDER = Sort.of(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
	/** Revision list order. */
	public static final Sort REVISION_ORDER = Sort.of(Sort.Order.asc("revisionNumber"));
	/** Metadata list order, i.e. insertion order. */
	public static final Sort METADATA_ORDER = Sort.of(Sort.Order.asc("pk"));

	private static final int FIRST_EBSI_PAGE = 1;

	private PageRequests() {
	}

	/** Maps EBSI's 1-based {@code page[after]} to a 0-based {@link Pageable}. */
	public static Pageable ebsiPage(int pageAfter, int pageSize, Sort sort) {
		return Pageable.from(pageAfter - FIRST_EBSI_PAGE, pageSize, sort);
	}
}

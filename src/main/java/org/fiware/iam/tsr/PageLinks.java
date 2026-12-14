package org.fiware.iam.tsr;

import org.fiware.iam.tsr.model.Links;

/**
 * EBSI paging envelope of one collection page. As on EBSI, all links are always present, {@code prev}/{@code next}
 * are clamped to the first and last page, and an empty collection has a single page 1.
 */
public record PageLinks(String self, Links links, long total, int pageSize) {

	/** EBSI's first page number. */
	public static final int FIRST_PAGE = 1;
	// Brackets stay literal, matching the URLs EBSI returns.
	private static final String PAGE_QUERY = "?page[after]=%d&page[size]=%d";

	/** Envelope for page {@code pageAfter} (1-based) of {@code total} items below {@code collectionUrl}. */
	public static PageLinks of(String collectionUrl, int pageAfter, int pageSize, long total) {
		int lastPage = lastPage(total, pageSize);
		Links links = new Links(
				pageUrl(collectionUrl, FIRST_PAGE, pageSize),
				pageUrl(collectionUrl, Math.clamp((long) pageAfter - 1, FIRST_PAGE, lastPage), pageSize),
				pageUrl(collectionUrl, Math.clamp((long) pageAfter + 1, FIRST_PAGE, lastPage), pageSize),
				pageUrl(collectionUrl, lastPage, pageSize));
		return new PageLinks(pageUrl(collectionUrl, pageAfter, pageSize), links, total, pageSize);
	}

	private static int lastPage(long total, int pageSize) {
		return Math.clamp(Math.ceilDiv(total, pageSize), FIRST_PAGE, Integer.MAX_VALUE);
	}

	private static String pageUrl(String collectionUrl, int page, int pageSize) {
		return collectionUrl + PAGE_QUERY.formatted(page, pageSize);
	}
}

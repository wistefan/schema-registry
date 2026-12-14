package org.fiware.iam.tsr;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.fiware.iam.tsr.model.Links;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PageLinksTest {

	private static final String COLLECTION = "https://tsr.example.org/trusted-schemas-registry/v3/schemas";
	private static final int PAGE_SIZE = 10;

	@ParameterizedTest(name = "page {0} of {1} items -> self {2}, prev {3}, next {4}, last {5}")
	@CsvSource({
			// first, middle and last page
			"1,          25, 1,          1, 2, 3",
			"2,          25, 2,          1, 3, 3",
			"3,          25, 3,          2, 3, 3",
			// total is an exact multiple of the page size
			"2,          20, 2,          1, 2, 2",
			// single page
			"1,          7,  1,          1, 1, 1",
			// empty collection still links to page 1
			"1,          0,  1,          1, 1, 1",
			// past the last page: prev/next clamp to it
			"5,          25, 5,          3, 3, 3",
			"2147483647, 0,  2147483647, 1, 1, 1"})
	void linksAreClampedToExistingPages(int pageAfter, long total, int self, int prev, int next, int last) {
		PageLinks paging = PageLinks.of(COLLECTION, pageAfter, PAGE_SIZE, total);

		assertEquals(url(self), paging.self());
		assertEquals(new Links(url(PageLinks.FIRST_PAGE), url(prev), url(next), url(last)), paging.links());
		assertEquals(total, paging.total());
		assertEquals(PAGE_SIZE, paging.pageSize());
	}

	private static String url(int page) {
		return COLLECTION + "?page[after]=" + page + "&page[size]=" + PAGE_SIZE;
	}
}

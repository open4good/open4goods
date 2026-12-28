package org.open4goods.api.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.api.services.store.DataFragmentStoreService;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.model.datafragment.DataFragment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * A fragment pushed by a crawler does not come from a feed (GOU-4802): a feed key in its body is dropped before the
 * fragment is queued, so that it cannot add a key to {@code price.offerFeedKeys}.
 */
@ExtendWith(MockitoExtension.class)
class IndexationControllerTest {

	@Mock
	private DataFragmentStoreService storeService;

	@Test
	void aPushedFragmentLosesTheFeedKeyAndImportDateOfItsBody() throws Exception {
		MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new IndexationController(storeService)).build();

		mockMvc.perform(post(UrlConstants.API_INDEXATION_ENDPOINT).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"url": "https://shop.example.org/p/1", "datasourceName": "shop.example.org",
						 "feedKey": "shop.yml | https://feeds.example.org #0123456789ab",
						 "importedAt": 123, "offPassReadStartedAt": 123}"""))
				.andExpect(status().isOk());

		ArgumentCaptor<DataFragment> queued = ArgumentCaptor.forClass(DataFragment.class);
		verify(storeService).queueDataFragment(queued.capture());
		assertThat(queued.getValue().getUrl()).as("the body is read").isEqualTo("https://shop.example.org/p/1");
		assertThat(queued.getValue().getFeedKey()).isNull();
		assertThat(queued.getValue().getImportedAt()).isNull();
		assertThat(queued.getValue().getOffPassReadStartedAt()).isNull();
	}
}

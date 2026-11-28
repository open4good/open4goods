package org.open4goods.services.productrepository.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Integration coverage of {@link QuestionRepository} against a real Elasticsearch: mapping, lookups by tracking
 * token and by slug, the daily IP count, the similarity search limited to published pages, and optimistic locking.
 */
@Testcontainers
class QuestionRepositoryIT {

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	static ElasticsearchOperations operations;

	QuestionRepository repository;

	@BeforeAll
	static void connect() {
		ClientConfiguration clientConfiguration = ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress()).build();
		ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
		operations = new ElasticsearchTemplate(client);
	}

	@AfterEach
	void cleanUp() {
		operations.indexOps(QuestionRequest.class).delete();
	}

	private QuestionRepository repo() {
		return new QuestionRepository(operations);
	}

	private static QuestionRequest request(String id, QuestionStatus status, String reformulation, String ipHash, long createdAt) {
		QuestionRequest r = new QuestionRequest();
		r.setId(id);
		r.setTrackingToken("token-" + id);
		r.setVerticalId("lave-linge");
		r.setQuestion("texte prive " + id);
		r.setReformulation(reformulation);
		r.setArticleTitle(reformulation);
		r.setSlug("slug-" + id);
		r.setStatus(status);
		r.setIpHash(ipHash);
		r.setCreatedAt(createdAt);
		r.setUpdatedAt(createdAt);
		return r;
	}

	@Test
	void emptyIndex_answersEmptyNeverFails() {
		QuestionRepository repo = repo();
		assertThat(repo.findByTrackingToken("x")).isEmpty();
		assertThat(repo.findById("x")).isEmpty();
		assertThat(repo.countByIpSince("h", 0)).isZero();
		assertThat(repo.findSimilarPublished("lave linge", 5)).isEmpty();
		assertThat(repo.findByStatus(QuestionStatus.PUBLISHED, null, 0, 10)).isEmpty();
	}

	@Test
	void lookups_byTokenAndPublishedSlug() {
		QuestionRepository repo = repo();
		repo.save(request("a", QuestionStatus.PUBLISHED, "Quel lave-linge economique ?", "h1", 1000));
		repo.save(request("b", QuestionStatus.AWAITING_REVIEW, "Quel sèche-linge ?", "h1", 2000));

		assertThat(repo.findByTrackingToken("token-b")).get().extracting(QuestionRequest::getId).isEqualTo("b");
		assertThat(repo.findPublished("lave-linge", "slug-a")).isPresent();
		assertThat(repo.findPublished("lave-linge", "slug-b")).as("not published").isEmpty();
		assertThat(repo.findByStatus(QuestionStatus.AWAITING_REVIEW, null, 0, 10)).hasSize(1);
		assertThat(repo.countByStatus(QuestionStatus.PUBLISHED, "lave-linge")).isEqualTo(1);
		assertThat(repo.countByStatus(QuestionStatus.PUBLISHED, "autre")).isZero();
	}

	@Test
	void countByIpSince_countsOnlyTheIpAndTheWindow() {
		QuestionRepository repo = repo();
		repo.save(request("a", QuestionStatus.REJECTED, "q1", "h1", 1000));
		repo.save(request("b", QuestionStatus.SUBMITTED, "q2", "h1", 5000));
		repo.save(request("c", QuestionStatus.SUBMITTED, "q3", "h2", 5000));

		assertThat(repo.countByIpSince("h1", 0)).isEqualTo(2);
		assertThat(repo.countByIpSince("h1", 2000)).isEqualTo(1);
		assertThat(repo.countByIpSince("h2", 0)).isEqualTo(1);
	}

	@Test
	void similar_onlyPublished_neverOnThePrivateQuestion() {
		QuestionRepository repo = repo();
		repo.save(request("a", QuestionStatus.PUBLISHED, "Quel lave-linge choisir pour une famille ?", "h1", 1));
		repo.save(request("b", QuestionStatus.AWAITING_REVIEW, "Quel lave-linge choisir pour un studio ?", "h1", 2));
		QuestionRequest priv = request("c", QuestionStatus.PUBLISHED, "Un aspirateur robot", "h1", 3);
		priv.setQuestion("lave-linge secret");
		repo.save(priv);

		List<QuestionRequest> found = repo.findSimilarPublished("lave-linge famille", 5);

		assertThat(found).extracting(QuestionRequest::getId).containsExactly("a");
	}

	@Test
	void save_staleVersionIsRefused() {
		QuestionRepository repo = repo();
		QuestionRequest saved = repo.save(request("a", QuestionStatus.SUBMITTED, "q", "h", 1));
		QuestionRequest first = repo.findById("a").orElseThrow();
		QuestionRequest second = repo.findById("a").orElseThrow();
		first.setStatus(QuestionStatus.GRILL_READY);
		repo.save(first);
		second.setStatus(QuestionStatus.REJECTED);

		assertThat(saved.getSeqNoPrimaryTerm()).isNotNull();
		assertThatThrownBy(() -> repo.save(second)).isInstanceOf(OptimisticLockingFailureException.class);
	}
}

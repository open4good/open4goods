package org.open4goods.api.services;

import java.time.Instant;

import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.FeedReadJournalService.PassResume;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/**
 * Resumes the full feed pass cut by a stop of the api (GOU-5539): at startup, the feeds it had not finished are queued
 * again with its original start, instead of waiting for the pass of the next night. What is finished is decided by
 * {@link FeedReadJournalService#resumeFullPass}.
 */
public class FeedPassResumeService {

	private static final Logger logger = LoggerFactory.getLogger(FeedPassResumeService.class);

	private final FeedIndexingProperties.ResumePass settings;
	private final FeedService feedService;
	private final FeedIndexingService feedIndexingService;
	private final FeedReadJournalService journal;
	private final boolean settling;
	private final boolean frozenForReindex;

	/**
	 * @param settling         true when the feed reads get settled ({@code api.offer-expiry.by-feed-read} not off)
	 * @param frozenForReindex true during a clean reindex of the global index: nothing is resumed
	 */
	public FeedPassResumeService(FeedIndexingProperties.ResumePass settings, FeedService feedService,
			FeedIndexingService feedIndexingService, FeedReadJournalService journal, boolean settling,
			boolean frozenForReindex) {
		this.settings = settings;
		this.feedService = feedService;
		this.feedIndexingService = feedIndexingService;
		this.journal = journal;
		this.settling = settling;
		this.frozenForReindex = frozenForReindex;
	}

	/** Off the startup thread: the feed lists of the networks are downloaded. */
	@EventListener(ApplicationReadyEvent.class)
	public void resumeAtStartup() {
		if (settings.isEnabled()) {
			Thread.ofPlatform().daemon().name("feed-pass-resume").start(this::resume);
		}
	}

	/**
	 * Queues what the last full pass had not finished. Logs one WARN, the level beta and prod keep, without any feed URL.
	 */
	void resume() {
		if (!settings.isEnabled()) {
			return;
		}
		try {
			String refusal = frozenForReindex ? "clean reindex of the global index in progress"
					: journal.resumeRefusal(settings.getMaxAge(), settings.getMaxResumes(), settling);
			// Checked again with the feed list: its download leaves time for a newer pass to start
			PassResume resume = refusal != null ? null : journal.resumeFullPass(feedService.getFeedsUrl(null),
					settings.getMaxAge(), settings.getMaxResumes(), settling);
			if (resume == null || resume.refusal() != null) {
				logger.warn("Feed pass not resumed: {}", resume == null ? refusal : resume.refusal());
				return;
			}
			queue(resume);
		} catch (RuntimeException e) {
			logger.error("The feed pass could not be resumed, its other feeds wait for the next pass", e);
		}
	}

	private void queue(PassResume resume) {
		int queued = 0;
		for (DataSourceProperties datasource : resume.toQueue()) {
			String group = datasource.getDatasourceConfigName();
			if (!journal.newerPassThan(resume.startedAt())
					&& feedIndexingService.start(datasource, group, resume.startedAt())) {
				queued += (int) FeedReadJournalService.feedKeys(datasource).stream().filter(resume.feedKeys()::contains).count();
			} else {
				// Already queued by hand, newer pass or api stopping: this pass does not read it
				journal.passIncomplete(group, resume.startedAt(), PassIncompleteCause.RESTART);
			}
		}
		logger.warn("Feed pass resumed: started at {}, resume {} of {}, {} feeds finished before the stop, {} put back in "
				+ "the queue, {} not accepted by the queue, {} absent from the feed list",
				Instant.ofEpochMilli(resume.startedAt()), resume.resume(), settings.getMaxResumes(), resume.finished(),
				queued, resume.feedKeys().size() - queued, resume.absent());
	}
}

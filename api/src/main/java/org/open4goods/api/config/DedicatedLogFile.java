package org.open4goods.api.config;

import java.io.File;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy;
import ch.qos.logback.core.util.FileSize;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Adds a dedicated, append-only rolling file to one logger (GOU-2174, GOU-3418), so that its lines survive api
 * restarts (nohup-api.log is overwritten and only one previous copy is kept).
 *
 * <p>The appender is added programmatically, next to the existing ones: the logger stays additive, so the lines are
 * still written to the console (captured by nohup), and the Spring Boot logging configuration is not replaced. The
 * logger level is not changed here: it is set in {@code application.yml}. Rotation: {@code 10 MB} per file, 10 files
 * kept, 100 MB at most.</p>
 */
abstract class DedicatedLogFile {

	private static final Logger LOGGER = LoggerFactory.getLogger(DedicatedLogFile.class);

	private static final String DEFAULT_BETA_PROD_LOG_DIR = "/opt/open4goods/logs";

	private final String loggerName;
	private final String appenderName;
	private final String fileName;
	private final String configuredFile;
	private final String loggingPath;
	private final String loggingFileName;
	private RollingFileAppender<ILoggingEvent> appender;

	/**
	 * @param loggerName      the logger receiving the appender
	 * @param appenderName    the appender name
	 * @param fileName        the file name, used when no file is configured
	 * @param configuredFile  the configured file, blank for none
	 * @param loggingPath     {@code logging.file.path}, blank for none
	 * @param loggingFileName {@code logging.file.name}, blank for none
	 */
	DedicatedLogFile(String loggerName, String appenderName, String fileName, String configuredFile,
			String loggingPath, String loggingFileName) {
		this.loggerName = loggerName;
		this.appenderName = appenderName;
		this.fileName = fileName;
		this.configuredFile = configuredFile;
		this.loggingPath = loggingPath;
		this.loggingFileName = loggingFileName;
	}

	/**
	 * @return the file to write, or {@code null} when none applies (dev, tests): the configured one, else the file
	 *         name in {@code logging.file.path}, next to {@code logging.file.name}, or in {@code /opt/open4goods/logs}
	 *         when this directory exists.
	 */
	String resolveFile() {
		if (!configuredFile.isBlank()) {
			return configuredFile;
		}
		if (!loggingPath.isBlank()) {
			return new File(loggingPath, fileName).getPath();
		}
		if (!loggingFileName.isBlank() && new File(loggingFileName).getParentFile() != null) {
			return new File(new File(loggingFileName).getParentFile(), fileName).getPath();
		}
		if (new File(DEFAULT_BETA_PROD_LOG_DIR).isDirectory()) {
			return new File(DEFAULT_BETA_PROD_LOG_DIR, fileName).getPath();
		}
		return null;
	}

	@PostConstruct
	void start() {
		String file = resolveFile();
		if (file == null || !(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
			return;
		}
		try {
			PatternLayoutEncoder encoder = new PatternLayoutEncoder();
			encoder.setContext(context);
			encoder.setPattern("%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %5p [%t] %logger{36} : %m%n");
			encoder.setCharset(StandardCharsets.UTF_8);
			encoder.start();

			RollingFileAppender<ILoggingEvent> rolling = new RollingFileAppender<>();
			rolling.setContext(context);
			rolling.setName(appenderName);
			rolling.setFile(file);
			rolling.setAppend(true);
			rolling.setEncoder(encoder);

			SizeAndTimeBasedRollingPolicy<ILoggingEvent> policy = new SizeAndTimeBasedRollingPolicy<>();
			policy.setContext(context);
			policy.setParent(rolling);
			policy.setFileNamePattern(file + ".%d{yyyy-MM-dd}.%i.gz");
			policy.setMaxFileSize(FileSize.valueOf("10MB"));
			policy.setMaxHistory(10);
			policy.setTotalSizeCap(FileSize.valueOf("100MB"));
			policy.start();
			rolling.setRollingPolicy(policy);
			rolling.start();

			((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(loggerName)).addAppender(rolling);
			appender = rolling;
			LOGGER.info("Logger {} is also written to {}", loggerName, file);
		} catch (RuntimeException e) {
			LOGGER.warn("Cannot write the log file {} of {}: {}", file, loggerName, e.getMessage());
		}
	}

	@PreDestroy
	void stop() {
		if (appender != null) {
			((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(loggerName)).detachAppender(appender);
			appender.stop();
			appender = null;
		}
	}
}

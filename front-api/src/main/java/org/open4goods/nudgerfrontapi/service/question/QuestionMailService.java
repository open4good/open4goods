package org.open4goods.nudgerfrontapi.service.question;

import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.config.properties.ContactProperties;
import org.open4goods.nudgerfrontapi.service.ContactMailService;
import org.open4goods.nudgerfrontapi.service.EditionTexts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sends the one-off notification of a visitor question (approval or refusal) through the existing SMTP
 * ({@link ContactMailService}). The recipient address is never logged.
 */
@Service
public class QuestionMailService {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionMailService.class);

    private final ContactMailService contactMailService;
    private final ContactProperties contactProperties;

    /**
     * @param contactMailService SMTP wrapper
     * @param contactProperties  provides the sender address
     */
    public QuestionMailService(ContactMailService contactMailService, ContactProperties contactProperties) {
        this.contactMailService = contactMailService;
        this.contactProperties = contactProperties;
    }

    /**
     * Tells the visitor that the page is published.
     *
     * @param to      visitor address
     * @param pageUrl absolute URL of the page
     * @param edition edition where the question was asked
     * @return {@code true} when the message was sent, {@code false} when it was not or has no text in the edition
     */
    public boolean sendPublished(String to, String pageUrl, Edition edition) {
        return send(to, EditionTexts.text(edition, "question.published.subject"),
                EditionTexts.text(edition, "question.published.body", pageUrl));
    }

    /**
     * Tells the visitor that the question was refused.
     *
     * @param to      visitor address
     * @param reason  editor reason
     * @param edition edition where the question was asked
     * @return {@code true} when the message was sent, {@code false} when it was not or has no text in the edition
     */
    public boolean sendRejected(String to, String reason, Edition edition) {
        return send(to, EditionTexts.text(edition, "question.rejected.subject"),
                EditionTexts.text(edition, "question.rejected.body", reason));
    }

    private boolean send(String to, String subject, String body) {
        if (subject == null || body == null) {
            LOGGER.warn("Question notification email not sent: no text in the edition");
            return false;
        }
        try {
            contactMailService.send(to, body, subject, contactProperties.getEmail());
            return true;
        } catch (Exception e) {
            // The address is deleted anyway: log the failure class only, never the address or the text.
            LOGGER.warn("Question notification email not sent: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}

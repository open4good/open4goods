package org.open4goods.nudgerfrontapi.service.question;

import org.open4goods.nudgerfrontapi.config.properties.ContactProperties;
import org.open4goods.nudgerfrontapi.service.ContactMailService;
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
     * @param to         visitor address
     * @param pageUrl absolute URL of the page
     * @return {@code true} when the message was sent
     */
    public boolean sendPublished(String to, String pageUrl) {
        String body = "Bonjour,\n\nvotre question a été validée par l'équipe Nudger et la réponse est publiée :\n"
                + pageUrl + "\n\nMerci de votre contribution.\nL'équipe Nudger\n\n"
                + "Cette adresse n'est plus conservée.";
        return send(to, "Nudger : votre question est publiée", body);
    }

    /**
     * Tells the visitor that the question was refused.
     *
     * @param to     visitor address
     * @param reason editor reason
     * @return {@code true} when the message was sent
     */
    public boolean sendRejected(String to, String reason) {
        String body = "Bonjour,\n\nvotre question n'a pas pu être publiée sur Nudger.\n\nMotif : " + reason
                + "\n\nMerci de votre intérêt.\nL'équipe Nudger\n\nCette adresse n'est plus conservée.";
        return send(to, "Nudger : votre question n'a pas été retenue", body);
    }

    private boolean send(String to, String subject, String body) {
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

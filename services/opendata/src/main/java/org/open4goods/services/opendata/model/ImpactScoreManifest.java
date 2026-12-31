package org.open4goods.services.opendata.model;

/**
 * What a dataset manifest says of the ImpactScore its file holds (GOU-5828): only for an impact dataset whose vertical is
 * in version 3 of the methodology. Every row of the file with an ImpactScore carries these revisions.
 *
 * @param methodologyVersion  version of the methodology of the vertical
 * @param methodologyRevision fingerprint of the methodology: version, weights, value tables
 * @param scaleRevision       fingerprint of the frozen scale: bounds, low values, "not applicable" rules, thresholds
 * @param unexplainedScores   rated products whose row holds no ImpactScore, because the published scale does not give
 *                            the score they store; close to 0 after a batch
 */
public record ImpactScoreManifest(int methodologyVersion, String methodologyRevision, String scaleRevision,
        long unexplainedScores) {
}

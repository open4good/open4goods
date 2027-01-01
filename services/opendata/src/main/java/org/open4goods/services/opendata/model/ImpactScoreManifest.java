package org.open4goods.services.opendata.model;

/**
 * What a dataset manifest says of the ImpactScore its file holds (GOU-5828): only for an impact dataset whose vertical is
 * in version 3 of the methodology. Every row of the file with an ImpactScore carries these revisions.
 *
 * @param methodologyVersion  version of the methodology of the vertical
 * @param methodologyRevision fingerprint of the methodology: version, weights, value tables
 * @param scaleRevision       fingerprint of the frozen scale: bounds, low values, "not applicable" rules, thresholds
 * @param publishedScores     rows that hold an ImpactScore
 * @param unexplainedScores   rated products with offers whose row holds no ImpactScore, because the methodology and the
 *                            scale above do not give the score they store: another version, other weights, another
 *                            scale, or an attribute changed since the batch. 0 right after a batch. A rated product
 *                            without offers is not counted: no batch scores it again
 * @param scaleFile           public object name of the scale file of the dataset ({@link ImpactScaleFile}), published
 *                            by the same pass
 */
public record ImpactScoreManifest(int methodologyVersion, String methodologyRevision, String scaleRevision,
        long publishedScores, long unexplainedScores, String scaleFile) {

    /**
     * @param name public object name of the scale file
     * @return this manifest with that name
     */
    public ImpactScoreManifest withScaleFile(String name) {
        return new ImpactScoreManifest(methodologyVersion, methodologyRevision, scaleRevision, publishedScores,
                unexplainedScores, name);
    }
}

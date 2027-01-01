package org.open4goods.services.opendata.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What a dataset manifest says of the ImpactScore its file holds (GOU-5828): only for an impact dataset whose vertical is
 * in version 3 of the methodology. Every row of the file with an ImpactScore carries these revisions.
 *
 * @param methodologyVersion  version of the methodology of the vertical
 * @param methodologyRevision fingerprint of the methodology: version, weights, value tables
 * @param scaleRevision       fingerprint of the frozen scale: bounds, low values, "not applicable" rules, thresholds
 * @param publishedScores     rows that hold an ImpactScore
 * @param unexplainedScores   rated products whose row holds no ImpactScore, because the methodology and the scale
 *                            above do not give the score they store: another version, other weights, another scale,
 *                            or an attribute changed since the batch. 0 right after a batch. Counted: the products
 *                            the next batch scores again, so those with offers, and those without offers only when
 *                            the batch of the vertical scores them too; otherwise such a product keeps its score for
 *                            good and is not counted
 * @param scaleFile           public object name of the scale file of the dataset ({@link ImpactScaleFile}), published
 *                            by the same pass
 * @param withoutOffers       only when the batch of the vertical scores the products without offers too: their part of
 *                            the two counts. The file then holds more scores than ranked products
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ImpactScoreManifest(int methodologyVersion, String methodologyRevision, String scaleRevision,
        long publishedScores, long unexplainedScores, String scaleFile, WithoutOffers withoutOffers) {

    /**
     * The part of the two counts above that comes from the products without offers when the dataset is written. One
     * that lost its offers since the batch is counted here and keeps its rank until the next batch.
     *
     * @param publishedScores   rows of products without offers that hold an ImpactScore
     * @param unexplainedScores rated products without offers whose row holds no ImpactScore
     */
    public record WithoutOffers(long publishedScores, long unexplainedScores) {
    }

    /** The manifest of a vertical whose batch scores the products with offers only. */
    public ImpactScoreManifest(int methodologyVersion, String methodologyRevision, String scaleRevision,
            long publishedScores, long unexplainedScores, String scaleFile) {
        this(methodologyVersion, methodologyRevision, scaleRevision, publishedScores, unexplainedScores, scaleFile, null);
    }

    /**
     * @param name public object name of the scale file
     * @return this manifest with that name
     */
    public ImpactScoreManifest withScaleFile(String name) {
        return new ImpactScoreManifest(methodologyVersion, methodologyRevision, scaleRevision, publishedScores,
                unexplainedScores, name, withoutOffers);
    }
}

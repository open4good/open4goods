package org.open4goods.brand.config;

/**
 * Configuration for {@link org.open4goods.brand.service.BrandService}: where the
 * brand/company referential is fetched from and how often the local cache is
 * refreshed. Defaults point at the public {@code open4good/brands-company-mapping}
 * repository. The referential is loaded through {@code RemoteFileCachingService}
 * so a transient GitHub outage does not break application startup.
 */
public class BrandServiceProperties {

    private String referentialUrl =
            "https://raw.githubusercontent.com/open4good/brands-company-mapping/refs/heads/main/brands-company-mapping.json";

    private String companyUrlTemplate =
            "https://raw.githubusercontent.com/open4good/brands-company-mapping/refs/heads/main/brands/{id}.json";

    private int refreshInDays = 1;

    private final Recalls recalls = new Recalls();

    /**
     * @param companyId the company identifier
     * @return the resolved per-company JSON URL
     */
    public String companyUrl(String companyId) {
        return companyUrlTemplate.replace("{id}", companyId);
    }

    public String getReferentialUrl() {
        return referentialUrl;
    }

    public void setReferentialUrl(String referentialUrl) {
        this.referentialUrl = referentialUrl;
    }

    public String getCompanyUrlTemplate() {
        return companyUrlTemplate;
    }

    public void setCompanyUrlTemplate(String companyUrlTemplate) {
        this.companyUrlTemplate = companyUrlTemplate;
    }

    public int getRefreshInDays() {
        return refreshInDays;
    }

    public void setRefreshInDays(int refreshInDays) {
        this.refreshInDays = refreshInDays;
    }

    public Recalls getRecalls() {
        return recalls;
    }

    /**
     * Product recalls read by {@link org.open4goods.brand.service.BrandRecallService}.
     * The default URL exports, as JSON, the RappelConso dataset of
     * data.economie.gouv.fr ({@code rappelconso-v2-gtin-espaces}, Licence Ouverte 2.0),
     * restricted to the fields used and to non-food recalls (Nudger lists no food).
     */
    public static class Recalls {

        private String rappelConsoUrl =
                "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/rappelconso-v2-gtin-espaces/exports/json"
                        + "?select=numero_fiche,date_publication,marque_produit,libelle,categorie_produit,"
                        + "risques_encourus,lien_vers_la_fiche_rappel"
                        + "&where=categorie_produit%20!%3D%20%22alimentation%22";

        private int refreshInDays = 1;

        public String getRappelConsoUrl() {
            return rappelConsoUrl;
        }

        public void setRappelConsoUrl(String rappelConsoUrl) {
            this.rappelConsoUrl = rappelConsoUrl;
        }

        public int getRefreshInDays() {
            return refreshInDays;
        }

        public void setRefreshInDays(int refreshInDays) {
            this.refreshInDays = refreshInDays;
        }
    }
}

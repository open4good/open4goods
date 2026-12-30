package org.open4goods.services.referencedatasets.config.yml;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings of one reference source, bound from {@code reference-datasets.<id>.*}.
 */
public class ReferenceSourceProperties {

    /** Default {@link #minRowsRatio}: a run losing more than 20 % of its rows stops. */
    public static final double DEFAULT_MIN_ROWS_RATIO = 0.8;

    /** Default {@link #maxCreatedPerRun}. */
    public static final int DEFAULT_MAX_CREATED_PER_RUN = 5000;

    /** Whether the source runs at all. Off by default: a source is enabled by its own PR. */
    private boolean enabled = false;

    /** Spring cron expression of the scheduled run; none means manual runs only. */
    private String cron;

    /** Projection of unknown identifiers. {@code CREATE} is refused on an enabled source until P0-11 is delivered. */
    private ProjectionMode projection = ProjectionMode.CREATE;

    /** A run reading fewer rows than this ratio of the previous snapshot stops before any write; 0 disables. */
    private double minRowsRatio = DEFAULT_MIN_ROWS_RATIO;

    /** How records are matched to products. */
    private MatchMode match = MatchMode.GTIN_ONLY;

    /** Product parts the source may write (P0-10 whitelist); empty or {@code NONE} writes nothing. */
    private List<ProjectionPart> project = new ArrayList<>();

    /** Maximum number of products created per run in {@code CREATE} mode. */
    private int maxCreatedPerRun = DEFAULT_MAX_CREATED_PER_RUN;

    /**
     * Verticals whose records are matched on the exact EPREL model of the product instead of {@link #match}
     * (GOU-5621), with their rule; {@link #match} must be {@link MatchMode#FAMILY}.
     */
    private Map<String, EprelModelRule> eprelModel = new LinkedHashMap<>();

    /**
     * @param part a product part
     * @return whether the whitelist lets the source write that part
     */
    public boolean allows(ProjectionPart part) {
        return part != ProjectionPart.NONE && project.contains(part);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getCron() {
        return cron;
    }

    public void setCron(String cron) {
        this.cron = cron;
    }

    public ProjectionMode getProjection() {
        return projection;
    }

    public void setProjection(ProjectionMode projection) {
        this.projection = projection;
    }

    public double getMinRowsRatio() {
        return minRowsRatio;
    }

    public void setMinRowsRatio(double minRowsRatio) {
        this.minRowsRatio = minRowsRatio;
    }

    public MatchMode getMatch() {
        return match;
    }

    public void setMatch(MatchMode match) {
        this.match = match;
    }

    public List<ProjectionPart> getProject() {
        return project;
    }

    public void setProject(List<ProjectionPart> project) {
        this.project = project == null ? new ArrayList<>() : new ArrayList<>(project);
    }

    public int getMaxCreatedPerRun() {
        return maxCreatedPerRun;
    }

    public void setMaxCreatedPerRun(int maxCreatedPerRun) {
        this.maxCreatedPerRun = maxCreatedPerRun;
    }

    public Map<String, EprelModelRule> getEprelModel() {
        return eprelModel;
    }

    public void setEprelModel(Map<String, EprelModelRule> eprelModel) {
        this.eprelModel = eprelModel == null ? new LinkedHashMap<>() : new LinkedHashMap<>(eprelModel);
    }
}

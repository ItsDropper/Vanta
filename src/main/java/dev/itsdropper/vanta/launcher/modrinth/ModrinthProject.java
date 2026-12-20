package dev.itsdropper.vanta.launcher.modrinth;

import dev.itsdropper.vanta.json.annotation.JsonIgnoreProperties;
import dev.itsdropper.vanta.json.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ModrinthProject {

    @JsonProperty("id")
    private String id;

    @JsonProperty("project_id")
    private String projectId;

    @JsonProperty("slug")
    private String slug;

    @JsonProperty("project_type")
    private String projectType;

    @JsonProperty("team")
    private String team;

    @JsonProperty("title")
    private String title;

    @JsonProperty("description")
    private String description;

    @JsonProperty("body")
    private String body;

    @JsonProperty("icon_url")
    private String iconUrl;

    /** Featured Modrinth gallery image used as the project-card banner. */
    @JsonProperty("featured_gallery")
    private String bannerUrl;

    @JsonProperty("downloads")
    private int downloads;

    @JsonProperty("followers")
    private int followers;

    @JsonProperty("categories")
    private List<String> categories;

    @JsonProperty("versions")
    private List<String> versions;

    /** Minecraft versions the project supports; project lookups return these here, not in {@code versions}. */
    @JsonProperty("game_versions")
    private List<String> gameVersions;

    @JsonProperty("loaders")
    private List<String> loaders;

    @JsonProperty("date_created")
    private String dateCreated;

    @JsonProperty("date_modified")
    private String dateModified;

    @JsonProperty("client_side")
    private String clientSide;

    @JsonProperty("server_side")
    private String serverSide;

    @JsonProperty("license")
    private ModrinthLicense license;

    @JsonProperty("source_url")
    private String sourceUrl;

    @JsonProperty("issues_url")
    private String issuesUrl;

    @JsonProperty("wiki_url")
    private String wikiUrl;

    @JsonProperty("discord_url")
    private String discordUrl;

    public ModrinthProject() {
    }

    /**
     * Builds the list-card representation directly from the search response.
     * Modrinth search already contains all fields needed to render a result;
     * fetching each project individually adds one serial HTTP request per card.
     */
    public static ModrinthProject fromSearchHit(ModrinthSearchHit hit) {
        if (hit == null) {
            return null;
        }

        ModrinthProject project = new ModrinthProject();
        project.id = hit.getProjectId();
        project.projectId = hit.getProjectId();
        project.slug = hit.getSlug();
        project.projectType = hit.getProjectType();
        project.title = hit.getTitle();
        project.description = hit.getDescription();
        project.team = hit.getAuthor();
        project.iconUrl = hit.getIconUrl();
        project.bannerUrl = hit.getBannerUrl();
        project.downloads = hit.getDownloads();
        project.followers = hit.getFollows();
        project.categories = hit.getCategories();
        project.versions = hit.getVersions();
        project.dateCreated = hit.getDateCreated();
        project.dateModified = hit.getDateModified();
        project.clientSide = hit.getClientSide();
        project.serverSide = hit.getServerSide();
        return project;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId != null
                ? projectId
                : id;
    }

    public String getSlug() {
        return slug;
    }

    public String getProjectType() {
        return projectType;
    }

    public String getTeam() {
        return team;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getBody() {
        return body;
    }

    public String getIconUrl() {
        return iconUrl;
    }

    public String getBannerUrl() {
        return bannerUrl;
    }

    public void setBannerUrl(String bannerUrl) {
        this.bannerUrl = bannerUrl;
    }

    public int getDownloads() {
        return downloads;
    }

    public int getFollows() {
        return followers;
    }

    public List<String> getCategories() {
        return categories == null ? List.of() : categories;
    }

    public List<String> getVersions() {
        return versions == null ? List.of() : versions;
    }

    /**
     * Supported Minecraft versions. A project lookup lists them under {@code game_versions} (its
     * {@code versions} field holds version IDs); search hits only have {@code versions}, which are game versions.
     */
    public List<String> getGameVersions() {
        return gameVersions != null && !gameVersions.isEmpty() ? gameVersions : getVersions();
    }

    public List<String> getLoaders() {
        return loaders;
    }

    public String getDateCreated() {
        return dateCreated;
    }

    public String getDateModified() {
        return dateModified;
    }

    public String getClientSide() {
        return clientSide;
    }

    public String getServerSide() {
        return serverSide;
    }

    public ModrinthLicense getLicense() {
        return license;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public String getIssuesUrl() {
        return issuesUrl;
    }

    public String getWikiUrl() {
        return wikiUrl;
    }

    public String getDiscordUrl() {
        return discordUrl;
    }
}
package dev.itsdropper.vanta.launcher.modrinth;

import dev.itsdropper.vanta.json.annotation.JsonIgnoreProperties;
import dev.itsdropper.vanta.json.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ModrinthSearchHit {

    @JsonProperty("project_id")
    private String projectId;

    @JsonProperty("project_type")
    private String projectType;

    @JsonProperty("title")
    private String title;

    @JsonProperty("description")
    private String description;

    @JsonProperty("author")
    private String author;

    @JsonProperty("slug")
    private String slug;

    @JsonProperty("license")
    private String license;

    @JsonProperty("downloads")
    private int downloads;

    @JsonProperty("follows")
    private int follows;

    @JsonProperty("icon_url")
    private String iconUrl;

    @JsonProperty("featured_gallery")
    private String featuredGallery;

    @JsonProperty("gallery")
    private List<String> gallery;

    @JsonProperty("categories")
    private List<String> categories;

    @JsonProperty("versions")
    private List<String> versions;

    @JsonProperty("date_modified")
    private String dateModified;

    @JsonProperty("date_created")
    private String dateCreated;

    @JsonProperty("client_side")
    private String clientSide;

    @JsonProperty("server_side")
    private String serverSide;

    public ModrinthSearchHit() {
    }

    public String getProjectId() {
        return projectId;
    }

    public String getProjectType() {
        return projectType;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getAuthor() {
        return author;
    }

    public String getSlug() {
        return slug;
    }

    public String getLicense() {
        return license;
    }

    public int getDownloads() {
        return downloads;
    }

    public int getFollows() {
        return follows;
    }

    /** The picture the author chose to feature, or the first gallery image; may be null. */
    public String getBannerUrl() {
        if (featuredGallery != null && !featuredGallery.isBlank()) {
            return featuredGallery;
        }
        if (gallery != null) {
            for (String url : gallery) {
                if (url != null && !url.isBlank()) {
                    return url;
                }
            }
        }
        return null;
    }

    public String getIconUrl() {
        return iconUrl;
    }

    public List<String> getCategories() {
        return categories == null ? List.of() : categories;
    }

    public List<String> getVersions() {
        return versions == null ? List.of() : versions;
    }

    public String getDateModified() {
        return dateModified;
    }

    public String getDateCreated() {
        return dateCreated;
    }

    public String getClientSide() {
        return clientSide;
    }

    public String getServerSide() {
        return serverSide;
    }
}
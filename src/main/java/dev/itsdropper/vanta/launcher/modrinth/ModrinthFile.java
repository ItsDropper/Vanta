package dev.itsdropper.vanta.launcher.modrinth;

import dev.itsdropper.vanta.json.annotation.JsonIgnoreProperties;
import dev.itsdropper.vanta.json.annotation.JsonProperty;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ModrinthFile {

    @JsonProperty("url")
    private String url;

    @JsonProperty("filename")
    private String filename;

    @JsonProperty("primary")
    private boolean primary;

    @JsonProperty("size")
    private long size;

    @JsonProperty("hashes")
    private Map<String, String> hashes;

    public String getUrl() {
        return url;
    }

    public String getFilename() {
        return filename;
    }

    public boolean isPrimary() {
        return primary;
    }

    public long getSize() {
        return size;
    }

    public Map<String, String> getHashes() {
        return hashes == null ? Map.of() : Map.copyOf(hashes);
    }
}
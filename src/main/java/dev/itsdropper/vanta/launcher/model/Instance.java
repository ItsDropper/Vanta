package dev.itsdropper.vanta.launcher.model;

import dev.itsdropper.vanta.json.annotation.JsonCreator;
import dev.itsdropper.vanta.json.annotation.JsonProperty;
import dev.itsdropper.vanta.json.annotation.JsonIgnore;

import java.nio.file.Path;

public class Instance {

    private String id;
    private String name;
    private String minecraftVersion;
    private String loader;
    private String loaderVersion;
    private Path directory;
    private String icon;

    private Instance() {
        this(null, null, null, null, null, null, "SHIELD");
    }

    public Instance(
            String id,
            String name,
            String minecraftVersion,
            String loader,
            String loaderVersion,
            Path directory
    ) {
        this(id, name, minecraftVersion, loader, loaderVersion, directory, "SHIELD");
    }

    @JsonCreator
    public Instance(
            @JsonProperty("id")
            String id,

            @JsonProperty("name")
            String name,

            @JsonProperty("minecraftVersion")
            String minecraftVersion,

            @JsonProperty("loader")
            String loader,

            @JsonProperty("loaderVersion")
            String loaderVersion,

            @JsonProperty("directory")
            Path directory,

            @JsonProperty("icon")
            String icon
    ) {

        this.id = id;
        this.name = name;
        this.minecraftVersion = minecraftVersion;
        this.loader = loader;
        this.loaderVersion = loaderVersion;
        this.directory = directory;
        this.icon = icon == null || icon.isBlank() ? "SHIELD" : icon;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getMinecraftVersion() {
        return minecraftVersion;
    }

    public String getLoader() {
        return loader;
    }

    public String getLoaderVersion() {
        return loaderVersion;
    }

    public Path getDirectory() {
        return directory;
    }

    public String getIcon() {
        return icon;
    }

    public Instance withIcon(String newIcon) {
        return new Instance(id, name, minecraftVersion, loader, loaderVersion, directory, newIcon);
    }

    /** This instance on another loader version; name, icon and folder are unchanged. */
    public Instance withLoaderVersion(String newLoaderVersion) {
        return new Instance(id, name, minecraftVersion, loader, newLoaderVersion, directory, getIcon());
    }

    @JsonIgnore
    public String getDisplayLoader() {

        if (loaderVersion == null
                || loaderVersion.isBlank()) {

            return loader;
        }

        return loader + " " + loaderVersion;
    }

    @Override
    public String toString() {
        return name;
    }

}


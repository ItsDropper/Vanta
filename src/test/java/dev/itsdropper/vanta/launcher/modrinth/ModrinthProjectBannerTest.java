package dev.itsdropper.vanta.launcher.modrinth;

import dev.itsdropper.vanta.json.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModrinthProjectBannerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void searchHitFeaturedGalleryIsPreservedOnProjectCardModel() throws Exception {
        ModrinthSearchHit hit = JSON.readValue("""
                {
                  "project_id": "resource-pack-id",
                  "project_type": "resourcepack",
                  "title": "Example Resource Pack",
                  "icon_url": "https://cdn.modrinth.com/data/example/icon.png",
                  "featured_gallery": "https://cdn.modrinth.com/data/example/gallery/banner.png",
                  "gallery": ["https://cdn.modrinth.com/data/example/gallery/other.png"]
                }
                """, ModrinthSearchHit.class);

        ModrinthProject project = ModrinthProject.fromSearchHit(hit);

        assertEquals("https://cdn.modrinth.com/data/example/gallery/banner.png",
                project.getBannerUrl());
        assertEquals("https://cdn.modrinth.com/data/example/icon.png",
                project.getIconUrl());
    }

    @Test
    void firstGalleryImageIsUsedWhenNoFeaturedImageExists() throws Exception {
        ModrinthSearchHit hit = JSON.readValue("""
                {
                  "project_id": "shader-pack-id",
                  "project_type": "shader",
                  "icon_url": "https://cdn.modrinth.com/data/example/icon.png",
                  "gallery": [
                    "",
                    "https://cdn.modrinth.com/data/example/gallery/first.png",
                    "https://cdn.modrinth.com/data/example/gallery/second.png"
                  ]
                }
                """, ModrinthSearchHit.class);

        assertEquals("https://cdn.modrinth.com/data/example/gallery/first.png",
                ModrinthProject.fromSearchHit(hit).getBannerUrl());
    }
}

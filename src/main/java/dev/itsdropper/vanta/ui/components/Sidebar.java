package dev.itsdropper.vanta.ui.components;

import dev.itsdropper.vanta.ui.Localization;

/**
 * The launcher's pages: title, shortcut, icon and description. Navigation itself is drawn by {@link TopNav}.
 */
public final class Sidebar {

    private Sidebar() {
    }

    public enum Page {
        HOME("Home", 1, IconView.Type.HOME, "Return to your launcher dashboard"),
        INSTANCES("Instances", 2, IconView.Type.INSTANCES, "Manage, back up and restore installations"),
        MODS("Mods", 3, IconView.Type.MODS, "Manage global mods and browse Modrinth"),
        STATS(Localization.text("stats.title"), 0, IconView.Type.CLOCK, Localization.text("stats.subtitle")),
        STATE("State Center", 4, IconView.Type.SHIELD, "Inspect and repair Minecraft installations"),
        CRASH_LAB("Crash Lab", 0, IconView.Type.ACTIVITY, "Review launch history and compare crash evidence"),
        SKIN("Skin Changer", 5, IconView.Type.SKIN, "Manage your Minecraft appearance"),
        ACCOUNTS("Accounts", 6, IconView.Type.ACCOUNTS, "Switch or manage Microsoft accounts"),
        SETTINGS("Settings", 7, IconView.Type.SETTINGS, "Configure Vanta and its runtime"),
        DOWNLOADS("Download Center", 8, IconView.Type.DOWNLOAD, "Review active and completed downloads"),
        LOGS("Game Logs", 0, IconView.Type.TERMINAL, "Watch live game output and share it"),
        SERVERS("Server Manager", 9, IconView.Type.TERMINAL, "Manage and connect to Minecraft servers"),
        EXPERIMENTAL(Localization.text("sidebar.experimental"), 0, IconView.Type.EXPERIMENTAL, Localization.text("sidebar.experimental.description"));

        private final String title;
        private final int shortcutNumber;
        private final IconView.Type iconType;
        private final String description;

        Page(String title, int shortcutNumber, IconView.Type iconType, String description) {
            this.title = title;
            this.shortcutNumber = shortcutNumber;
            this.iconType = iconType;
            this.description = description;
        }

        public String title() {
            return title;
        }

        public String description() {
            return description;
        }

        public int shortcutNumber() {
            return shortcutNumber;
        }

        public IconView.Type iconType() {
            return iconType;
        }

        public static Page fromShortcutNumber(int shortcutNumber) {
            for (Page page : values()) {
                if (page.shortcutNumber > 0 && page.shortcutNumber == shortcutNumber) {
                    return page;
                }
            }
            return null;
        }
    }
}

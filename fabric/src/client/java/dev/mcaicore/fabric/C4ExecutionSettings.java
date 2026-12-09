package dev.mcaicore.fabric;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Properties;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.slf4j.Logger;

record C4ExecutionSettings(boolean backgroundAutonomy, boolean openScreenAutonomy) {
    static final String BACKGROUND_PROPERTY = "mcaicore.backgroundAutonomy";
    static final String OPEN_SCREEN_PROPERTY = "mcaicore.openScreenAutonomy";

    static C4ExecutionSettings load(Path configDirectory, Logger log) {
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(configDirectory.resolve("mcaicore.properties"))) {
            properties.load(reader);
        } catch (NoSuchFileException absent) {
            // Use defaults for a new profile.
        } catch (IOException | IllegalArgumentException invalid) {
            properties.clear();
            log.warn("MCAICORE could not read autonomy settings", invalid);
        }
        return new C4ExecutionSettings(Boolean.getBoolean(BACKGROUND_PROPERTY)
                || Boolean.parseBoolean(properties.getProperty("backgroundAutonomy", "false").strip()),
                Boolean.parseBoolean(System.getProperty(OPEN_SCREEN_PROPERTY,
                        properties.getProperty("openScreenAutonomy", "true")).strip()));
    }

    boolean allowsOpenScreen(Screen screen) {
        return openScreenAutonomy && screen != null && !screen.isPauseScreen()
                && (screen instanceof InventoryScreen || screen instanceof ChatScreen
                || screen instanceof AiCoreConfigScreen);
    }
}

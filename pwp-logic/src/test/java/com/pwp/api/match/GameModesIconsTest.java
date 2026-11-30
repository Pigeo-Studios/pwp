package com.pwp.api.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** У каждого режима реестра — свои значки 32x32 и 64x64 ({@code tools/generate_mode_icons.py}). */
class GameModesIconsTest {
    private static final Path MODES = Path.of(
            "..", "pwp-core", "src", "main", "resources", "assets", "pwp_core_client", "textures", "gui", "modes");

    @Test
    void everyModeHasBothIconSizes() throws IOException {
        if (!Files.isDirectory(MODES)) return;
        for (GameModes.Mode m : GameModes.all()) {
            for (int size : new int[] {32, 64}) {
                Path png = MODES.resolve(GameModes.icon(m.id()) + "_" + size + ".png");
                assertTrue(Files.isRegularFile(png), "нет значка " + png);
                byte[] head = Files.readAllBytes(png);
                assertEquals((byte) 0x89, head[0], png + ": не PNG");
                assertEquals('P', head[1], png + ": не PNG");
                ByteBuffer ihdr = ByteBuffer.wrap(head, 16, 8);
                assertEquals(size, ihdr.getInt(), png + ": ширина");
                assertEquals(size, ihdr.getInt(), png + ": высота");
            }
        }
    }
}

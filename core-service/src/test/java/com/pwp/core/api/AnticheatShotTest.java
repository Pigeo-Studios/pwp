package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Кадр античита: размер из заголовка сверяется до раскодирования пикселей (не больше 4096×4096). */
class AnticheatShotTest {

    @Test
    void normalShotIsRead() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "bmp", out);
        BufferedImage img = AnticheatController.readShot(out.toByteArray());
        assertNotNull(img);
        assertEquals(32, img.getWidth());
        assertEquals(16, img.getHeight());
    }

    @Test
    void hugeHeaderIsRejectedBeforeDecoding() {
        // заголовок BMP 30000×30000 (RLE) почти без данных: раскодировать его — 900 МБ памяти
        assertThrows(AnticheatController.ShotTooLarge.class, () -> AnticheatController.readShot(bmpHeader(30_000, 30_000)));
        assertThrows(AnticheatController.ShotTooLarge.class, () -> AnticheatController.readShot(bmpHeader(4097, 10)));
    }

    @Test
    void garbageIsNull() throws Exception {
        assertNull(AnticheatController.readShot(new byte[] {1, 2, 3, 4, 5}));
    }

    /** Заголовок BMP со сжатием RLE8 (палитра 256 цветов, пикселей нет): размер берётся из заголовка как есть. */
    private static byte[] bmpHeader(int w, int h) {
        int palette = 256 * 4;
        int offset = 54 + palette;
        ByteBuffer b = ByteBuffer.allocate(offset + 16).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'B').put((byte) 'M').putInt(offset + 16).putInt(0).putInt(offset);
        b.putInt(40).putInt(w).putInt(h).putShort((short) 1).putShort((short) 8).putInt(1)
                .putInt(16).putInt(2835).putInt(2835).putInt(256).putInt(0);
        return b.array();
    }
}

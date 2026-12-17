package com.pwp.coreclient.window;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Заголовок и иконка окна клиента PWP (зовёт {@code WindowIconMixin} в конце конструктора Minecraft).
 *
 * <p>Отдельный класс, а не код в миксине: Mixin вливает тело в {@code Minecraft}, и {@code WindowIconMixin.class}
 * там превращается в {@code Minecraft.class} — ресурс искался в jar Minecraft и не находился («Icon not found»),
 * окно оставалось с иконкой Minecraft.
 */
@OnlyIn(Dist.CLIENT)
public final class WindowIcon {
    private static final Logger LOGGER = LoggerFactory.getLogger("PWP");
    private static final String DIR = "/assets/pwp_core_client/icons/";

    private WindowIcon() {}

    public static void apply(long handle) {
        if (handle == 0) {
            LOGGER.warn("Окно ещё не создано (handle 0) — заголовок и иконку не ставим");
            return;
        }
        GLFW.glfwSetWindowTitle(handle, "PWP");
        try {
            setIcon(handle, "icon_16x16.png", "icon_32x32.png");
        } catch (RuntimeException e) {
            LOGGER.warn("Не удалось поставить иконку окна", e);
        }
    }

    private static void setIcon(long handle, String... names) {
        GLFWImage.Buffer images = GLFWImage.malloc(names.length);
        List<ByteBuffer> pixelsToFree = new ArrayList<>();
        int count = 0;
        try {
            for (String name : names) {
                ByteBuffer rgba = load(DIR + name);
                if (rgba == null) continue;
                pixelsToFree.add(rgba);
                int side = (int) Math.round(Math.sqrt(rgba.remaining() / 4.0));
                images.position(count).width(side).height(side).pixels(rgba);
                count++;
            }
            if (count > 0) {
                images.position(0).limit(count);
                GLFW.glfwSetWindowIcon(handle, images);
            }
        } finally {
            for (ByteBuffer b : pixelsToFree) MemoryUtil.memFree(b);
            images.position(0).limit(images.capacity()).free();
        }
    }

    /** Квадратная PNG → RGBA для GLFW; null — нет файла или не читается. */
    private static ByteBuffer load(String path) {
        try (InputStream stream = WindowIcon.class.getResourceAsStream(path)) {
            if (stream == null) {
                LOGGER.warn("Иконка окна не найдена: {}", path);
                return null;
            }
            BufferedImage img = ImageIO.read(stream);
            if (img == null || img.getWidth() != img.getHeight()) {
                LOGGER.warn("Иконка окна не читается или не квадратная: {}", path);
                return null;
            }
            int w = img.getWidth();
            int h = img.getHeight();
            int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
            ByteBuffer buf = MemoryUtil.memAlloc(w * h * 4);
            for (int p : argb) {
                buf.put((byte) (p >> 16)).put((byte) (p >> 8)).put((byte) p).put((byte) (p >>> 24));
            }
            return buf.flip();
        } catch (java.io.IOException e) {
            LOGGER.warn("Иконка окна не читается: {}", path, e);
            return null;
        }
    }
}

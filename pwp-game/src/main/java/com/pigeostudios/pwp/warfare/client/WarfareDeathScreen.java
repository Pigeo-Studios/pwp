package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.DeployScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIType;
import com.pwp.coreclient.ui.layout.DeathLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Экран смерти матча в стиле кита: размытый мир под тёмной дымкой, мягкая тёмно-красная виньетка, белый заголовок «Вы
 * мертвы», красная линия и подпись «открывается меню развёртывания». Сокращён (решение владельца №6): 0,7 с заголовок,
 * 0,5 с фейд, затем {@link DeployScreen} (там и причина смерти); игрок ожил — экран закрывается. Таймер — {@code
 * ClientData.deathFadeStartTime} (его же читают ClientEvents).
 *
 * <p>Превью тест-стенда ({@link #preview()}): ClientData не трогает, деплой не открывает — фейд
 * идёт по кругу.
 */
public class WarfareDeathScreen extends Screen {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(WarfareDeathScreen.class);
    private static final Component TITLE = Component.translatable("gui.pwpwarfare.death.title");
    private static final Component SUBTITLE = Component.translatable("gui.pwpwarfare.death.redeploy");

    private final boolean preview;
    private boolean deployOpened;

    public WarfareDeathScreen(Component cause, boolean hardcore) {
        this(false);
        ClientData.globalDeathTimestamp = ClientData.PAUSE_CLOCK.now(System.currentTimeMillis());
        ClientData.deathFadeStartTime = System.currentTimeMillis();
    }

    private WarfareDeathScreen(boolean preview) {
        super(TITLE);
        this.preview = preview;
    }

    /** Тест-стенд UI: без побочных эффектов, заголовок и фейд по кругу. */
    public static WarfareDeathScreen preview() {
        return new WarfareDeathScreen(true);
    }

    /** Блюр мира за экраном (ванильный {@code shaders/post/blur.json}, как размытие фона в Squad). */
    private PostChain blur;

    private boolean blurFailed;
    private int blurW, blurH;

    private void drawBlur(float pt) {
        if (blurFailed) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (blur == null) {
                blur = new PostChain(
                        mc.getTextureManager(),
                        mc.getResourceManager(),
                        mc.getMainRenderTarget(),
                        new ResourceLocation("shaders/post/blur.json"));
            }
            int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
            if (w != blurW || h != blurH) {
                blur.resize(w, h);
                blurW = w;
                blurH = h;
            }
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            blur.process(pt);
            mc.getMainRenderTarget().bindWrite(false);
        } catch (Exception | LinkageError e) {
            // шейдер-паки (Oculus) и старые драйверы: без блюра, но экран работает
            blurFailed = true;
            closeBlur();
            com.pwp.api.util.LogOnce.warn(LOG, "death-blur", "Death screen blur unavailable", e);
        }
    }

    private void closeBlur() {
        if (blur != null) blur.close();
        blur = null;
    }

    @Override
    public void removed() {
        closeBlur();
        super.removed();
    }

    @Override
    public void render(GuiGraphics gui, int mx, int my, float pt) {
        drawBlur(pt);
        gui.fill(0, 0, width, height, blurFailed ? WTheme.DEATH_BG : WTheme.DEATH_BG_BLURRED);

        if (preview) {
            // галерея: заголовок без затухания — шутер снимает через ~1,2 с, к этому времени живой экран уже погас
            drawTitle(gui, 1F);
            return;
        }

        // Страховка: игрок ожил (респавн прошёл) — экран смерти больше не нужен
        var p = Minecraft.getInstance().player;
        if (p != null && !p.isDeadOrDying()) {
            ClientData.deathFadeStartTime = 0L;
            ClientData.deployRequested = false;
            ClientData.awaitingRespawn = false;
            Minecraft.getInstance().setScreen(null);
            return;
        }

        if (ClientData.deathFadeStartTime != 0L) {
            long elapsed = System.currentTimeMillis() - ClientData.deathFadeStartTime;
            if (elapsed >= WTheme.DEATH_HOLD_MS + WTheme.DEATH_FADE_MS) {
                ClientData.deathFadeStartTime = 0L;
            } else {
                drawTitle(gui, alphaAt(elapsed));
            }
        }

        if (!deployOpened && ClientData.deathFadeStartTime == 0L) {
            deployOpened = true;
            ClientData.deathFadePlayed = true;
            if (com.pwp.coreclient.lobby.LobbyHud.isOnLobby()) {
                // лобби: деплоя нет (ни базы, ни ралли, ни ФОБов — меню K не дало бы точки) — сразу ванильное
                // возрождение у места появления лобби; отказ сервера ClientEvents переждёт и повторит экраном смерти
                ClientData.awaitingRespawn = true;
                ClientData.deployBlockedUntil = System.currentTimeMillis() + 5000;
                p.respawn();
                Minecraft.getInstance().setScreen(null);
                return;
            }
            ClientData.deployRequested = true;
            // без команды деплоиться некуда: сначала выбор стороны, деплой откроется после него (ClientStaging)
            boolean matchServer = !ClientData.blueSpawns.isEmpty() || !ClientData.redSpawns.isEmpty();
            Minecraft.getInstance()
                    .setScreen(
                            matchServer && !ClientStaging.hasTeam()
                                    ? new com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen()
                                    : new DeployScreen());
        }
    }

    /** Прозрачность заголовка: 1 до HOLD, затем линейно до 0 за FADE (прежние тайминги). */
    private static float alphaAt(long elapsed) {
        if (elapsed < WTheme.DEATH_HOLD_MS) return 1F;
        if (elapsed >= WTheme.DEATH_HOLD_MS + WTheme.DEATH_FADE_MS) return 0F;
        return 1F - (elapsed - WTheme.DEATH_HOLD_MS) / (float) WTheme.DEATH_FADE_MS;
    }

    /**
     * Сокращённый экран (решение владельца №6): «ВЫ МЕРТВЫ» белым в роли «событие», красная линия, одна строка «открывается
     * меню развёртывания». Причина смерти — в деплое (плашка над картой, {@code ClientDeathInfo.line()}).
     */
    private void drawTitle(GuiGraphics g, float a) {
        if (a <= 0F) return;
        UIDraw.radialVignette(g, width, height, UIDraw.fade(WTheme.DEATH_VIGNETTE, a), WTheme.DEATH_VIGNETTE_CLEAR);
        // геометрия — DeathLayout (pwp-logic, тест на окнах и GUI 2/3/4): «событие» ×4 (×3 тесно); не влезает по
        // ширине (длинный перевод) — «название» ×2, затем ×1; подпись не влезает — две строки, не «…»
        DeathLayout.Result r = DeathLayout.compute(
                width,
                height,
                font.lineHeight,
                font.width(TITLE),
                UIType.scale(UIType.Role.EVENT, height),
                UIType.scale(UIType.Role.TITLE, height),
                font.width(SUBTITLE));
        int s = r.titleScale();
        int c = UIDraw.fade(WTheme.DEATH_TITLE, a);
        if (s == 1) UIDraw.text(g, font, TITLE, r.title().x(), r.title().y(), c, true);
        else UIDraw.textScaled(g, font, TITLE, r.title().x(), r.title().y(), s, c, true);
        UIDraw.accentBarH(g, r.line().x(), r.line().y(), r.line().w(), r.line().h(), UIDraw.fade(WTheme.DEATH_LINE, a));
        int sub = UIDraw.fade(WTheme.DEATH_SUB, a);
        if (r.subtitleLines() == 1) {
            UIDraw.text(g, font, SUBTITLE, r.subtitle().x(), r.subtitle().y(), sub, true);
        } else {
            int y = r.subtitle().y();
            for (var line : font.split(SUBTITLE, r.subtitle().w())) {
                if (y + font.lineHeight > r.subtitle().bottom() + 2) break;
                UIDraw.text(g, font, line, r.subtitle().x() + (r.subtitle().w() - font.width(line)) / 2, y, sub, true);
                y += font.lineHeight + 2;
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

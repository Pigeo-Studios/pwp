package com.pigeostudios.pwp.warfare.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.pigeostudios.pwp.warfare.client.ClientRevive;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.network.PacketDownedAction;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.DownedLayout;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.glfw.GLFW;

/**
 * Экран нока «как Squad» (кадры {@code B_0021_downed}, {@code C_0350_downed_with_map}): мир затемнён мягко, по
 * центру ниже середины — блок без шапки: красный значок с кольцом (остаток крови; пока поднимают — ход подъёма),
 * «Ближайший свой» / «Вас поднимает», причина ранения серым, один таймер и две равные кнопки — «Сдаться» слева
 * (второй клик подтверждает), «Позвать медика» справа (кулдаун 15 с). Геометрия — {@link DownedLayout} (pwp-logic).
 * Пакеты прежние: {@code PacketDownedAction(1)} — сдаться, {@code (0)} — вызвать медика. ESC не закрывает.
 *
 * <p>Клавиатура «как Squad»: Enter/Пробел — «Позвать медика», удержание {@link #GIVE_UP_KEY} ~1 с — «Сдаться»
 * (кнопка заполняется по ходу удержания). Клавиши подписаны на кнопках ({@link KeyNames}).
 */
public class DownedScreen extends Screen {
    private static final long MEDIC_COOLDOWN_MS = 15000;
    /** Окно подтверждения «Сдаться»: второй клик в пределах — сдаться, позже — снова просит подтвердить. */
    private static final long GIVE_UP_CONFIRM_MS = 3000L;
    /** Сколько держать клавишу «Сдаться» (как удержание «Give up» в Squad). */
    private static final long GIVE_UP_HOLD_MS = 1000L;
    /** Клавиша удержания «Сдаться» — X (не G/B/нампад — рация: зажатая по привычке не должна сдавать раненого). */
    private static final int GIVE_UP_KEY = GLFW.GLFW_KEY_X;
    /** Точек на окружности кольца (на 1080p кольцо ≈ 75 px — 96 точек дают сплошную линию). */
    private static final int RING_DOTS = 96;

    private final long screenOpenTime;
    /**
     * Начало отсчёта крови по часам без пауз матча ({@code ClientData.PAUSE_CLOCK}): на паузе сервер нок держит —
     * таймер стоит, а не уходит в ноль по настенному времени.
     */
    private final long bleedStart;

    /**
     * Сколько крови «не утекло», пока раненого поднимали (мс по тем же часам): сервер на время подъёма останавливает
     * кровь (как в Squad, {@code DownedHandler.beingRevived}) — таймер на экране тоже стоит.
     */
    private long revivedMs;

    private long lastBleedClock = -1L;

    private long lastMedicCallTime;
    private final UILayer layer = new UILayer();
    private UIButton callMedicButton;
    private UIButton giveUpButton;
    private long giveUpArmedUntil;
    /** Начало удержания клавиши «Сдаться» (мс), 0 — не держат. */
    private long giveUpHoldStart;
    /**
     * Клавиша «Сдаться» была зажата до открытия экрана (рация на G, автоповтор): удержание не считается, пока её не
     * отпустят — иначе нок посреди передачи по рации сдавал через секунду.
     */
    private boolean giveUpKeyBlocked;

    private DownedLayout.Result lay;
    private boolean preview;
    private int previewMaxSeconds = 60;
    private int previewRevivePercent = -1;

    public DownedScreen() {
        super(Component.translatable("gui.pwpwarfare.downed.title"));
        screenOpenTime = System.currentTimeMillis();
        bleedStart = com.pigeostudios.pwp.warfare.client.ClientData.PAUSE_CLOCK.now(screenOpenTime);
    }

    /** Тест-стенд UI: кнопки ничего не отправляют, таймер — {@code maxSeconds}. */
    public static DownedScreen preview(int maxSeconds) {
        DownedScreen s = new DownedScreen();
        s.preview = true;
        s.previewMaxSeconds = Math.max(1, maxSeconds);
        return s;
    }

    /** Тест-стенд UI: «вас поднимают» на {@code percent} % (кольцо — ход подъёма). */
    public static DownedScreen previewReviving(int maxSeconds, int percent) {
        DownedScreen s = preview(maxSeconds);
        s.previewRevivePercent = Math.max(0, Math.min(100, percent));
        return s;
    }

    @Override
    protected void init() {
        layer.clear();
        Component medicKey = fixedKey(GLFW.GLFW_KEY_ENTER);
        Component giveUpKey = fixedKey(GIVE_UP_KEY);
        int capW = Math.max(HudPrompt.keyWidth(font, medicKey), HudPrompt.keyWidth(font, giveUpKey));
        // обе кнопки одной ширины — по самой длинной подписи (подтверждение и кулдаун длиннее обычных)
        int textW = Math.max(
                Math.max(
                        font.width(Component.translatable("gui.pwpwarfare.downed.give_up")),
                        font.width(Component.translatable("gui.pwpwarfare.downed.give_up_confirm"))),
                Math.max(
                        font.width(Component.translatable("gui.pwpwarfare.downed.call_medic")),
                        font.width(Component.translatable("gui.pwpwarfare.downed.call_medic_cooldown", 15))));
        // вместо значка на кнопке — рамка клавиши той же роли (место под неё — capW)
        lay = DownedLayout.compute(width, height, font.lineHeight, textW + capW + 3 * Spacing.SM);

        giveUpArmedUntil = 0L;
        giveUpHoldStart = 0L;
        giveUpKeyBlocked = giveUpKeyDown();
        giveUpButton = new KeyButton(Component.translatable("gui.pwpwarfare.downed.give_up"), giveUpKey, this::giveUp)
                .style(UIButton.Style.DARK);
        giveUpButton.tooltip(new UITooltip.Content(
                Component.translatable("gui.pwpwarfare.downed.give_up"),
                List.of(
                        Component.translatable("pwp_ui_game.downed.tip.give_up"),
                        Component.translatable("pwp_ui_game.downed.tip.give_up_hold", giveUpKey))));
        giveUpButton.setBounds(lay.giveUp());

        callMedicButton = new KeyButton(
                        Component.translatable("gui.pwpwarfare.downed.call_medic"), medicKey, this::callMedic)
                .style(UIButton.Style.ACCENT);
        callMedicButton.tooltip(new UITooltip.Content(
                Component.translatable("gui.pwpwarfare.downed.call_medic"),
                List.of(Component.translatable("pwp_ui_game.downed.tip.call_medic"))));
        callMedicButton.setBounds(lay.callMedic());
        layer.add(giveUpButton);
        layer.add(callMedicButton);
    }

    private void callMedic() {
        long now = System.currentTimeMillis();
        if (now - lastMedicCallTime >= MEDIC_COOLDOWN_MS) {
            if (!preview) PacketHandler.INSTANCE.sendToServer(new PacketDownedAction(0));
            lastMedicCallTime = now;
        }
    }

    /** Сдаться без второго подтверждения — удержание клавиши уже было подтверждением. */
    private void giveUpNow() {
        if (!preview) PacketHandler.INSTANCE.sendToServer(new PacketDownedAction(1));
        onClose();
    }

    /** Клавиша «Сдаться» зажата сейчас (состояние окна GLFW, не события). */
    private static boolean giveUpKeyDown() {
        return InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), GIVE_UP_KEY);
    }

    /** Подпись постоянной клавиши экрана (Enter, G) — через {@link KeyNames}, как у переназначаемых. */
    private static Component fixedKey(int glfwKey) {
        return KeyNames.of(InputConstants.Type.KEYSYM.getOrCreate(glfwKey));
    }

    private void giveUp() {
        long now = System.currentTimeMillis();
        if (now > giveUpArmedUntil) {
            giveUpArmedUntil = now + GIVE_UP_CONFIRM_MS;
            giveUpButton
                    .label(Component.translatable("gui.pwpwarfare.downed.give_up_confirm"))
                    .style(UIButton.Style.DANGER);
            return;
        }
        giveUpNow();
    }

    private int maxSeconds() {
        return preview ? previewMaxSeconds : WarfareConfig.MAX_DOWNED_TIME_SECONDS.get();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        long now = System.currentTimeMillis();
        if (giveUpArmedUntil > 0L && now > giveUpArmedUntil && giveUpButton != null) {
            giveUpArmedUntil = 0L;
            giveUpButton
                    .label(Component.translatable("gui.pwpwarfare.downed.give_up"))
                    .style(UIButton.Style.DARK);
        }
        // отпускание потерялось (Alt-Tab, окно без фокуса) — клавиша уже не зажата: удержание сброшено
        if ((giveUpHoldStart > 0L || giveUpKeyBlocked) && !giveUpKeyDown()) {
            giveUpHoldStart = 0L;
            giveUpKeyBlocked = false;
        }
        if (giveUpHoldStart > 0L && now - giveUpHoldStart >= GIVE_UP_HOLD_MS) {
            giveUpHoldStart = 0L;
            giveUpNow();
            return;
        }
        if (giveUpButton instanceof KeyButton kb) {
            kb.fill = giveUpHoldStart > 0L ? Math.min(1F, (now - giveUpHoldStart) / (float) GIVE_UP_HOLD_MS) : 0F;
        }
        float pulse = 0.75F + 0.25F * (float) Math.sin((now - screenOpenTime) * 0.005);
        // мир затемнён мягко; красный пульс остался, но слабее — блок по центру главнее рамки
        UIDraw.vignette(
                g, width, height, UIDraw.fade(Colors.withAlpha(Colors.DANGER, 0x70), pulse), Spacing.DOWNED_VIGNETTE);
        UIDraw.vignette(
                g, width, height, PWPTheme.Styles.Backdrop.VIGNETTE, PWPTheme.Styles.Backdrop.VIGNETTE_FRACTION);

        Rect panel = lay.panel();
        UIDraw.rect(g, panel, Colors.withAlpha(0x0B0D10, 0xC8));
        UIDraw.outline(g, panel, Colors.withAlpha(0xFFFFFF, 0x50));

        // поднимают — об этом вместо «ближайший союзник», чтобы не сдаться посреди подъёма
        var me = Minecraft.getInstance().player;
        ClientRevive.Revive revive = preview || me == null ? null : ClientRevive.of(me.getId());
        boolean reviving = revive != null || previewRevivePercent >= 0;

        long bleedClock = com.pigeostudios.pwp.warfare.client.ClientData.PAUSE_CLOCK.now(now);
        // пока поднимают — кровь стоит: время подъёма в отсчёт не идёт
        if (revive != null && lastBleedClock >= 0L) revivedMs += Math.max(0L, bleedClock - lastBleedClock);
        lastBleedClock = bleedClock;
        long bled = bleedClock - bleedStart - revivedMs;
        long remaining = Math.max(0, maxSeconds() - bled / 1000);
        float pct = Math.min(1F, remaining / (float) Math.max(1, maxSeconds()));
        int revivePct = revive != null ? revive.percent() : Math.max(0, previewRevivePercent);
        String reviver = revive != null ? name(revive.reviver()) : "MedicMain";

        // значок: красный круг с крестом; кольцо — остаток крови (цвет по остатку) или ход подъёма (растёт)
        Rect ring = lay.ring();
        int fill = pct > 0.3F ? Colors.SUCCESS_LIGHT : pct > 0.15F ? Colors.WARNING : PWPTheme.Text.DANGER;
        int inset = Math.max(3, ring.w() / 10);
        Rect disc = ring.inset(inset);
        UIDraw.box(
                g,
                disc.x(),
                disc.y(),
                disc.w(),
                disc.h(),
                disc.w() / 2,
                UIDraw.fade(Colors.DANGER, 0.7F + 0.3F * pulse),
                0);
        int iconSize = Math.max(8, disc.w() * 5 / 8);
        UIDraw.icon(
                g, UIIcon.SUPPORT, disc.centerX() - iconSize / 2, disc.centerY() - iconSize / 2, iconSize, 0xFFFFFFFF);
        ring(g, ring, 1F, Colors.withAlpha(0xFFFFFF, 0x30));
        if (reviving) ring(g, ring, revivePct / 100F, Colors.ACCENT);
        else ring(g, ring, pct, fill);

        Component ally = reviving
                ? Component.translatable("gui.pwpwarfare.downed.being_revived", reviver, revivePct)
                : allyStatus();
        int allyColor = reviving ? Colors.SUCCESS_LIGHT : PWPTheme.Text.BODY;
        WDraw.text(g, font, ally, lay.ally(), Align.CENTER, allyColor, false, 1F);

        // чем ранен: оружие/техника, расстояние и сторона (врага — без ника), сервер — DeathInfoService
        Component cause = preview
                ? Component.translatable("gui.pwpwarfare.death.info.cause.weapon")
                : com.pigeostudios.pwp.warfare.client.ClientDeathInfo.line();
        if (cause != null) {
            WDraw.text(g, font, cause, lay.cause(), Align.CENTER, PWPTheme.Text.MUTED, false, 1F);
        }
        WDraw.text(
                g,
                font,
                Component.translatable("gui.pwpwarfare.downed.bleeding_out", remaining),
                lay.timer(),
                Align.CENTER,
                pct > 0.15F ? PWPTheme.Text.MUTED : PWPTheme.Text.DANGER,
                false,
                1F);

        long cd = MEDIC_COOLDOWN_MS - (now - lastMedicCallTime);
        if (cd > 0) {
            callMedicButton.label(Component.translatable("gui.pwpwarfare.downed.call_medic_cooldown", cd / 1000 + 1));
            callMedicButton.setEnabled(false);
        } else {
            callMedicButton.label(Component.translatable("gui.pwpwarfare.downed.call_medic"));
            callMedicButton.setEnabled(true);
        }
        layer.render(g, mx, my, pt, width, height);
    }

    /** Кольцо по окружности {@code r} от 12 часов по часовой стрелке на долю {@code frac}. */
    private static void ring(GuiGraphics g, Rect r, float frac, int color) {
        if (frac <= 0F) return;
        int t = Math.max(2, r.w() / 16);
        double cx = r.x() + r.w() / 2.0, cy = r.y() + r.h() / 2.0;
        double rad = r.w() / 2.0 - t / 2.0;
        int dots = Math.round(RING_DOTS * Math.min(1F, frac));
        for (int i = 0; i < dots; i++) {
            double a = -Math.PI / 2 + 2 * Math.PI * (i + 0.5) / RING_DOTS;
            int x = (int) Math.round(cx + Math.cos(a) * rad - t / 2.0);
            int y = (int) Math.round(cy + Math.sin(a) * rad - t / 2.0);
            g.fill(x, y, x + t, y + t, color);
        }
    }

    private static String name(int entityId) {
        var level = Minecraft.getInstance().level;
        var e = level == null ? null : level.getEntity(entityId);
        return e == null ? "?" : e.getScoreboardName();
    }

    private Component allyStatus() {
        Minecraft mc = Minecraft.getInstance();
        if (preview) return Component.translatable("gui.pwpwarfare.downed.closest_ally", 42, "MedicMain");
        if (mc.level == null || mc.player == null) return Component.translatable("gui.pwpwarfare.downed.no_allies");
        double minDist = Double.MAX_VALUE;
        Player closest = null;
        for (Player other : mc.level.players()) {
            if (other == mc.player || other.isSpectator() || !other.isAlive()) continue;
            if (mc.player.getTeam() == null || other.getTeam() != mc.player.getTeam()) continue;
            double d = mc.player.distanceTo(other);
            if (d < minDist) {
                minDist = d;
                closest = other;
            }
        }
        if (closest != null && minDist <= 250) {
            return Component.translatable(
                    "gui.pwpwarfare.downed.closest_ally", (int) minDist, closest.getScoreboardName());
        }
        return Component.translatable("gui.pwpwarfare.downed.no_allies");
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE) {
            if (callMedicButton != null && callMedicButton.isEnabled()) callMedic();
            return true;
        }
        if (key == GIVE_UP_KEY) {
            // автоповтор клавиши тоже приходит сюда — отсчёт с первого нажатия при открытом экране; зажатая до
            // открытия (автоповтор без нажатия) не считается до отпускания
            if (!giveUpKeyBlocked && giveUpHoldStart == 0L) giveUpHoldStart = System.currentTimeMillis();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        if (key == GIVE_UP_KEY) {
            giveUpHoldStart = 0L;
            giveUpKeyBlocked = false;
            return true;
        }
        return super.keyReleased(key, scan, mods);
    }

    /** Кнопка с рамкой клавиши ({@link UIButton#keyHint}) и заливкой хода удержания слева направо. */
    private static final class KeyButton extends UIButton {
        /** Доля удержания 0..1 — полупрозрачная красная заливка поверх фона кнопки. */
        float fill;

        KeyButton(Component label, Component key, Runnable onPress) {
            super(label, onPress);
            keyHint(key);
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            if (fill > 0F) {
                Rect r = bounds();
                g.fill(
                        r.x(),
                        r.y(),
                        r.x() + Math.round(r.w() * fill),
                        r.bottom(),
                        Colors.withAlpha(Colors.DANGER, 0xB0));
            }
            super.renderContent(g, textColor);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}

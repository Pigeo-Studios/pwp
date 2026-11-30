package com.pwp.coreclient.gui.screens;

import com.google.gson.JsonObject;
import com.pwp.api.feedback.FeedbackRules;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ProgressData;
import com.pwp.coreclient.progress.ProgressClient;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Баг или идея» в «Меню PWP» (этап 7 беты): вид (баг / идея), текст игрока; к сообщению сами прикладываются
 * координаты, карта и режим, версии модов (сервер) и хвост лога клиента — последние
 * {@value FeedbackRules#LOG_LINES} строк без токенов, ключей, IP и имени пользователя ({@link FeedbackRules}).
 * Отправка — пакет {@link ProgressData.SendFeedback}; ответ сервера (принято / причина отказа) — строкой под формой.
 * Тест-стенд: {@code /pwpui open core.feedback} (без пакетов).
 */
@OnlyIn(Dist.CLIENT)
public class PWPFeedbackScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPFeedbackScreen.class);
    /** Сколько байт с конца лога читаем (строк с запасом на {@link FeedbackRules#LOG_LINES}). */
    static final int LOG_READ_BYTES = 128 * 1024;

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private MultiLineEditBox box;
    private String text = "";
    private int kind;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private Rect info = panel;
    private Rect status = panel;
    private Component statusText = Component.empty();
    private int statusColor = PWPTheme.Text.MUTED;
    private int seenVersion = ProgressClient.version;
    private UIButton send;

    public PWPFeedbackScreen(Screen parent) {
        this(parent, false);
    }

    private PWPFeedbackScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.feedback.title"));
        this.parent = parent;
        this.preview = preview;
    }

    public static PWPFeedbackScreen preview() {
        return new PWPFeedbackScreen(null, true);
    }

    @Override
    protected void init() {
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        int infoH = infoHeight(w - 2 * Spacing.SM);
        int statusH = font.lineHeight * 2 + PWPTheme.Text.LINE_GAP;
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, actionH, Flow.flex(1), infoH, statusH, actionH);
        panel = Rect.of(body.x(), body.y(), body.w(), v[3].bottom() - body.y());
        Rect[] kindRow = Flow.row(v[0], Spacing.SM, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        layer.add(new UIChoice(this::kindText, dd -> kind = Math.floorMod(kind + dd, FeedbackRules.KINDS.size())))
                .setBounds(kindRow[0]);
        String keep = box != null ? box.getValue() : text;
        // счётчик «0/2000» ваниль рисует под полем (y + высота + 4): место под него — внутри своей строки, иначе он
        // ложился на подпись «К сообщению сами добавятся…» (стенд 30.11, GUI 3)
        int counterH = font.lineHeight + 4;
        box = new MultiLineEditBox(
                font,
                v[1].x(),
                v[1].y(),
                v[1].w(),
                Math.max(font.lineHeight * 2 + 8, v[1].h() - counterH),
                Component.translatable("pwp_core.feedback.placeholder"),
                Component.translatable("pwp_core.feedback.title"));
        box.setCharacterLimit(FeedbackRules.MAX_TEXT);
        box.setValue(keep);
        box.setValueListener(s -> text = s);
        addRenderableWidget(box);
        setInitialFocus(box);
        info = v[2];
        status = v[3];
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[4], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw, bw);
        send = layer.add(new UIButton(Component.translatable("pwp_core.feedback.send"), this::send)
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK));
        send.setBounds(foot[1]);
        layer.add(new UIButton(Component.translatable("pwp_core.feedback.back"), this::onClose)
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.INFO))
                .setBounds(foot[2]);
    }

    private Component kindText() {
        return Component.translatable("pwp_core.feedback.kind." + FeedbackRules.KINDS.get(kind));
    }

    private Component infoText() {
        return Component.translatable("pwp_core.feedback.attach", FeedbackRules.LOG_LINES);
    }

    private int infoHeight(int w) {
        return UIDraw.linesHeight(
                font, Math.max(1, UIDraw.wrap(font, infoText(), w, 0).size()));
    }

    private void send() {
        String k = FeedbackRules.KINDS.get(kind);
        String err = FeedbackRules.textError(k, text);
        if (err != null) {
            setStatus(Component.translatable(err), PWPTheme.Text.DANGER);
            return;
        }
        String log = readLogTail();
        if (preview) {
            LOG.info("[PWPUI] feedback: {} «{}», лог {} байт (preview — без пакета)", k, text.strip(), log.length());
            setStatus(Component.translatable("pwp_core.feedback.sent", "#0"), PWPTheme.Text.ACCENT);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(new ProgressData.SendFeedback(k, text.strip(), log));
        setStatus(Component.translatable("pwp_core.feedback.sending"), PWPTheme.Text.MUTED);
        send.setEnabled(false);
    }

    private void setStatus(Component c, int color) {
        statusText = c;
        statusColor = color;
    }

    /** Последние строки {@code logs/latest.log} этого клиента, почищенные ({@link FeedbackRules#tail}). */
    static String readLogTail() {
        Path p = FMLPaths.GAMEDIR.get().resolve("logs").resolve("latest.log");
        if (!Files.isRegularFile(p)) return "";
        try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "r")) {
            long len = f.length();
            int n = (int) Math.min(len, LOG_READ_BYTES);
            byte[] buf = new byte[n];
            f.seek(len - n);
            f.readFully(buf);
            List<String> lines = Arrays.asList(new String(buf, StandardCharsets.UTF_8).split("\\R"));
            // первая строка, скорее всего, обрезана посередине
            if (len > n && lines.size() > 1) lines = lines.subList(1, lines.size());
            return FeedbackRules.tail(lines);
        } catch (IOException e) {
            LOG.warn("Баг/идея: лог клиента не прочитан", e);
            return "";
        }
    }

    @Override
    public void tick() {
        if (box != null) box.tick();
        if (seenVersion != ProgressClient.version) {
            seenVersion = ProgressClient.version;
            JsonObject r = ProgressClient.feedbackResult;
            if (r != null && r.has("key")) {
                boolean ok = r.has("ok") && r.get("ok").getAsBoolean();
                String arg = r.has("arg") ? r.get("arg").getAsString() : "";
                setStatus(
                        Component.translatable(r.get("key").getAsString(), arg),
                        ok ? PWPTheme.Text.ACCENT : PWPTheme.Text.DANGER);
                if (ok) {
                    text = "";
                    if (box != null) box.setValue("");
                }
                if (send != null) send.setEnabled(true);
                ProgressClient.feedbackResult = null;
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        UIDraw.glass(g, panel.outset(Spacing.XS), 1F, false);
        Font f = font;
        UIDraw.lines(g, f, UIDraw.wrap(f, infoText(), info.w(), 0), info, false, PWPTheme.Text.MUTED, false);
        UIDraw.lines(g, f, UIDraw.wrap(f, statusText, status.w(), 0), status, false, statusColor, false);
        super.render(g, mouseX, mouseY, partialTick);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — ДО поля ввода (AGENTS «UI»: экраны с полем обрабатывают Esc сами)
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (box != null && box.isFocused() && box.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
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
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }
}

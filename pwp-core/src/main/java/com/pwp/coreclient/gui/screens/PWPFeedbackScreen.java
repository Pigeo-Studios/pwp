package com.pwp.coreclient.gui.screens;

import com.google.gson.JsonObject;
import com.pwp.api.feedback.FeedbackContact;
import com.pwp.api.feedback.FeedbackRules;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ProgressData;
import com.pwp.coreclient.progress.ProgressClient;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UINav;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIWidget;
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
 * «Баг или идея» в «Меню PWP» (этап 7 беты). Вкладка «Написать»: вид, текст, для бага — связь (Telegram или Discord на
 * выбор, запоминается в {@code config/pwp_feedback_contact.txt}); к сообщению сами прикладываются координаты, карта и
 * режим, версии модов (сервер) и хвост лога клиента — последние {@value FeedbackRules#LOG_LINES} строк без токенов,
 * ключей, IP и имени пользователя ({@link FeedbackRules}). Вкладка «Мои обращения»: общая с «Сообществом» переписка
 * ({@link MyTicketsPane}).
 * Тест-стенд: {@code /pwpui open core.feedback} (без пакетов).
 */
@OnlyIn(Dist.CLIENT)
public class PWPFeedbackScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPFeedbackScreen.class);
    /** Сколько байт с конца лога читаем (строк с запасом на {@link FeedbackRules#LOG_LINES}). */
    static final int LOG_READ_BYTES = 128 * 1024;

    private static final int TAB_WRITE = 0;
    private static final int TAB_MINE = 1;
    private static final int POLL_TICKS = 100;

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final MyTicketsPane mine;
    private MultiLineEditBox box;
    private String text = "";
    private int kind;
    private int contactType;
    private String contactNick = "";
    private int tab = TAB_WRITE;
    private int ticks;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private Rect info = panel;
    private Component statusText = Component.empty();
    private int statusColor = PWPTheme.Text.MUTED;
    private int seenVersion = ProgressClient.version;
    private UIButton send;

    public PWPFeedbackScreen(Screen parent) {
        this(parent, false);
        loadContact();
    }

    private PWPFeedbackScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.feedback.title"));
        this.parent = parent;
        this.preview = preview;
        this.mine = new MyTicketsPane(preview);
    }

    public static PWPFeedbackScreen preview() {
        PWPFeedbackScreen s = new PWPFeedbackScreen(null, true);
        s.mine.fixture();
        return s;
    }

    @Override
    protected void init() {
        layer.clear();
        // на «Моих обращениях» фокус не снимаем: ответ пришёл, пока игрок печатает реплику
        if (tab == TAB_WRITE) UITextField.clearFocus();
        box = null;
        send = null;
        // каркас — как у «Сообщества»: панель, вкладки внутри неё, «Готово» под панелью
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        panel = v[0];

        Rect in = panel.inset(Spacing.SM);
        UITabs tabs = new UITabs(
                in.x(),
                in.y(),
                in.w(),
                List.of(
                        Component.translatable("pwp_core.feedback.tab.write"),
                        Component.translatable("pwp_core.community.tab.mine")),
                i -> {
                    tab = i;
                    UITextField.clearFocus();
                    statusText = Component.empty();
                    ticks = POLL_TICKS;
                    rebuildWidgets();
                });
        tabs.select(tab, false);
        layer.add(tabs);
        int tabsH = tabs.height() + Spacing.SM;
        Rect content = Rect.of(in.x(), in.y() + tabsH, in.w(), in.h() - tabsH);
        if (tab == TAB_WRITE) initWrite(content);
        else mine.build(content, layer, this::rebuildWidgets);

        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        add(
                new UIButton(UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw)[1]);
    }

    void onData(String type, JsonObject o) {
        if (!preview && mine.accept(type, o) && tab == TAB_MINE) rebuildWidgets();
    }

    // ---------------------------------------------------------------- написать

    private void initWrite(Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        boolean bug = FeedbackRules.BUG.equals(FeedbackRules.KINDS.get(kind));
        int infoH = infoHeight(r.w());
        // вид и связь выбираются кнопками (видно всё сразу), как причины жалобы
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, bh, bug ? bh : 0, Flow.flex(1), infoH, bh);
        Rect[] kinds = Flow.row(v[0], Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        for (int i = 0; i < FeedbackRules.KINDS.size(); i++) {
            final int idx = i;
            add(choice("pwp_core.feedback.kind." + FeedbackRules.KINDS.get(i), kind == i, () -> kind = idx), kinds[i]);
        }
        if (bug) {
            int side = Math.max(60, r.w() / 5);
            Rect[] c = Flow.row(v[1], Spacing.XS, Flow.Justify.START, side, side, Flow.flex(1));
            for (int i = 0; i < FeedbackContact.TYPES.size(); i++) {
                final int idx = i;
                add(
                        choice(
                                "pwp_core.feedback.contact_type." + FeedbackContact.TYPES.get(i),
                                contactType == i,
                                () -> contactType = idx),
                        c[i]);
            }
            UITextField nick = new UITextField(
                    Component.translatable("pwp_core.feedback.contact_hint." + FeedbackContact.TYPES.get(contactType)),
                    FeedbackContact.MAX_INPUT);
            nick.value(contactNick);
            nick.responder(s -> contactNick = s);
            add(nick, c[2]);
        }
        // счётчик «0/2000» ваниль рисует под полем (y + высота + 4): место под него — внутри своей строки, иначе он
        // ложился на подпись «К сообщению сами добавятся…» (стенд 30.11, GUI 3)
        int counterH = font.lineHeight + 4;
        box = new MultiLineEditBox(
                font,
                v[2].x(),
                v[2].y(),
                v[2].w(),
                Math.max(font.lineHeight * 2 + 8, v[2].h() - counterH),
                Component.translatable("pwp_core.feedback.placeholder"),
                Component.translatable("pwp_core.feedback.title"));
        box.setCharacterLimit(FeedbackRules.MAX_TEXT);
        box.setValue(text);
        box.setValueListener(s -> text = s);
        addRenderableWidget(box);
        setInitialFocus(box);
        info = v[3];
        send = new UIButton(Component.translatable("pwp_core.feedback.send"), this::send)
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        add(send, v[4]);
    }

    private UIButton choice(String key, boolean selected, Runnable pick) {
        return new UIButton(Component.translatable(key), () -> {
                    pick.run();
                    rebuildWidgets();
                })
                .style(selected ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                .selected(selected);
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
        String contact = FeedbackRules.BUG.equals(k)
                ? FeedbackContact.pack(FeedbackContact.TYPES.get(contactType), contactNick)
                : "";
        if (err == null) err = FeedbackRules.contactError(k, contact);
        if (err != null) {
            setStatus(Component.translatable(err), PWPTheme.Text.DANGER);
            return;
        }
        String log = readLogTail();
        if (preview) {
            LOG.info("[PWPUI] feedback: {}, лог {} байт (preview — без пакета)", k, log.length());
            setStatus(Component.translatable("pwp_core.feedback.sent", "#0"), PWPTheme.Text.ACCENT);
            return;
        }
        if (!contact.isEmpty()) saveContact(contact);
        PacketHandler.INSTANCE.sendToServer(new ProgressData.SendFeedback(k, text.strip(), log, contact));
        setStatus(Component.translatable("pwp_core.feedback.sending"), PWPTheme.Text.MUTED);
        send.setEnabled(false);
    }

    private static Path contactFile() {
        return FMLPaths.CONFIGDIR.get().resolve("pwp_feedback_contact.txt");
    }

    /** Связь вводят один раз: дальше подставляется сама. */
    private void loadContact() {
        Path p = contactFile();
        if (!Files.isRegularFile(p)) return;
        try {
            String packed = Files.readString(p).strip();
            if (!FeedbackContact.valid(packed)) return;
            contactType = FeedbackContact.TYPES.indexOf(FeedbackContact.type(packed));
            contactNick = FeedbackContact.nick(packed);
        } catch (IOException e) {
            LOG.warn("Баг/идея: связь не прочитана", e);
        }
    }

    private static void saveContact(String packed) {
        try {
            Files.writeString(contactFile(), packed);
        } catch (IOException e) {
            LOG.warn("Баг/идея: связь не сохранена", e);
        }
    }

    // ---------------------------------------------------------------- общее

    private void add(UIWidget widget, Rect r) {
        widget.setBounds(r);
        layer.add(widget);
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
    public void added() {
        super.added();
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        if (box != null) box.tick();
        UITextField.tickFocused();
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
        if (preview || tab != TAB_MINE || Minecraft.getInstance().getConnection() == null) return;
        if (++ticks < POLL_TICKS) return;
        ticks = 0;
        mine.request();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        UIDraw.glass(g, panel, 1F, false);
        if (tab == TAB_WRITE) {
            UIDraw.lines(g, font, UIDraw.wrap(font, infoText(), info.w(), 0), info, false, PWPTheme.Text.MUTED, false);
        }
        super.render(g, mouseX, mouseY, partialTick);
        // белую рамку ванильного поля перекрываем рамкой UI-кита — как у остальных полей ввода
        if (box != null) {
            UIDraw.outline(
                    g,
                    Rect.of(box.getX(), box.getY(), box.getWidth(), box.getHeight()),
                    box.isFocused() ? Styles.Input.BORDER_FOCUS : Styles.Input.BORDER);
        }
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        // ответ сервера — строкой под панелью, как у «Сообщества»
        if (tab == TAB_WRITE && !statusText.getString().isEmpty()) {
            Font display = PWPTheme.Fonts.display();
            UIDraw.text(
                    g,
                    display,
                    UIDraw.ellipsize(display, statusText, panel.w() - 2 * Spacing.SM),
                    panel.x() + Spacing.SM,
                    panel.bottom() + 2,
                    statusColor,
                    false);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — ДО поля ввода (AGENTS «UI»: экраны с полем обрабатывают Esc сами)
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (UITextField.hasFocus()) UITextField.clearFocus();
            else onClose();
            return true;
        }
        if (UITextField.hasFocus() && UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        if (box != null && box.isFocused() && box.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        UITextField.clearFocus();
        if (layer.mouseClicked(mx, my, button)) {
            // поле связи взяло фокус — большое поле текста его отдаёт, иначе буквы идут в оба
            if (UITextField.hasFocus()) setFocused(null);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (layer.mouseDragged(mx, my, button, dx, dy)) return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        UITextField.clearFocus();
        Minecraft.getInstance().setScreen(parent);
    }
}

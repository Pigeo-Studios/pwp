package com.pwp.cosmetics.gui;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.util.Parse;
import com.pwp.coreclient.admin.AdminForm;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.AdminActions;
import com.pwp.coreclient.network.data.CosmeticAdmin;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.client.CosmeticBadges;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Меню PWP» → Админ → «Косметика» (этап 8 беты, ADMIN+): завести предмет каталога (ствол — display своего
 * ганпака, титул, нашивка) с ценой в Coins и выдать его игроку (ник из онлайна или uuid) или всем участникам беты.
 * Без SQL и команд. Права проверяет сервер в каждом пакете ({@link CosmeticAdmin} → {@code AdminAction.run} с
 * аудитом); форма — {@link AdminForm}, проверка полей — та же {@link CosmeticRules#validate}, что на сервере.
 * Тест-стенд: {@code /pwpui open cosmetics.admin} (пакеты не уходят).
 */
@OnlyIn(Dist.CLIENT)
public class CosmeticAdminScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(CosmeticAdminScreen.class);
    private static final String[] SLOTS = {CosmeticRules.WEAPON, CosmeticRules.TITLE, CosmeticRules.PATCH};
    private static final CosmeticRules.Rarity[] RARITIES = CosmeticRules.Rarity.values();

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final UITextField id = new UITextField(Component.literal("ak74_tiger"), 48);
    private final UITextField name = new UITextField(Component.translatable("pwp_cosmetics.admin.name"), 64);
    private final UITextField gun = new UITextField(Component.literal("cib:ak74"), 96);
    private final UITextField display = new UITextField(Component.literal("pwp:ak74_tiger_display"), 96);
    private final UITextField price = new UITextField(Component.literal("0"), 6);
    private final UITextField target = new UITextField(Component.translatable("pwp_cosmetics.admin.target"), 36);
    private final UITextField grantId = new UITextField(Component.translatable("pwp_cosmetics.admin.skin"), 48);
    private int slot;
    private int rarity;
    private int icon;
    private int onlinePick = -1;
    private Component status = Component.empty();
    private int statusColor = PWPTheme.Text.MUTED;
    private Rect body = Rect.of(0, 0, 0, 0);

    public CosmeticAdminScreen(Screen parent) {
        this(parent, false);
    }

    private CosmeticAdminScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_cosmetics.admin.title"));
        this.parent = parent;
        this.preview = preview;
        price.value(String.valueOf(CosmeticRules.defaultPrice(RARITIES[rarity].name())));
    }

    /** Тест-стенд UI: без пакетов. */
    public static CosmeticAdminScreen preview() {
        return new CosmeticAdminScreen(null, true);
    }

    @Override
    protected void init() {
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int w = Math.min(Spacing.SETTINGS_MAX_W, width - 2 * m);
        body = Rect.of((width - w) / 2, top + Spacing.XS, w, height - top - footer - Spacing.SM);
        layer.add(form().build(body));
    }

    private AdminForm form() {
        String s = SLOTS[slot];
        AdminForm f = new AdminForm()
                .section(Component.translatable("pwp_cosmetics.admin.section.item"))
                .control(Component.translatable("pwp_cosmetics.admin.id"), id)
                .control(Component.translatable("pwp_cosmetics.admin.name"), name)
                .control(
                        Component.translatable("pwp_cosmetics.admin.slot"),
                        new UIChoice(() -> Component.translatable("pwp_cosmetics.slot." + SLOTS[slot]), dd -> {
                            slot = Math.floorMod(slot + dd, SLOTS.length);
                            rebuildWidgets();
                        }))
                .control(
                        Component.translatable("pwp_cosmetics.admin.rarity"),
                        new UIChoice(
                                () -> Component.translatable("pwp_cosmetics.rarity." + RARITIES[rarity].name()),
                                dd -> rarity = Math.floorMod(rarity + dd, RARITIES.length)));
        if (s.equals(CosmeticRules.WEAPON)) {
            UIButton fromHand = new UIButton(Component.translatable("pwp_cosmetics.admin.from_hand"), this::fromHand)
                    .style(UIButton.Style.DARK);
            f.control(Component.translatable("pwp_cosmetics.admin.gun"), gun, fromHand)
                    .control(Component.translatable("pwp_cosmetics.admin.display"), display);
        } else if (s.equals(CosmeticRules.PATCH)) {
            f.control(Component.translatable("pwp_cosmetics.admin.icon"), new PatchChoice());
        }
        UIButton byRarity = new UIButton(
                        Component.translatable("pwp_cosmetics.admin.price_default"),
                        () -> price.value(String.valueOf(CosmeticRules.defaultPrice(RARITIES[rarity].name()))))
                .style(UIButton.Style.DARK);
        f.control(Component.translatable("pwp_cosmetics.admin.price"), price, byRarity)
                .buttons(new UIButton(Component.translatable("pwp_cosmetics.admin.save"), this::save)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .paragraph(() -> Component.translatable("pwp_cosmetics.admin.license"), () -> PWPTheme.Text.MUTED)
                .gap()
                .section(Component.translatable("pwp_cosmetics.admin.section.grant"));
        UIButton online = new UIButton(onlineLabel(), this::nextOnline).style(UIButton.Style.DARK);
        f.control(Component.translatable("pwp_cosmetics.admin.target"), target, online)
                .control(Component.translatable("pwp_cosmetics.admin.skin"), grantId)
                .buttons(
                        new UIButton(Component.translatable("pwp_cosmetics.admin.grant"), () -> grant(false))
                                .style(UIButton.Style.ACCENT),
                        new UIButton(Component.translatable("pwp_cosmetics.admin.grant_beta"), () -> grant(true))
                                .style(UIButton.Style.DARK))
                .text(() -> status, () -> statusColor);
        return f;
    }

    /** Ник из онлайна по кругу (кнопка рядом с полем «Игрок»). */
    private List<String> onlineNames() {
        List<String> out = new ArrayList<>();
        var conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            for (var info : conn.getOnlinePlayers()) out.add(info.getProfile().getName());
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private Component onlineLabel() {
        List<String> names = onlineNames();
        if (names.isEmpty()) return Component.translatable("pwp_cosmetics.admin.online_none");
        return Component.translatable("pwp_cosmetics.admin.online", names.size());
    }

    private void nextOnline() {
        List<String> names = onlineNames();
        if (names.isEmpty()) return;
        onlinePick = (onlinePick + 1) % names.size();
        target.value(names.get(onlinePick));
    }

    /** Ствол в руке: GunId и его текущий display (вид предварительно ставят {@code /pwpskin try <display>}). */
    private void fromHand() {
        var p = Minecraft.getInstance().player;
        ItemStack st = p == null ? ItemStack.EMPTY : p.getMainHandItem();
        CompoundTag tag = st.getTag();
        if (tag == null || !tag.contains("GunId", 8)) {
            status(Component.translatable("pwp_cosmetics.admin.error.gun"), true);
            return;
        }
        gun.value(tag.getString("GunId"));
        String disp = tag.getString(com.pwp.api.cosmetics.WeaponSkin.DISPLAY_TAG);
        if (!disp.isEmpty()) display.value(disp);
    }

    private CosmeticAdmin.SaveItem item() {
        String s = SLOTS[slot];
        String model =
                switch (s) {
                    case CosmeticRules.WEAPON -> CosmeticRules.DISPLAY_PREFIX
                            + display.value().trim();
                    case CosmeticRules.PATCH -> CosmeticRules.PATCH_PREFIX + CosmeticRules.PATCH_ICONS.get(icon);
                    default -> "";
                };
        return new CosmeticAdmin.SaveItem(
                id.value().trim().toLowerCase(Locale.ROOT),
                name.value().trim(),
                s,
                RARITIES[rarity].name(),
                s.equals(CosmeticRules.WEAPON) ? gun.value().trim() : "",
                model,
                Parse.intOr(price.value().trim(), -1));
    }

    private void save() {
        CosmeticAdmin.SaveItem it = item();
        String err = CosmeticRules.validate(new CosmeticRules.Item(
                it.skinId(), it.name(), it.slot(), it.rarity(), it.weaponTag(), it.modelPath(), it.price()));
        if (err != null) {
            status(Component.translatable(err), true);
            return;
        }
        if (preview) {
            LOG.info("[PWPUI] cosmetics.admin: сохранение {} не отправлено (превью)", it.skinId());
            status(Component.translatable("pwp_cosmetics.admin.saved", it.skinId()), false);
            return;
        }
        status(Component.translatable("pwp_cosmetics.admin.sending"), false);
        AdminActions.cosmeticSave(it, r -> {
            if (r.success()) {
                grantId.value(it.skinId());
                status(Component.translatable("pwp_cosmetics.admin.saved", it.skinId()), false);
            } else {
                status(Component.translatable(r.error()), true);
            }
        });
    }

    private void grant(boolean beta) {
        String skin = grantId.value().trim().toLowerCase(Locale.ROOT);
        if (!CosmeticRules.validSkinId(skin)) {
            status(Component.translatable("pwp_cosmetics.admin.error.skin"), true);
            return;
        }
        if (!beta && CosmeticRules.target(target.value()) == CosmeticRules.TargetKind.BAD) {
            status(Component.translatable("pwp_cosmetics.admin.error.target"), true);
            return;
        }
        if (preview) {
            LOG.info("[PWPUI] cosmetics.admin: выдача {} не отправлена (превью)", skin);
            status(Component.translatable("pwp_cosmetics.admin.granted", skin), false);
            return;
        }
        status(Component.translatable("pwp_cosmetics.admin.sending"), false);
        AdminActions.cosmeticGrant(
                new CosmeticAdmin.Grant(skin, beta ? "" : target.value().trim(), beta), r -> {
                    if (r.success()) status(Component.translatable("pwp_cosmetics.admin.granted", skin), false);
                    else status(Component.translatable(r.error()), true);
                });
    }

    private void status(Component c, boolean error) {
        status = c;
        statusColor = error ? PWPTheme.Text.DANGER : PWPTheme.Text.ACCENT;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, d, 1F, title);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        PWPChrome.footer(g, font, width, height, d, Component.translatable("pwp_core.stats.hint"), null);
    }

    @Override
    public void tick() {
        super.tick();
        UITextField.tickFocused();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — до поля: снять фокус, второй Esc — закрыть
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && UITextField.hasFocus()) {
            UITextField.clearFocus();
            return true;
        }
        if (UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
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
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public void removed() {
        super.removed();
        UITextField.clearFocus();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Значок нашивки по кругу: сама картинка и её id; ЛКМ — следующий, ПКМ — предыдущий. */
    private final class PatchChoice extends UIWidget {
        PatchChoice() {
            super(0, 0, 0, 0);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Rect r = bounds();
            boolean hover = isMouseOver(mouseX, mouseY);
            UIDraw.rect(g, r, hover ? Styles.Control.BG_HOVER : Styles.Input.BG);
            UIDraw.outline(g, r, Styles.Input.BORDER);
            Font font = font();
            int size = Math.min(r.h() - 2, Spacing.ICON_SIZE);
            String ic = CosmeticRules.PATCH_ICONS.get(icon);
            CosmeticBadges.patch(g, ic, r.x() + Spacing.XS, r.y() + (r.h() - size) / 2, size);
            Component label = Component.literal("‹ " + ic + " ›");
            int tx = r.x() + Spacing.XS + size + Spacing.XS;
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, label, r.right() - tx - Spacing.XS),
                    tx,
                    r.y() + (r.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.BODY,
                    false);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!isMouseOver(mx, my)) return false;
            icon = Math.floorMod(icon + (button == 1 ? -1 : 1), CosmeticRules.PATCH_ICONS.size());
            return true;
        }
    }
}

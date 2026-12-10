package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.hub.HubRailItem;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Экран «Сообщество» одним окном ({@code docs/CLAN_PARTY_STYLE_PLAN.md} §3.1): колонка разделов слева у «Главной» и
 * у старых экранов друзей, пати, клана и турниров. Переход по колонке заменяет экран, а не кладёт его в стопку: Esc
 * из любого раздела возвращает туда, откуда «Сообщество» открыли.
 */
@OnlyIn(Dist.CLIENT)
public final class SocialHub {
    private SocialHub() {}

    /** Разделы в порядке колонки. lang — {@code pwp_core.social.section.<имя>}. */
    public enum Section {
        HOME(UIIcon.PLAY),
        FRIENDS(UIIcon.PROFILE),
        PARTY(UIIcon.SUPPORT),
        CLAN(UIIcon.SHIELD),
        TOURNAMENTS(UIIcon.STAR);

        public final UIIcon icon;

        Section(UIIcon icon) {
            this.icon = icon;
        }

        public Component title() {
            return Component.translatable("pwp_core.social.section." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** Экран раздела; {@code root} — куда вернуться по Esc. */
    public static Screen screen(Section s, Screen root) {
        return switch (s) {
            case HOME -> new SocialHubScreen(root);
            case FRIENDS -> new PWPFriendsScreen(root).inHub(s);
            case PARTY -> new PWPPartyScreen(root).inHub(s);
            case CLAN -> new PWPClanScreen(root).inHub(s);
            case TOURNAMENTS -> new PWPTournamentScreen(root).inHub(s);
        };
    }

    /** Открыть раздел поверх текущего экрана. */
    public static Screen open(Section s, Screen parent) {
        return screen(s, parent);
    }

    /** Узкая колонка — одни значки (подпись — подсказкой). */
    public static final int RAIL_COMPACT = Spacing.ICON_SIZE + 2 * Spacing.SM;

    /**
     * Ширина колонки: полная (значок + название), если содержимому справа остаётся его обычная ширина
     * ({@code Spacing.MENU_WIDTH_MAX * 2}); иначе узкая из значков — старые экраны друзей, пати и клана не ужимаются
     * ради колонки (на GUI 3 при 1600×900 полная съедала у них кнопки до «В па…»).
     */
    public static int railWidth(int width, int available) {
        int full = Math.max(84, Math.min(130, width / 6));
        return available - full - Spacing.SM >= Spacing.MENU_WIDTH_MAX * 2 ? full : RAIL_COMPACT;
    }

    /** Высота пункта колонки. */
    public static int itemHeight() {
        return Spacing.BUTTON_HEIGHT;
    }

    /**
     * Колонка разделов в {@code r}: выбранный — {@code current}, клик по другому заменяет экран разделом с тем же
     * {@code root}. В превью переход выключен (галерея не открывает живые экраны).
     */
    public static void rail(UILayer layer, Rect r, Section current, Screen root, boolean preview) {
        int y = r.y();
        int h = itemHeight();
        for (Section s : Section.values()) {
            if (y + h > r.bottom()) break;
            Runnable go = () -> {
                if (s == current || preview) return;
                Minecraft.getInstance().setScreen(screen(s, root));
            };
            UIWidget item = r.w() <= RAIL_COMPACT
                    ? new RailIcon(s, count(s, preview), () -> s == current, go)
                    : new HubRailItem(s.icon, s.title(), count(s, preview), () -> s == current, go);
            item.setBounds(Rect.of(r.x(), y, r.w(), h));
            layer.add(item);
            y += h + 2;
        }
    }

    /** Пункт узкой колонки: значок, подсказка с названием, точка «есть новое»; выбор — как у {@link HubRailItem}. */
    static final class RailIcon extends UIWidget {
        private final Section section;
        private final int count;
        private final BooleanSupplier selected;
        private final Runnable onPress;
        private final UIAnim hover = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
        private boolean hoverSound;

        RailIcon(Section section, int count, BooleanSupplier selected, Runnable onPress) {
            super(0, 0, 0, 0);
            this.section = section;
            this.count = count;
            this.selected = selected;
            this.onPress = onPress;
            Component tip = count > 0 ? section.title().copy().append("  " + count) : section.title();
            tooltip(UITooltip.Content.of(tip));
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean over = isMouseOver(mouseX, mouseY);
            boolean sel = selected.getAsBoolean();
            hoverSound = UISound.hoverEdge(hoverSound, over && !sel);
            float h = hover.to(over ? 1F : 0F).value();
            Rect r = bounds();
            if (sel) UIDraw.rect(g, r, UIDraw.fade(0x26FFFFFF, opacity));
            if (h > 0.01F) UIDraw.rect(g, r, UIDraw.fade(0x14FFFFFF, opacity * h));
            if (sel) UIDraw.rect(g, Rect.of(r.x(), r.y(), 2, r.h()), UIDraw.fade(Colors.ACCENT, opacity));
            int is = Spacing.ICON_SIZE;
            int color = sel ? Colors.ACCENT : Colors.lerp(PWPTheme.Text.MUTED, Colors.ACCENT, h * 0.5F);
            UIDraw.icon(
                    g,
                    section.icon,
                    r.x() + (r.w() - is) / 2,
                    r.y() + (r.h() - is) / 2,
                    is,
                    UIDraw.fade(color, opacity));
            if (count > 0) {
                int d = 4;
                UIDraw.rect(g, Rect.of(r.right() - d - 3, r.y() + 3, d, d), UIDraw.fade(Colors.ACCENT, opacity));
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button != 0 || !isMouseOver(mx, my)) return false;
            if (!selected.getAsBoolean()) UISound.click();
            onPress.run();
            return true;
        }
    }

    /** Число у пункта: друзья в сети, люди в пати, ждущие ответа в клане. 0 — без числа. */
    static int count(Section s, boolean preview) {
        if (preview) {
            return switch (s) {
                case FRIENDS -> 2;
                case CLAN -> 1;
                default -> 0;
            };
        }
        return switch (s) {
            case FRIENDS -> ClientFriends.state().onlineCount();
            case PARTY -> ClientParty.state().inParty()
                    ? ClientParty.state().members().size()
                    : 0;
            case CLAN -> {
                ClientClan.State st = ClientClan.state();
                yield st.clan() != null
                        ? st.clan().requests().size()
                        : st.invites().size();
            }
            default -> 0;
        };
    }
}

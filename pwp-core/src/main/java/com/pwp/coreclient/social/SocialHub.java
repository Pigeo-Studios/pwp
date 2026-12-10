package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.hub.HubRailItem;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.Locale;
import net.minecraft.client.Minecraft;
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

    /** Ширина колонки разделов при ширине экрана {@code width}. */
    public static int railWidth(int width) {
        return Math.max(84, Math.min(130, width / 6));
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
            HubRailItem item = new HubRailItem(s.icon, s.title(), count(s, preview), () -> s == current, () -> {
                if (s == current || preview) return;
                Minecraft.getInstance().setScreen(screen(s, root));
            });
            item.setBounds(Rect.of(r.x(), y, r.w(), h));
            layer.add(item);
            y += h + 2;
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

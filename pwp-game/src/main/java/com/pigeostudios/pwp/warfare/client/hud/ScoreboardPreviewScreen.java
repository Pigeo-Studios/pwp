package com.pigeostudios.pwp.warfare.client.hud;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Табло Tab на фикстуре ({@code warfare.scoreboard}, этап 0.8): тот же {@link ScoreboardOverlay#render}, что в матче,
 * на данных {@link ScoreboardOverlay#setPreviewState}. Две команды по три отряда, раненый, командир, свои очки; «пустые
 * данные» — команды без игроков, «длинные строки» — длинные ники и названия отрядов. Без пакетов; на выходе данные
 * превью стираются (живое табло запросит свои при следующем Tab).
 */
@OnlyIn(Dist.CLIENT)
public final class ScoreboardPreviewScreen extends Screen {
    public ScoreboardPreviewScreen() {
        super(Component.literal("scoreboard"));
    }

    @Override
    protected void init() {
        ScoreboardOverlay.setPreviewState(fixture(UiGallery.emptyData(), UiGallery.longStrings(), UiGallery.maxRows()));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        // «мир» за табло: тёмный градиент, чтобы было видно стекло панели
        g.fillGradient(0, 0, width, height, PWPTheme.Colors.SURFACE_LIGHT, PWPTheme.Colors.BACKGROUND);
        ScoreboardOverlay.render(g, width, height);
    }

    @Override
    public void removed() {
        ScoreboardOverlay.setPreviewState(null);
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Данные табло в формате ответа {@code ScoreboardData}. */
    static JsonObject fixture(boolean empty, boolean longs, boolean max) {
        JsonObject o = new JsonObject();
        o.addProperty("viewer", "BLUE");
        o.addProperty("map", "takmachka");
        o.addProperty("mode", "aas");
        o.addProperty("blueFaction", "russia");
        o.addProperty("redFaction", "ukraine");
        o.addProperty("blueTickets", 214);
        o.addProperty("redTickets", 187);
        // время боя для кадра (как на F_0655: 00:29:37); в живой игре — от ClientData.matchStartTime
        o.addProperty("previewElapsedSec", 29 * 60 + 37);
        JsonArray blue = new JsonArray();
        JsonArray red = new JsonArray();
        if (!empty) {
            String[] squads = {
                longs ? "Штурмовая группа «Северный рубеж» особого назначения" : "Альфа",
                "Браво",
                "Танкисты",
                "Чарли",
                "Дельта",
                "Командование"
            };
            String[] roles = {"officer", "rifleman", "medic", "lmg", "lat", "marksman", "rifleman", "crewman"};
            int n = 0;
            // «максимум строк»: 6 отрядов по 9 (50 своих) и 50 врагов — проверка резерва «…и ещё N»
            int squadCount = max ? squads.length : 3;
            for (int s = 0; s < squadCount; s++) {
                int size = max ? (s == squadCount - 1 ? 5 : 9) : (s == 2 ? 2 : 4);
                for (int i = 0; i < size; i++, n++) {
                    String nick = longs ? "VeryLongNicknameX" + n : "Player" + (n + 1);
                    blue.add(row(nick, squads[s], s + 1, i == 0, roles[n % roles.length], n, i == 2 && s == 0));
                }
            }
            for (int i = 0; i < (max ? 50 : 9); i++)
                red.add(row((longs ? "EnemyLongNickname" : "Enemy") + (i + 1), "", 0, false, "", i, false));
        }
        o.add("BLUE", blue);
        o.add("RED", red);
        JsonObject me = new JsonObject();
        me.addProperty("captures", 2);
        me.addProperty("vehicles", 1);
        me.addProperty("logistics", 600);
        me.addProperty("healing", 4);
        o.add("me", me);
        return o;
    }

    private static JsonObject row(
            String name, String squad, int squadId, boolean leader, String role, int seed, boolean downed) {
        JsonObject p = new JsonObject();
        p.addProperty("name", name);
        p.addProperty("squad", squad);
        p.addProperty("squadId", squadId);
        p.addProperty("leader", leader);
        p.addProperty("role", role);
        p.addProperty("kills", (seed * 3) % 7);
        p.addProperty("deaths", (seed * 5) % 4);
        p.addProperty("revives", seed % 3);
        p.addProperty("assists", (seed * 2) % 5);
        p.addProperty("score", 40 + (seed * 37) % 260);
        p.addProperty("ping", 20 + (seed * 53) % 240);
        p.addProperty("downed", downed);
        return p;
    }
}

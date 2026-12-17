package com.pwp.coreclient.gui.screens;

import com.mojang.blaze3d.platform.NativeImage;
import com.pwp.coreclient.gui.screens.tabs.HomeTabRenderer;
import com.pwp.coreclient.gui.screens.tabs.LeaderTabRenderer;
import com.pwp.coreclient.gui.screens.tabs.LobbyBackend;
import com.pwp.coreclient.gui.screens.tabs.LobbyTab;
import com.pwp.coreclient.gui.screens.tabs.LobbyTabView;
import com.pwp.coreclient.gui.screens.tabs.PlayTabRenderer;
import com.pwp.coreclient.gui.screens.tabs.ProfileTabRenderer;
import com.pwp.coreclient.gui.screens.tabs.VoteTabRenderer;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.hub.HubRailItem;
import com.pwp.coreclient.hub.PwpHub;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Лобби PWP — как «Меню PWP» (решение владельца 09.12, docs/ui-mocks/lobby.md): сверху полоса с ником, уровнем и
 * Coins, слева колонка разделов (Главная, Голосование, Матчи — если идут, Лидеры, Профиль; ниже — «Стрельбище» и
 * «Меню PWP»), справа — раздел ({@link LobbyTabView}), снизу — онлайн и подготовка матча. Всё состояние — из
 * {@link LobbyStatePacket} (сервер шлёт раз в секунду и при изменениях); раскладка — в {@link #init()} через Rect.
 */
public class PWPLobbyScreen extends Screen {
    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(PWPLobbyScreen.class);

    private static PWPLobbyScreen instance;
    private static final Map<String, ResourceLocation> imageCache = new HashMap<>();

    private static final long OPEN_FADE_MS = 200;

    private LobbyTab currentTab = LobbyTab.IGRA;
    private final UILayer layer = new UILayer();
    private Rect content;
    /** Раздел «Матчи» в колонке — когда матчи идут (пересборка колонки при смене). */
    private boolean matchesShown;
    /** Бой собран или идёт: вкладка голосования подписана «Матч». */
    private boolean matchPhase;

    // вкладки
    private final PlayTabRenderer playTab = new PlayTabRenderer();
    private final VoteTabRenderer voteTab = new VoteTabRenderer();
    private final LeaderTabRenderer leaderTab = new LeaderTabRenderer();
    private final ProfileTabRenderer profileTab = new ProfileTabRenderer();
    /** Первая вкладка — «Главная»: что сейчас, главное действие, матчи (playTab), профиль и лидеры коротко. */
    private final HomeTabRenderer homeTab = new HomeTabRenderer(this::switchTab, this::openHub);

    private LobbyStatePacket lastState;
    private int onlinePlayers = 0;
    private int prevPacketPhase = -1;

    // GUI не открывается принудительно, если игрок сам закрыл его в этой фазе (закрытие привязано к фазе голосования)
    private static int closedPhase = -1;
    private static int lastSeenPhase = -1;

    private final long openTime;
    /**
     * Клики глушатся первые {@link #OPEN_FADE_MS} после каждого показа (и после возврата из дочернего экрана —
     * стрельбища, «Меню PWP»): второй клик, начатый там, иначе попадал в плитку «Главной» под мышью — в «Профиль».
     */
    private long clickGuardFrom;

    private long tabSwitchTime = -1;
    /** Тест-стенд UI: ничего не отправляется на сервер, данные — из фикстур. */
    private boolean preview;

    private String previewUuid;

    public PWPLobbyScreen() {
        super(Component.translatable("pwp_core.lobby.title"));
        openTime = System.currentTimeMillis();
        instance = this;
    }

    @Override
    public void onClose() {
        super.onClose();
        if (preview) return;
        closedPhase = lastSeenPhase;
        instance = null;
    }

    /**
     * Панель сбоку от разделов (макеты «чат и кто здесь», {@code docs/ui-mocks/lobby-chat.md}): забирает часть области
     * разделов в {@link #layout} и рисует себя поверх. Только превью; после выбора варианта — живая реализация.
     */
    public interface SidePanel {
        /** Разметка: {@code content} — область разделов; вернуть, что остаётся разделам. */
        Rect layout(Rect content, int screenW, int screenH);

        void render(GuiGraphics g, int mx, int my, float pt);

        default boolean mouseClicked(double mx, double my, int button) {
            return false;
        }
    }

    private SidePanel side;

    /** Превью лобби с панелью макета ({@link SidePanel}). */
    public static PWPLobbyScreen preview(
            LobbyStatePacket state,
            java.util.function.Supplier<com.google.gson.JsonObject> leaderboard,
            java.util.function.Function<String, com.google.gson.JsonObject> profile,
            LobbyTab tab,
            SidePanel side) {
        PWPLobbyScreen s = preview(state, leaderboard, profile, tab);
        s.side = side;
        return s;
    }

    /**
     * Экран лобби для тест-стенда UI ({@code /pwpui}): действия уходят в {@link LobbyBackend#PREVIEW}
     * (в сеть ничего не отправляется), лидеры/профиль — из переданных фикстур (null — «пусто»),
     * автооткрытие/статика экземпляра не трогаются.
     */
    public static PWPLobbyScreen preview(
            LobbyStatePacket state,
            java.util.function.Supplier<com.google.gson.JsonObject> leaderboard,
            java.util.function.Function<String, com.google.gson.JsonObject> profile,
            LobbyTab tab) {
        PWPLobbyScreen prev = instance;
        PWPLobbyScreen s = new PWPLobbyScreen();
        instance = prev; // превью не участвует в авто-открытии по пакетам
        s.preview = true;
        s.previewUuid = "00000000-0000-0000-0000-000000000000";
        s.playTab.setBackend(LobbyBackend.PREVIEW);
        s.homeTab.setBackend(LobbyBackend.PREVIEW);
        s.homeTab.setPreviewSources(
                profile != null ? profile : uuid -> null,
                leaderboard != null ? leaderboard : () -> null,
                () -> s.previewUuid);
        s.voteTab.setBackend(LobbyBackend.PREVIEW);
        s.leaderTab.setBackend(LobbyBackend.PREVIEW);
        s.profileTab.setBackend(LobbyBackend.PREVIEW);
        s.leaderTab.setPreviewSource(leaderboard != null ? leaderboard : () -> null);
        s.leaderTab.setMyUuid(() -> s.previewUuid);
        s.profileTab.setPreviewSource(profile != null ? profile : uuid -> null);
        s.applyState(state, false);
        if (tab != null) {
            s.currentTab = LobbyTab.IGRA;
            s.switchTab(tab);
        }
        return s;
    }

    /** Единственный источник данных GUI — серверный state-пакет (каждую секунду + при изменениях). */
    public static void updateLobbyState(LobbyStatePacket pkt) {
        boolean screenOpen = instance != null && !instance.isMinecraftScreenInvalid();
        // Закрытие привязано к фазе: как только фаза сменилась — забываем, что игрок закрывал GUI
        if (pkt.phase != closedPhase) closedPhase = -1;

        if (!screenOpen) {
            boolean open = pkt.requestOpen;
            if (open) {
                // Вход на сервер: открыть, но уважать явный отказ игрока в этом голосовании
                if (isVotePhase(pkt.phase) && !hasVotedInPhase(pkt) && closedPhase == pkt.phase) {
                    open = false;
                }
            } else {
                // Экран закрыт: не спамим по КД. Открываем только при переходе в фазу матча
                // или если игрок уже голосовал в этой фазе (показать прогресс/итоги)
                open = pkt.phase != lastSeenPhase
                        && closedPhase != pkt.phase
                        && (isMatchPhase(pkt.phase) || (isVotePhase(pkt.phase) && hasVotedInPhase(pkt)));
            }
            lastSeenPhase = pkt.phase;
            // на стрельбище меню само не всплывает — только клавишей (LobbyQuiet)
            if (open && !com.pwp.api.lobby.LobbyQuiet.autoOpen(com.pwp.coreclient.lobby.LobbyHud.atRange())) {
                open = false;
            }
            if (open) {
                ensureOpenOrCreate(s -> s.applyState(pkt, false));
            }
        } else {
            lastSeenPhase = pkt.phase;
            instance.applyState(pkt, true);
        }
    }

    private static boolean isVotePhase(int phase) {
        return phase == LobbyStatePacket.PHASE_MAP_VOTE
                || phase == LobbyStatePacket.PHASE_MODE_VOTE
                || phase == LobbyStatePacket.PHASE_FACTION_VOTE;
    }

    private static boolean isMatchPhase(int phase) {
        return phase == LobbyStatePacket.PHASE_MATCH_STARTING || phase == LobbyStatePacket.PHASE_MATCH_PLAYING;
    }

    private static boolean hasVotedInPhase(LobbyStatePacket pkt) {
        return switch (pkt.phase) {
            case LobbyStatePacket.PHASE_MAP_VOTE -> pkt.myMapVote >= 0;
            case LobbyStatePacket.PHASE_MODE_VOTE -> pkt.myModeVote >= 0;
            case LobbyStatePacket.PHASE_FACTION_VOTE -> pkt.myFaction1 >= 0 || pkt.myFaction2 >= 0;
            default -> false;
        };
    }

    private void applyState(LobbyStatePacket pkt, boolean screenWasOpen) {
        // Автовыбор вкладки при первом состоянии (вход/автооткрытие) — ручной выбор игрока не перезаписываем
        if (lastState == null) {
            currentTab = switch (pkt.phase) {
                case LobbyStatePacket.PHASE_MAP_VOTE,
                        LobbyStatePacket.PHASE_MODE_VOTE,
                        LobbyStatePacket.PHASE_FACTION_VOTE -> LobbyTab.GOLOSOVANIE;
                default -> LobbyTab.IGRA;
            };
        }
        lastState = pkt;
        onlinePlayers = pkt.onlinePlayers;
        if (content != null && (matchesShown != (pkt.matchCount > 0) || matchPhase != isMatchPhase(pkt))) {
            if (pkt.matchCount == 0 && currentTab == LobbyTab.MATCHI) currentTab = LobbyTab.IGRA;
            init(Minecraft.getInstance(), width, height);
        }
        playTab.applyState(pkt);
        homeTab.applyState(pkt);
        voteTab.applyState(pkt);

        // Тост — только если игрок уже сидит в GUI (иначе экран откроется сам и тост будет дублем)
        if (screenWasOpen && prevPacketPhase >= 0 && pkt.phase != prevPacketPhase) {
            String key =
                    switch (pkt.phase) {
                        case LobbyStatePacket.PHASE_MAP_VOTE -> "pwp_core.lobby.toast.map_vote";
                        case LobbyStatePacket.PHASE_MODE_VOTE -> "pwp_core.lobby.toast.mode_vote";
                        case LobbyStatePacket.PHASE_FACTION_VOTE -> "pwp_core.lobby.toast.faction_vote";
                        default -> null;
                    };
            if (key != null) {
                com.pwp.coreclient.ui.UIToast.show(
                        Component.translatable(key), com.pwp.coreclient.ui.UIToast.Kind.INFO);
            }
        }
        prevPacketPhase = pkt.phase;
    }

    private static void ensureOpenOrCreate(java.util.function.Consumer<PWPLobbyScreen> init) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (instance == null || instance.isMinecraftScreenInvalid()) {
            PWPLobbyScreen s = new PWPLobbyScreen();
            init.accept(s);
            mc.setScreen(s);
        } else {
            init.accept(instance);
        }
    }

    /**
     * Выход с сервера: забыть фазы прошлого лобби. Иначе номер фазы, закрытой на прошлом сервере, глушил
     * автопоказ меню в той же фазе после переподключения.
     */
    public static void resetSession() {
        closedPhase = -1;
        lastSeenPhase = -1;
    }

    /**
     * Открыть лобби явно (клавиша «Меню лобби», кнопка в паузе, старт голосования) с
     * последним состоянием из {@link LobbyStatePacket}; снимает «игрок закрыл в этой фазе».
     */
    public static void openManually(LobbyStatePacket pkt) {
        closedPhase = -1;
        ensureOpenOrCreate(s -> {
            if (pkt != null) s.applyState(pkt, false);
        });
    }

    @Override
    public boolean keyPressed(int key, int scan, int mod) {
        // клавиши вкладки (цифры 1–9 в голосовании) — если не печатаем в поле ввода
        if (!(getFocused() instanceof net.minecraft.client.gui.components.EditBox) && view().keyPressed(key, scan, mod))
            return true;
        // та же клавиша «Меню лобби» закрывает экран (если не печатаем в поле ввода)
        if (!preview
                && com.pwp.coreclient.lobby.LobbyHud.LOBBY_KEY.matches(key, scan)
                && !(getFocused() instanceof net.minecraft.client.gui.components.EditBox)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mod);
    }

    private boolean isMinecraftScreenInvalid() {
        return Minecraft.getInstance().screen != this;
    }

    public static ResourceLocation getTexture(String mapName, String worldPath, String prefix) {
        if (worldPath == null || worldPath.isEmpty()) return null;
        // Ключ по worldPath — у каждой карты своя иконка (mapName всегда "preview")
        String key = prefix + Integer.toHexString(worldPath.hashCode());
        if (imageCache.containsKey(key)) return imageCache.get(key);
        // worldPath — путь на диске СЕРВЕРА: icon.png рядом есть только на стенде (клиент и сервер на одном ПК).
        // У игрока — картинка карты из мода (та же, что у тактической карты), иначе превью не было бы никогда
        if (!Files.exists(Paths.get(worldPath, "icon.png"))) {
            ResourceLocation bundled = bundledMap(worldPath);
            imageCache.put(key, bundled); // не проверять диск каждый кадр
            return bundled;
        }
        try (FileInputStream in =
                new FileInputStream(Paths.get(worldPath, "icon.png").toFile())) {
            NativeImage img = NativeImage.read(in);
            DynamicTexture tex = new DynamicTexture(img);
            ResourceLocation rl = new ResourceLocation("pwp_core_client", "map_preview/" + key);
            Minecraft.getInstance().getTextureManager().register(rl, tex);
            imageCache.put(key, rl);
            return rl;
        } catch (Exception e) {
            PWP_LOG.warn("PWPLobbyScreen.getTexture: не загружено превью {}", worldPath, e);
            imageCache.put(key, null); // битый файл не перечитывать каждый кадр
            return null;
        }
    }

    /**
     * Картинка карты из ресурсов мода ({@code pwpwarfare:textures/gui/maps/<карта>.png}) по имени папки карты —
     * последней части серверного пути (разделители и Windows, и Linux). Нет такой — null.
     */
    private static ResourceLocation bundledMap(String worldPath) {
        String[] parts = worldPath.replace('\\', '/').split("/");
        String id = parts.length == 0 ? "" : parts[parts.length - 1].toLowerCase(java.util.Locale.ROOT);
        if (!ResourceLocation.isValidPath(id) || id.isEmpty()) return null;
        ResourceLocation rl = new ResourceLocation("pwpwarfare", "textures/gui/maps/" + id + ".png");
        return Minecraft.getInstance().getResourceManager().getResource(rl).isPresent() ? rl : null;
    }

    @Override
    protected void init() {
        super.init();
        clickGuardFrom = System.currentTimeMillis();
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d) + Spacing.SM;
        Rect body = Rect.of(m, top, width - 2 * m, height - top - PWPChrome.footerHeight(d) - Spacing.SM);
        matchesShown = lastState != null && lastState.matchCount > 0;
        matchPhase = lastState != null && isMatchPhase(lastState);

        // колонка разделов — по самому длинному названию, не уже 96 и не шире четверти (как в «Меню PWP»)
        var font = PWPTheme.Fonts.display();
        List<Object[]> rail = new ArrayList<>();
        rail.add(new Object[] {UIIcon.PLAY, "home", LobbyTab.IGRA});
        // вкладка голосования, когда бой уже собран или идёт, показывает матч — и подписана «Матч»
        rail.add(new Object[] {UIIcon.CHECK, matchPhase ? "match" : "vote", LobbyTab.GOLOSOVANIE});
        if (matchesShown) rail.add(new Object[] {UIIcon.MAP, "matches", LobbyTab.MATCHI});
        rail.add(new Object[] {UIIcon.STAR, "leaders", LobbyTab.LIDERY});
        rail.add(new Object[] {UIIcon.PROFILE, "profile", LobbyTab.PROFIL});
        PwpHub.Entry range = rangeEntry();
        if (range != null) rail.add(new Object[] {UIIcon.DIRECT_COMBAT, "range", (Runnable) () -> openEntry(range)});
        rail.add(new Object[] {UIIcon.SETTINGS, "hub", (Runnable) this::openHub});
        int labelW = 0;
        for (Object[] r : rail) labelW = Math.max(labelW, font.width(railLabel((String) r[1])));
        int railW = Math.max(96, Math.min(body.w() / 4, labelW + Spacing.ICON_SIZE + 3 * Spacing.SM));
        int rowH = Spacing.BUTTON_HEIGHT;
        int y = body.y();
        boolean actions = false;
        for (Object[] r : rail) {
            if (r[2] instanceof Runnable run) {
                // разделы лобби — сверху, переходы в другие экраны — отдельной группой ниже
                if (!actions) y += Spacing.MD;
                actions = true;
                layer.add(new HubRailItem((UIIcon) r[0], railLabel((String) r[1]), 0, () -> false, run))
                        .setBounds(Rect.of(body.x(), y, railW, rowH));
            } else {
                LobbyTab tab = (LobbyTab) r[2];
                layer.add(new HubRailItem(
                                (UIIcon) r[0],
                                railLabel((String) r[1]),
                                0,
                                () -> currentTab == tab,
                                () -> switchTab(tab)))
                        .setBounds(Rect.of(body.x(), y, railW, rowH));
            }
            y += rowH + 2;
        }
        int cx = body.x() + railW + Spacing.MD;
        content = Rect.of(cx, body.y(), body.right() - cx, body.h());
        if (side != null) content = side.layout(content, width, height);
        for (LobbyTabView v : views()) v.layout(content);
    }

    private static boolean isMatchPhase(LobbyStatePacket pkt) {
        return pkt.phase == LobbyStatePacket.PHASE_MATCH_STARTING || pkt.phase == LobbyStatePacket.PHASE_MATCH_PLAYING;
    }

    private static Component railLabel(String id) {
        return Component.translatable("pwp_core.lobby.rail." + id);
    }

    /** Карточка «Стрельбище» из «Меню PWP» (её регистрирует warfare), если видна; в превью — если есть. */
    private PwpHub.Entry rangeEntry() {
        for (PwpHub.Entry e : preview ? PwpHub.all(PwpHub.Section.PLAY) : PwpHub.visible(PwpHub.Section.PLAY)) {
            if ("lobby_range".equals(e.id())) return e;
        }
        return null;
    }

    private void openEntry(PwpHub.Entry e) {
        if (preview) {
            PWP_LOG.info("[PWPUI] лобби: {} (превью — не открываю)", e.id());
            return;
        }
        try {
            Screen next = e.open().apply(this);
            if (next != null) Minecraft.getInstance().setScreen(next);
        } catch (RuntimeException ex) {
            PWP_LOG.warn("Лобби: {} не открылось", e.id(), ex);
        }
    }

    private LobbyTabView[] views() {
        return new LobbyTabView[] {homeTab, voteTab, leaderTab, profileTab, playTab};
    }

    private LobbyTabView view() {
        return views()[currentTab.ordinal()];
    }

    /** «Меню PWP» (настройки, косметика, «Как играть» и т. д.) поверх лобби; Esc возвращает сюда. */
    private void openHub() {
        Minecraft.getInstance().setScreen(preview ? PWPHubScreen.preview() : new PWPHubScreen(this));
    }

    private void switchTab(LobbyTab newTab) {
        if (newTab == currentTab) return;
        currentTab = newTab;
        tabSwitchTime = System.currentTimeMillis();
        view().onShow();
        if (newTab == LobbyTab.LIDERY) leaderTab.requestData("score", 1);
        if (newTab == LobbyTab.PROFIL) {
            if (preview) profileTab.requestProfile(previewUuid);
            else if (Minecraft.getInstance().player != null) {
                profileTab.requestProfile(Minecraft.getInstance().player.getStringUUID());
            }
        }
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        var font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPRotatingBackground.render(gui, 0, 0, width, height);
        Rect bar = PWPChrome.topBar(gui, font, width, d, 1F, null);
        PWPChrome.profileStrip(gui, font, bar, width, preview);
        layer.render(gui, mouseX, mouseY, partialTick, width, height);
        view().render(gui, mouseX, mouseY, partialTick);
        renderTabSwitchFade(gui, now);
        if (side != null) side.render(gui, mouseX, mouseY, partialTick);
        // этап 5: состояние подготовки матч-сервера — справа в подвале
        PWPChrome.footer(
                gui,
                font,
                width,
                height,
                d,
                Component.translatable("pwp_core.lobby.footer.online", onlinePlayers),
                com.pwp.coreclient.lobby.LobbyHud.prepLine(com.pwp.coreclient.lobby.LobbyHud.lastState()));
        renderOpenFade(gui, now);
    }

    /** Смена вкладки: контент проявляется из затемнения (без вспышки на весь экран). */
    private void renderTabSwitchFade(GuiGraphics gui, long now) {
        if (tabSwitchTime < 0 || content == null) return;
        long elapsed = now - tabSwitchTime;
        if (elapsed >= PWPTheme.Animations.DURATION_NORMAL) {
            tabSwitchTime = -1;
            return;
        }
        float t = elapsed / (float) PWPTheme.Animations.DURATION_NORMAL;
        UIDraw.rect(gui, content.outset(Spacing.XS), UIDraw.fade(PWPTheme.Colors.BACKGROUND_DIM, 1F - t));
    }

    private void renderOpenFade(GuiGraphics gui, long now) {
        long elapsed = now - openTime;
        if (elapsed >= OPEN_FADE_MS) return;
        float t = elapsed / (float) OPEN_FADE_MS;
        UIDraw.rect(gui, Rect.screen(width, height), UIDraw.fade(PWPTheme.Colors.BACKGROUND, 1F - t));
    }

    @Override
    public void tick() {
        super.tick();
        homeTab.tick();
        leaderTab.tick();
        profileTab.tick();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (System.currentTimeMillis() - Math.max(openTime, clickGuardFrom) < OPEN_FADE_MS) return false;
        if (side != null && side.mouseClicked(mx, my, button)) return true;
        if (layer.mouseClicked(mx, my, button)) return true;
        if (view().mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        view().mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (view().mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

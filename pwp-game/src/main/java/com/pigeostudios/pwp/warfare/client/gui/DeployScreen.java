package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.PathCache;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.LoadoutPanel;
import com.pigeostudios.pwp.warfare.client.gui.deploy.PortraitRenderer;
import com.pigeostudios.pwp.warfare.client.gui.deploy.RoleGrid;
import com.pigeostudios.pwp.warfare.client.gui.deploy.RulesPanel;
import com.pigeostudios.pwp.warfare.client.gui.deploy.SpawnPanel;
import com.pigeostudios.pwp.warfare.client.gui.deploy.TeamRoster;
import com.pigeostudios.pwp.warfare.client.gui.map.MapDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.SquadList;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketPlaceMarker;
import com.pigeostudios.pwp.warfare.network.PacketPlacePath;
import com.pigeostudios.pwp.warfare.network.PacketRemoveMarker;
import com.pigeostudios.pwp.warfare.network.PacketRequestCMD;
import com.pigeostudios.pwp.warfare.network.PacketRequestKitMenu;
import com.pigeostudios.pwp.warfare.network.PacketRespawnRequest;
import com.pigeostudios.pwp.warfare.network.PacketSelectKit;
import com.pigeostudios.pwp.warfare.network.PacketSquadChat;
import com.pigeostudios.pwp.warfare.squad.SquadPackets;
import com.pigeostudios.pwp.warfare.world.MapMarker;
import com.pigeostudios.pwp.warfare.world.PathPoint;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.Parse;
import com.pwp.coreclient.gui.components.PWPContextMenu;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Меню деплоя (как в Squad): три вкладки в верхней полосе — «Команды», «Деплой», «Правила».
 *
 * <p>Вкладка «Деплой»: слева отряды (список SquadUIHelper, создание отряда, чат), в центре сетка
 * ролей и точки спавна, справа снаряжение + портрет, а после выбора точки — карта (та же, что в
 * M-меню: маркеры, пути, выбор точки кликом). Внизу — выбранный кит, статус и кнопка деплоя с
 * таймером. Вся геометрия — одна функция {@link #layout()} (рисование и клики используют её же),
 * без магических координат; затемнение мира — UIBackdrop, панели — стекло.
 *
 * <p>Логика прежняя: те же пакеты (PacketSelectKit/PacketRespawnRequest/SquadPackets.Create/
 * PacketSquadChat/PacketRequestCMD/маркеры и пути) с теми же аргументами в тех же случаях.
 */
public class DeployScreen extends Screen implements com.pwp.coreclient.ui.ScreenScale.Dense {
    private static final int TAB_TEAMS = 0;
    private static final int TAB_DEPLOY = 1;
    private static final int TAB_RULES = 2;
    private static final String[] TAB_KEYS = {"teams", "deploy", "rules"};
    private static final WarfareIcon[] TAB_ICONS = {WarfareIcon.TEAM, WarfareIcon.DEPLOY, WarfareIcon.RULES};
    private static final String[] CHAT_CHANNELS = {"ALL", "TEAM", "SQD"};

    /** Вся геометрия экрана на текущий размер. */
    private record Layout(
            Rect top,
            Rect[] tabs,
            Rect bottom,
            Rect content,
            Rect squads,
            Rect squadList,
            Rect applyCmd,
            Rect createRow,
            Rect chat,
            Rect roles,
            Rect spawns,
            Rect right,
            Rect loadout,
            Rect portrait,
            Rect mapPanel,
            Rect map,
            Rect steps,
            Rect deployButton,
            Rect timerBar,
            Rect panelSwitch,
            Rect currentRole,
            Rect commanderRow,
            Rect headerCenter,
            Rect headerSide) {}

    /**
     * Низкий экран (снаряжению не хватает места под ролями): справа переключатель «Роли | Снаряжение», как экран
     * роли в Squad — выбрал роль, видишь её снаряжение и варианты ствола. Раньше альтернативы там не выбирались вовсе.
     */
    private boolean compactLoadout;

    /**
     * Узкий экран (GUI 3–4): справа вместо ролей — список отрядов (состав, «Покинуть», «Стать командиром»). Раньше на
     * узком экране панели «Отряды» не было вовсе. Переключатель — кнопка в строке отряда.
     */
    private boolean narrowSquads;

    private final SquadMapRenderer rightMapRenderer = new SquadMapRenderer();
    private final SquadContextMenu mapCtx = new SquadContextMenu();
    private final RoleGrid roles = new RoleGrid();
    private final SpawnPanel spawns = new SpawnPanel();
    private final LoadoutPanel loadout = new LoadoutPanel();
    private final PortraitRenderer portrait = new PortraitRenderer();
    private final TeamRoster roster = new TeamRoster();
    private final RulesPanel rules = new RulesPanel();
    private final PWPContextMenu contextMenu = new PWPContextMenu();
    private final AnimMap tabAnim = new AnimMap(PWPTheme.Animations.DURATION_NORMAL);
    private final AnimMap hover = new AnimMap();

    private UIButton selectSpawnBtn, createSquadBtn, applyCmdBtn, closeBtn;
    /** Этап 4: «Быстро вступить», голосование «готовы» ЗА/ПРОТИВ, смена команды (вкладка «Команды»). */
    private UIButton quickJoinBtn, readyYesBtn, readyNoBtn, switchTeamBtn;
    /** Этап 10 беты: ответ на приглашение в отряд (плашка поверх карты). */
    private UIButton inviteYesBtn, inviteNoBtn;

    private EditBox squadInput, chatInput;
    private int mySquadId = -1;
    private int lastSquadCount;
    private String chatChannel = "ALL";

    String selectedSpawn = "";
    String selectedKit = "Rifleman";
    /** Игрок сам выбрал роль в списке: рекомендация сервера её больше не перебивает (пока роль доступна). */
    private boolean kitPickedByUser;
    /** Рекомендованная сервером роль (RoleAdvice), пока своей роли нет; null — нет рекомендации. */
    private String recommendedKit;

    final Set<Integer> expandedSquads = new HashSet<>();
    int activeTab = TAB_DEPLOY;
    private boolean kitsRequested;
    private long lastKitRefreshTime;
    private boolean mapNeedsInit;
    private Rect lastMapRect;

    // Состояние рисования путей (та же логика, что и в M-меню)
    private boolean pathActive;
    private List<List<PathPoint>> activeGroups;
    private int activeSquadId = -1;
    private int activeSquadKey = -1;
    private int pathCounter;

    /** Тест-стенд UI: данные уже лежат в DeployData, пакеты не отправляются. */
    private final boolean preview;

    public DeployScreen() {
        this(false);
    }

    /**
     * {@code preview = true} — экран для тест-стенда (devtest): данные заполняет фикстура в
     * {@link DeployData}, ни один пакет на сервер не уходит, деплой ничего не делает.
     */
    public DeployScreen(boolean preview) {
        super(Component.translatable("gui.pwpwarfare.deploy.title"));
        this.preview = preview;
        if (preview) {
            mapNeedsInit = true;
            return;
        }
        populateData();
        if (ClientData.availableKits.isEmpty() && !kitsRequested) {
            kitsRequested = true;
            send(new PacketRequestKitMenu());
        }
        mapNeedsInit = true;
    }

    public void populateData() {
        var p = Minecraft.getInstance().player;
        if (p == null || preview) return;
        DeployData.populate(ClientData.availableKits);
        BlockPos pp = p.blockPosition();

        DeployData.blueTickets = ClientData.BLUE_TICKETS;
        DeployData.redTickets = ClientData.RED_TICKETS;
        DeployData.blueFaction = ClientData.BLUE_FACTION;
        DeployData.redFaction = ClientData.RED_FACTION;
        DeployData.mapName = ClientData.currentMapImage.isEmpty() ? "TAKMACHKA" : ClientData.currentMapImage;
        DeployData.playerName = p.getScoreboardName();
        DeployData.deployTimer = ClientData.RESPAWN_TIME > 0 ? ClientData.RESPAWN_TIME : 10;

        DeployData.spawns.clear();
        String team = p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "NEUTRAL";
        String dim = p.level().dimension().location().toString();
        Map<String, BlockPos> mainSpawns = team.equals("BLUE") ? ClientData.blueSpawns : ClientData.redSpawns;
        BlockPos main = mainSpawns.get(dim);
        if (main != null) {
            int d = (int) Math.sqrt(main.distSqr(pp));
            DeployData.spawns.add(new DeployData.SpawnPoint(
                    "MAIN", tr("gui.pwpwarfare.deploy.spawn.main"), main, DeployData.SpawnStatus.SAFE, 0, d));
        }
        String pName = p.getScoreboardName();
        for (WarfareWorldData.Squad sq : ClientData.clientSquads) {
            if (sq.members.contains(pName) && sq.rallyPos != null) {
                boolean blocked = team.equals("BLUE") ? ClientData.blueRallyBlocked : ClientData.redRallyBlocked;
                var st = blocked ? DeployData.SpawnStatus.BLOCKED : DeployData.SpawnStatus.SAFE;
                int dr = (int) Math.sqrt(sq.rallyPos.distSqr(pp));
                DeployData.spawns.add(new DeployData.SpawnPoint(
                        "RALLY", tr("gui.pwpwarfare.deploy.spawn.rally"), sq.rallyPos, st, 0, dr));
                break;
            }
        }
        int hi = 1;
        for (WarfareWorldData.HubInfo hub : ClientData.clientHubs) {
            if (!hub.team.equalsIgnoreCase(team) || !hub.constructed || !hub.dimension.equals(dim)) continue;
            String id = "HUB:" + hub.pos.getX() + ":" + hub.pos.getY() + ":" + hub.pos.getZ();
            var st = hub.isBlocked
                    ? DeployData.SpawnStatus.BLOCKED
                    : (com.pigeostudios.pwp.warfare.build.FobSupply.spawnDeny(
                                            ClientData.serverHubSpawnCosts,
                                            hub.ammo,
                                            ClientData.serverHubSpawnCostAmount)
                                    != null
                            ? DeployData.SpawnStatus.NO_AMMO
                            : DeployData.SpawnStatus.SAFE);
            int dh = (int) Math.sqrt(hub.pos.distSqr(pp));
            // в карточке — патроны ФОБа: ими платят за спавн (стройка — для построек)
            DeployData.spawns.add(new DeployData.SpawnPoint(
                    id, tr("gui.pwpwarfare.deploy.spawn.fob", hi), hub.pos, st, hub.ammo, dh));
            hi++;
        }

        DeployData.squads.clear();
        for (WarfareWorldData.Squad sq : ClientData.clientSquads) {
            if (sq.team.equalsIgnoreCase(team) && (sq.dimension == null || sq.dimension.equals(dim))) {
                DeployData.squads.add(new DeployData.SquadRecord(
                        sq.id,
                        sq.name,
                        sq.leader,
                        new ArrayList<>(sq.members),
                        sq.isLocked,
                        sq.bravoLeader,
                        sq.charlieLeader,
                        new ArrayList<>(sq.bravoMembers),
                        new ArrayList<>(sq.charlieMembers)));
            }
        }
        lastSquadCount = ClientData.clientSquads.size();

        final String viewed = kitPickedByUser ? selectedKit : null;
        // кит — из ClientData (данные игрока клиенту не приходят; раньше здесь читались всегда пустые ключи)
        String cur = ClientData.myCurrentKit;
        if (cur != null && !cur.isEmpty() && !"Unassigned".equals(cur)) selectedKit = cur;
        // Своей роли нет — выбранной сервер присылает рекомендованную (RoleAdvice: лидеру — Офицер, бойцу — роль,
        // которой не хватает отряду). Она становится выбранной, пока игрок сам не выбрал доступную роль.
        recommendedKit = null;
        String serverSelected = null;
        for (var dto : ClientData.availableKits) {
            if (dto.isSelected) {
                serverSelected = dto.name;
                break;
            }
        }
        if (!com.pigeostudios.pwp.warfare.client.ClientStaging.hasKit()) recommendedKit = serverSelected;
        // «смотришь ≠ взял» (RoleView): роль, открытую игроком, обновление меню китов (раз в 10 с) не перебивает —
        // и недоступную тоже: её смотрят, пока не выберут другую
        if (viewed != null && DeployData.kits.stream().anyMatch(k -> k.name().equals(viewed))) {
            selectedKit = viewed;
        } else if (serverSelected != null) {
            selectedKit = serverSelected;
        }
    }

    /** Тест-стенд: открыть на вкладке (0 команды, 1 деплой, 2 правила) с выбранными китом/точкой. */
    public DeployScreen previewState(int tab, String kit, String spawn) {
        this.activeTab = Math.max(TAB_TEAMS, Math.min(TAB_RULES, tab));
        if (kit != null) this.selectedKit = kit;
        if (spawn != null) {
            this.selectedSpawn = spawn;
            rightMapRenderer.selectedSpawnId = spawn;
        }
        return this;
    }

    /** Тест-стенд: раскрыть отряд {@code id} в списке (состав с ролями, как раскрытый отряд у Squad). */
    public DeployScreen previewExpand(int id) {
        expandedSquads.add(id);
        return this;
    }

    /** Тест-стенд: открыть в режиме «снаряжение» (колонку карты занимают кит и боец, как меню кита Squad). */
    public DeployScreen previewKitView() {
        this.compactLoadout = true;
        return this;
    }

    private void send(Object packet) {
        if (!preview) PacketHandler.INSTANCE.sendToServer(packet);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    @Override
    protected void init() {
        clearWidgets();
        // главная кнопка — одна, справа внизу, плоская красная (Squad: «SELECT SPAWN» / «CLOSE DEPLOYMENT»)
        selectSpawnBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.button.respawn"), this::doDeploy)
                .style(UIButton.Style.ACTION);
        // «Создать отряд» — зелёная, как CREATE SQUAD у Squad
        createSquadBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.squad.create"), this::createSquad)
                .style(UIButton.Style.JOIN);
        // одна кнопка строки командира, как у Squad: VOLUNTEER → (снять кандидатуру) → RESIGN (CommanderOffice)
        applyCmdBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.squad.apply_cmd"), () -> {
                    switch (cmdButton()) {
                        case VOLUNTEER -> {
                            send(new PacketRequestCMD());
                            applyCmdBtn.setVisible(false);
                            Minecraft.getInstance()
                                    .player
                                    .displayClientMessage(
                                            Component.translatable("gui.pwpwarfare.deploy.squad.apply_cmd_sent")
                                                    .withStyle(ChatFormatting.GREEN),
                                            true);
                        }
                        case WITHDRAW -> send(new com.pigeostudios.pwp.warfare.squad.CommanderOfficeService.Withdraw());
                        case RESIGN -> SquadList.confirm(
                                contextMenu,
                                applyCmdBtn.x(),
                                applyCmdBtn.y() + applyCmdBtn.height(),
                                Component.translatable("pwp_ui_game.cmd.confirm_resign"),
                                () -> send(new com.pigeostudios.pwp.warfare.squad.CommanderOfficeService.Resign()));
                        default -> {}
                    }
                })
                // жёлтая, как VOLUNTEER у Squad
                .style(UIButton.Style.ACCENT);
        applyCmdBtn.setVisible(false);
        quickJoinBtn = new UIButton(
                        Component.translatable("gui.pwpwarfare.deploy.squad.quick_join"),
                        () -> send(new com.pigeostudios.pwp.warfare.staging.StagingPackets.QuickJoinSquad()))
                .style(UIButton.Style.OUTLINE);
        readyYesBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.ready.yes"), () -> {
                    send(new com.pigeostudios.pwp.warfare.network.PacketVoteAction(true));
                })
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        readyNoBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.ready.no"), () -> {
                    send(new com.pigeostudios.pwp.warfare.network.PacketVoteAction(false));
                })
                .style(UIButton.Style.DARK)
                .icon(UIIcon.CLOSE);
        switchTeamBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.team.switch"), this::switchTeam)
                .style(UIButton.Style.DARK);
        inviteYesBtn = new UIButton(
                        Component.translatable("gui.pwpwarfare.squad.invite.accept"),
                        () -> com.pigeostudios.pwp.warfare.client.ClientSquadInvite.answer(true))
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        inviteNoBtn = new UIButton(
                        Component.translatable("gui.pwpwarfare.squad.invite.decline"),
                        () -> com.pigeostudios.pwp.warfare.client.ClientSquadInvite.answer(false))
                .style(UIButton.Style.DARK)
                .icon(UIIcon.CLOSE);
        inviteYesBtn.setVisible(false);
        inviteNoBtn.setVisible(false);
        // Явный выход из меню (кроме Esc и повторного K) — живой/ждущий игрок не должен застревать
        closeBtn = new UIButton(Component.translatable("gui.pwpwarfare.deploy.button.close"), this::onClose)
                .style(UIButton.Style.LINK);
        squadInput = addRenderableWidget(new EditBox(font, 0, 0, 90, WTheme.FIELD_H, Component.empty()));
        squadInput.setMaxLength(12);
        squadInput.setBordered(false);
        squadInput.setHint(Component.translatable("gui.pwpwarfare.deploy.squad.name_hint"));
        squadInput.setVisible(false);
        chatInput = addRenderableWidget(new EditBox(font, 0, 0, 140, WTheme.FIELD_H, Component.empty()));
        chatInput.setMaxLength(256);
        chatInput.setBordered(false);
        chatInput.setHint(Component.translatable("gui.pwpwarfare.deploy.chat.hint"));
        chatInput.setVisible(true);
        mapNeedsInit = true;
        updateDeployButton();
        // имя дивизии для шапки (тип данных divisionMatchup, без тикетов врага)
        if (!preview && Minecraft.getInstance().getConnection() != null) requestDivision();
    }

    // ══════════════════ ЛЕЙАУТ ══════════════════

    /** Шапка колонки «как Squad» (подпись КАПС + жёлтая линия 2 px) — одна высота для всех колонок экрана. */
    private static int headerH() {
        return com.pwp.coreclient.gui.theme.PWPTheme.Styles.Column.HEADER_H;
    }

    /**
     * Раскладка по Squad (шаблон А свода, {@link com.pwp.coreclient.ui.layout.DeployLayout}): шапка с заголовком и
     * вкладками, колонки 25,5 / 21,5 / 52 % (отряды · роли, точки, чат · карта или снаряжение и боец), главная кнопка
     * справа внизу.
     */
    private Layout layout() {
        int titleH = font.lineHeight * com.pwp.coreclient.gui.theme.PWPTheme.Text.SCALE_TITLE;
        int buttonW = selectSpawnBtn != null ? selectSpawnBtn.actionWidth() : 130;
        int closeW = closeBtn != null ? closeBtn.squadWidth() : 60;
        // сетка ролей — ряды-группы со значками от высоты экрана (RoleGridLayout); высота — по настоящей ширине колонки
        // ролей: сначала раскладка с оценкой, затем сетка в её ширине (ряды переносятся по ширине колонки)
        roles.screenH = height;
        int rolesNeed = headerH() + roles.iconGridHeight(Math.max(0, width / 4 - 2 * Spacing.XS)) + 2 * Spacing.XS;
        var guess = com.pwp.coreclient.ui.layout.DeployLayout.compute(
                width,
                height,
                titleH,
                buttonW,
                closeW,
                rolesNeed,
                DeployData.spawns.size(),
                mySquadId < 0,
                compactLoadout,
                narrowSquads);
        if (guess.roles().w() > 0) {
            // все группы — без прокрутки: сетка ужимается (значки, воздух) под высоту, которую колонка может отдать
            // ролям: крупно — оставив точкам спавна три строки, тесно — одну (DeployLayout.rolesMaxH,
            // RoleGridLayout.fit)
            int gridW = Math.max(0, guess.roles().w() - 2 * Spacing.XS);
            int middleH = guess.content().bottom() - guess.roles().y();
            int chrome = headerH() + 2 * Spacing.XS;
            int prefer = com.pwp.coreclient.ui.layout.DeployLayout.rolesMaxH(middleH, width, 3) - chrome;
            int gridMax = com.pwp.coreclient.ui.layout.DeployLayout.rolesMaxH(middleH, width, 1) - chrome;
            rolesNeed = chrome + roles.fitGrid(gridW, Math.max(0, prefer), Math.max(0, gridMax));
        }
        var r = com.pwp.coreclient.ui.layout.DeployLayout.compute(
                width,
                height,
                titleH,
                buttonW,
                closeW,
                rolesNeed,
                DeployData.spawns.size(),
                mySquadId < 0,
                compactLoadout,
                narrowSquads);
        // вкладки — слева под заголовком, ширина по подписи (как у Squad: TEAMS / DEPLOY / SERVER RULES)
        int[] tw = new int[TAB_KEYS.length];
        for (int i = 0; i < tw.length; i++) tw[i] = font.width(tabLabel(i)) + 2 * Spacing.SM;
        Rect[] tabs = Flow.row(
                r.tabs().withWidth(Math.min(r.tabs().w(), Flow.naturalLength(Spacing.XS, tw))),
                Spacing.XS,
                Flow.Justify.START,
                tw);
        // строка командира — первой в колонке отрядов (Squad: ★ ИМЯ / COMMANDER PENDING + VOLUNTEER), высотой со
        // строку отряда; «Стать командиром» — кнопкой справа в ней
        Rect list = r.squadList();
        int cmdH = list.w() > 0
                ? Math.min(list.h(), com.pwp.coreclient.ui.layout.DeployLayout.squadRowH(height, font.lineHeight))
                : 0;
        Rect commanderRow = Rect.of(list.x(), list.y(), list.w(), cmdH);
        int vw = applyCmdBtn != null ? Math.min(applyCmdBtn.preferredWidth(), list.w() / 2) : 0;
        int vh = Math.min(cmdH, WTheme.SMALL_BUTTON_H + Spacing.XXS);
        Rect applyCmd = cmdH > 0
                ? Rect.of(commanderRow.right() - vw - Spacing.XXS, commanderRow.centerY() - vh / 2, vw, vh)
                : Rect.of(list.x(), list.y(), 0, 0);
        Rect createRow = r.createRow();
        return new Layout(
                r.top(),
                tabs,
                r.bottom(),
                r.content(),
                r.squads(),
                r.squadList(),
                applyCmd,
                createRow,
                r.chat(),
                r.roles(),
                r.spawns(),
                r.mapColumn(),
                r.loadout(),
                r.portrait(),
                r.mapColumn(),
                r.map(),
                r.status(),
                r.deployButton(),
                Rect.of(
                        r.deployButton().x(),
                        r.deployButton().bottom() - WTheme.BAR_H,
                        r.deployButton().w(),
                        WTheme.BAR_H),
                r.viewSwitch(),
                r.currentRole(),
                commanderRow,
                r.center(),
                r.side());
    }

    /** Половины переключателя «Роли | Снаряжение» (низкий экран). */
    private static Rect[] switchHalves(Rect r) {
        return Flow.row(r, Spacing.XXS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
    }

    private void renderPanelSwitch(GuiGraphics g, Layout l, int mx, int my, float o) {
        if (l.panelSwitch().h() <= 0) return;
        Rect[] h = switchHalves(l.panelSwitch());
        // «Карта | Снаряжение» — вкладки раздела в шапке колонки (без плашек: подсветка и белая черта у активной)
        Component[] labels = {
            Component.translatable("gui.pwpwarfare.deploy.map.title"),
            Component.translatable("gui.pwpwarfare.deploy.loadout.panel")
        };
        for (int i = 0; i < 2; i++) {
            boolean active = (i == 1) == compactLoadout;
            boolean over = h[i].contains(mx, my);
            if (over && !active) UIDraw.rect(g, h[i], UIDraw.fade(WTheme.ROW_HOVER, o));
            if (active) {
                UIDraw.accentBarH(
                        g,
                        h[i].x(),
                        h[i].bottom() - Spacing.ACCENT_BAR,
                        h[i].w(),
                        Spacing.ACCENT_BAR,
                        UIDraw.fade(PWPTheme.Styles.Tab.BORDER_ACTIVE, o));
            }
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                    g,
                    font,
                    labels[i],
                    h[i].inset(Spacing.XXS, 0),
                    Align.CENTER,
                    active ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED,
                    true,
                    o);
        }
    }

    private Component tabLabel(int i) {
        return Component.translatable("gui.pwpwarfare.deploy.tab." + TAB_KEYS[i]);
    }

    private void initRightMap(Rect map) {
        rightMapRenderer.init(map.x(), map.y(), map.w(), map.h());
        // Своё приближение карты деплоя (колесо — вокруг курсора), старт — вся карта матча целиком
        double size = ClientData.mapSizeBlocks;
        double fit = size > 0 ? Math.max(size / Math.max(1, map.w()), size / Math.max(1, map.h())) : 4.0;
        rightMapRenderer.fitScale = 0;
        rightMapRenderer.localScale = fit;
        rightMapRenderer.localMin = WTheme.DEPLOY_MAP_MIN_BPP;
        rightMapRenderer.localMax = Math.max(fit * WTheme.DEPLOY_MAP_FIT_SLACK, WTheme.DEPLOY_MAP_MIN_BPP * 2);
        LocalPlayer lp = Minecraft.getInstance().player;
        if (lp != null && size > 0) rightMapRenderer.centerOn(lp, ClientData.mapCenterX, ClientData.mapCenterZ);
        else rightMapRenderer.centerOnPlayer();
        lastMapRect = map;
        mapNeedsInit = false;
    }

    private void createSquad() {
        String n = squadInput.getValue().trim();
        send(new SquadPackets.Create(n));
        squadInput.setValue("");
    }

    /** Секунд до возможности деплоя (как раньше: от общего времени смерти). */
    private static int secondsLeft() {
        long dt = ClientData.globalDeathTimestamp > 0 ? ClientData.globalDeathTimestamp : System.currentTimeMillis();
        int el = (int) ((System.currentTimeMillis() - dt) / 1000);
        return Math.max(0, DeployData.deployTimer - el);
    }

    private static String mmss(int s) {
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    @Override
    public void tick() {
        super.tick();
        if (!ClientData.availableKits.isEmpty() && kitsRequested) {
            kitsRequested = false;
            populateData();
        }
        if (ClientData.clientSquads.size() != lastSquadCount) {
            populateData();
        }
        // Периодический тихий рефреш китов, чтобы лимиты ролей и доступность обновлялись вживую
        long now = System.currentTimeMillis();
        if (now - lastKitRefreshTime > 10000L) {
            lastKitRefreshTime = now;
            if (!ClientData.availableKits.isEmpty()) {
                send(new PacketRequestKitMenu());
            }
        }
        updateDeployButton();
    }

    /**
     * Шаг живого игрока ({@link com.pigeostudios.pwp.warfare.match.DeployGuide}): команда → отряд → роль → снаряжение
     * → бой. По нему — главная кнопка и строка «что сейчас делать».
     */
    private com.pigeostudios.pwp.warfare.match.DeployGuide.Step guideStep() {
        var p = Minecraft.getInstance().player;
        var kit = kitRecord();
        boolean roleOk = kit.isPresent() && kit.get().available() && !"Unassigned".equals(selectedKit);
        return com.pigeostudios.pwp.warfare.match.DeployGuide.next(
                p != null && !p.isSpectator() && com.pigeostudios.pwp.warfare.client.ClientStaging.hasTeam(),
                com.pigeostudios.pwp.warfare.client.ClientStaging.mySquad() != null,
                roleOk,
                com.pigeostudios.pwp.warfare.client.ClientStaging.isEquipped(),
                com.pigeostudios.pwp.warfare.client.ClientSafetyState.inMainZone,
                com.pigeostudios.pwp.warfare.client.ClientStaging.isWaiting()
                        || com.pigeostudios.pwp.warfare.client.ClientStaging.isCountdown());
    }

    /** Подпись/доступность кнопки деплоя: живому — главное действие шага, мёртвому — ждать / точка / деплой. */
    private void updateDeployButton() {
        var p = Minecraft.getInstance().player;
        if (p == null || selectSpawnBtn == null) return;
        var cmd = cmdButton();
        applyCmdBtn.label(cmdButtonLabel(cmd));
        applyCmdBtn.setVisible(cmd != com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.NONE);
        boolean dead = p.isDeadOrDying() || ClientData.DOWNED_PLAYERS.contains(p.getId());
        // «смотришь ≠ взял»: открыта недоступная роль — «Роль недоступна» (причина — строкой слева), открыта другая
        // доступная у снаряжённого живого — «Взять роль»
        switch (roleButton(dead)) {
            case UNAVAILABLE -> {
                selectSpawnBtn.setEnabled(false);
                selectSpawnBtn.label(Component.translatable("pwp_ui_game.deploy.role_unavailable"));
                return;
            }
            case SWITCH -> {
                selectSpawnBtn.setEnabled(true);
                selectSpawnBtn.label(Component.translatable("pwp_ui_game.deploy.take_role"));
                return;
            }
            default -> {}
        }
        if (!dead) {
            var step = guideStep();
            var action = com.pigeostudios.pwp.warfare.match.DeployGuide.action(step);
            selectSpawnBtn.setEnabled(action != com.pigeostudios.pwp.warfare.match.DeployGuide.Action.NONE);
            selectSpawnBtn.label(Component.translatable(
                    switch (step) {
                        case SQUAD -> "gui.pwpwarfare.deploy.button.join_squad";
                        case ROLE -> "gui.pwpwarfare.deploy.button.pick_role";
                        case TAKE_KIT -> "gui.pwpwarfare.deploy.button.take_kit";
                        case GO_MAIN -> "gui.pwpwarfare.deploy.button.go_main";
                        case WAIT_START, FIGHT -> "gui.pwpwarfare.deploy.button.to_battle";
                        default -> "gui.pwpwarfare.deploy.button.alive";
                    }));
            return;
        }
        // одна точка возрождения (обычно мейн) — выбрана сама: на шаг меньше после смерти
        if (selectedSpawn.isEmpty() && DeployData.spawns.size() == 1 && !preview) {
            selectSpawn(DeployData.spawns.get(0).id());
        }
        int s = secondsLeft();
        if (s > 0) {
            selectSpawnBtn.setEnabled(false);
            selectSpawnBtn.label(Component.translatable("gui.pwpwarfare.deploy.button.wait", mmss(s)));
        } else if (selectedSpawn.isEmpty()) {
            selectSpawnBtn.setEnabled(false);
            selectSpawnBtn.label(Component.translatable("gui.pwpwarfare.deploy.button.pick_spawn"));
        } else {
            int wave = waveSecondsLeft();
            if (wave > 0) {
                // волна ралли/ФОБа ещё не пришла: нажатие ставит в очередь, деплой уйдёт сам в окно волны
                selectSpawnBtn.setEnabled(true);
                selectSpawnBtn.label(Component.translatable(
                        waveQueued ? "gui.pwpwarfare.deploy.button.wave_queued" : "gui.pwpwarfare.deploy.button.wave",
                        mmss(wave)));
            } else {
                selectSpawnBtn.setEnabled(true);
                selectSpawnBtn.label(Component.translatable("gui.pwpwarfare.deploy.button.respawn"));
                if (waveQueued) {
                    waveQueued = false;
                    doDeploy();
                }
            }
        }
    }

    /** Открытая в сетке роль — уже текущая роль игрока (сервер: {@code myCurrentKit}). */
    private boolean viewingCurrentRole() {
        String cur = preview ? null : ClientData.myCurrentKit;
        return cur != null && cur.equals(selectedKit);
    }

    /** Главная кнопка по открытой роли ({@link com.pigeostudios.pwp.warfare.match.RoleView}). */
    private com.pigeostudios.pwp.warfare.match.RoleView.Button roleButton(boolean dead) {
        var kit = kitRecord();
        // роли ещё не пришли (или «Unassigned») — кнопку не запираем, решит сервер, как раньше
        if (kit.isEmpty()) return com.pigeostudios.pwp.warfare.match.RoleView.Button.NORMAL;
        return com.pigeostudios.pwp.warfare.match.RoleView.button(
                dead,
                kit.get().available(),
                viewingCurrentRole(),
                com.pigeostudios.pwp.warfare.client.ClientStaging.isEquipped(),
                dead ? null : guideStep());
    }

    /** Нажал «Деплой» до волны — уйдёт сам, когда откроется окно. */
    private boolean waveQueued;

    /** Секунд до волны выбранной точки (ралли/ФОБ; мейн и творческий — 0). */
    private int waveSecondsLeft() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.isCreative()) return 0;
        var st = com.pigeostudios.pwp.warfare.match.SpawnRules.parse(selectedSpawn);
        if (st == null || !com.pigeostudios.pwp.warfare.match.SpawnRules.waved(st.kind())) return 0;
        return com.pigeostudios.pwp.warfare.match.SpawnRules.waveSecondsLeft(mc.level.getGameTime(), 0);
    }

    // ══════════════════ РИСОВАНИЕ ══════════════════

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        var lp = Minecraft.getInstance().player;
        mySquadId = -1;
        String meName = lp != null ? lp.getScoreboardName() : preview ? SquadList.previewMe : null;
        for (var sq : DeployData.squads) {
            if (meName != null && sq.members().contains(meName)) {
                mySquadId = sq.id();
                break;
            }
        }
        Layout l = layout();
        float o = 1F;

        UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        renderTopBar(g, l, mx, my, o);
        UIBackdrop.bar(g, l.bottom(), false);

        boolean deployTab = activeTab == TAB_DEPLOY;
        if (activeTab == TAB_TEAMS) {
            roster.render(g, l.content(), getPlayerTeam(), mx, my, o);
            switchTeamBtn.setVisible(com.pigeostudios.pwp.warfare.client.ClientStaging.hasTeam());
            if (switchTeamBtn.isVisible()) {
                Component lock = switchLockReason();
                switchTeamBtn.setEnabled(lock == null);
                switchTeamBtn.tooltip(lock == null ? null : com.pwp.coreclient.ui.UITooltip.Content.of(lock));
                Rect sb = l.deployButton();
                switchTeamBtn.setBounds(sb);
                switchTeamBtn.render(g, mx, my, 0F);
                // причина видна без наведения: слева от кнопки, красным, до двух строк (кулдаун — с секундами)
                if (lock != null) {
                    Rect why = Rect.of(
                            l.content().x(),
                            sb.y(),
                            Math.max(0, sb.x() - Spacing.SM - l.content().x()),
                            sb.h());
                    com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                            g,
                            font,
                            lock,
                            Rect.of(why.x(), why.y(), why.w(), 2 * font.lineHeight + 1),
                            PWPTheme.Text.DANGER,
                            false,
                            true,
                            false);
                }
            }
        } else if (activeTab == TAB_RULES) {
            Rect c = flatPanel(g, l.content(), tabLabel(TAB_RULES), null, o);
            rules.render(g, c, mx, my, o);
        } else {
            renderSquadColumn(g, l, mx, my, o);
            spawns.externalHover = mapHoverSpawn;
            // колонки «как Squad» — плоские: подпись КАПС + жёлтая линия, без рамок и значков в шапке
            if (l.roles().h() > 0) {
                Rect rc = flatPanel(g, l.roles(), Component.translatable("gui.pwpwarfare.deploy.roles.title"), null, o);
                roles.recommended = recommendedKit;
                roles.icons = true;
                roles.render(g, rc, mx, my, selectedKit, o);
            }
            Rect sc = l.spawns().h() <= 0
                    ? null
                    : flatPanel(
                            g,
                            l.spawns(),
                            Component.translatable("gui.pwpwarfare.deploy.spawn.title"),
                            Component.literal(String.valueOf(DeployData.spawns.size())),
                            o);
            if (sc != null) spawns.render(g, sc, mx, my, selectedSpawn, o);
            // узкий экран: «Роли | Отряды» — справа в шапке левой колонки (поверх её плоской шапки)
            if (isNarrow(l)) renderNarrowToggle(g, narrowToggle(l), mx, my, o);
            renderRight(g, l, mx, my, pt, o);
            renderBottom(g, l, mx, my, o);
            // окно вариантов ствола — поверх колонки ролей и точек (последним, над всем)
            if (compactLoadout) loadout.renderWindow(g, variantArea(l), mx, my, selectedKit, o);
            else loadout.closeWindow();
            renderSpawnTip(g, l, sc, mx, my);
        }
        if (!deployTab) spawnTip.clear();

        // поля ввода и кнопки отрядов существуют только на вкладке деплоя
        if (!deployTab) {
            squadInput.setVisible(false);
            chatInput.setVisible(false);
            inviteYesBtn.setVisible(false);
            inviteNoBtn.setVisible(false);
        }
        squadInput.render(g, mx, my, pt);
        chatInput.render(g, mx, my, pt);
        contextMenu.render(g, mx, my);
        renderHeaderTip(g, mx, my);
    }

    /** Подсказка точки спавна (список и карта): статус, причина блокировки, патроны, дистанция — общая задержка. */
    private final com.pwp.coreclient.ui.UITooltip.Hover spawnTip = new com.pwp.coreclient.ui.UITooltip.Hover();

    private void renderSpawnTip(GuiGraphics g, Layout l, Rect listArea, int mx, int my) {
        if ((compactLoadout && loadout.windowOpen()) || contextMenu.isVisible() || mapCtx.visible || pathActive) {
            spawnTip.clear();
            return;
        }
        DeployData.SpawnPoint sp = listArea != null ? SpawnPanel.byId(spawns.hoveredId(mx, my, listArea)) : null;
        if (sp == null && !compactLoadout && l.map().contains(mx, my) && Minecraft.getInstance().level != null)
            sp = anySpawnAtMap(mx, my);
        var p = Minecraft.getInstance().player;
        boolean dead = p != null && (p.isDeadOrDying() || ClientData.DOWNED_PLAYERS.contains(p.getId()));
        spawnTip.render(
                g,
                sp == null ? null : sp.id(),
                sp == null ? null : SpawnPanel.tooltip(sp, dead),
                mx,
                my,
                width,
                height);
    }

    /** Кнопка «Закрыть» — справа в строке вкладок (текстовая, ширина по подписи). */
    private Rect closeRect(Layout l) {
        int w = closeBtn.squadWidth();
        int y = l.tabs().length > 0 ? l.tabs()[0].y() : l.top().y();
        int h = l.tabs().length > 0 ? l.tabs()[0].h() : com.pwp.coreclient.ui.layout.DeployLayout.TABS_H;
        return Rect.of(width - l.content().x() - w, y, w, h);
    }

    private void renderTopBar(GuiGraphics g, Layout l, int mx, int my, float o) {
        // шапка «как Squad» (A_0820_deploy, J_0019): слева крупно название экрана и под ним вкладки раздела, по центру
        // флаг · тикеты · время боя, справа крупно фракция; без плашки-полосы (мир затемнён фоном экрана)
        Rect top = l.top();
        int margin = l.content().x();
        int titleH = font.lineHeight * PWPTheme.Text.SCALE_TITLE;
        int titleY = margin;
        com.pwp.coreclient.ui.UIType.Role titleRole = com.pwp.coreclient.ui.UIType.Role.TITLE;
        Component screenTitle = com.pwp.coreclient.ui.UIType.caps(tabLabel(activeTab));
        int titleW = com.pwp.coreclient.ui.UIType.width(font, screenTitle, titleRole, height);
        com.pwp.coreclient.ui.UIType.drawOnWorld(
                g, font, screenTitle, titleRole, margin, titleY, height, PWPTheme.Text.PRIMARY, o);
        // вкладки — вкладки раздела: подпись КАПС, белая черта 2 px под активной
        for (int i = 0; i < l.tabs().length; i++) {
            Rect t = l.tabs()[i];
            boolean sel = i == activeTab;
            float h = hover.get("tab" + i, t.contains(mx, my) && !sel);
            if (h > 0.01F) UIDraw.rect(g, t, UIDraw.fade(WTheme.ROW_HOVER, o * h));
            int color = sel ? PWPTheme.Text.PRIMARY : Colors.lerp(PWPTheme.Text.SECONDARY, PWPTheme.Text.PRIMARY, h);
            Component label = com.pwp.coreclient.ui.UIType.caps(tabLabel(i));
            UIDraw.text(
                    g,
                    font,
                    label,
                    t.x() + (t.w() - font.width(label)) / 2,
                    t.y() + (t.h() - font.lineHeight) / 2 + 1,
                    UIDraw.fade(color, o),
                    true);
            if (sel) {
                UIDraw.accentBarH(
                        g,
                        t.x(),
                        t.bottom() - Spacing.ACCENT_BAR,
                        t.w(),
                        Spacing.ACCENT_BAR,
                        UIDraw.fade(PWPTheme.Styles.Tab.BORDER_ACTIVE, o));
            }
        }
        int rightStart = margin + titleW + Spacing.LG;
        // справа: кнопка «Закрыть» (в строке вкладок), в строке заголовка — флаг, тикеты, время и фракция
        Rect close = closeRect(l);
        closeBtn.setBounds(close);
        closeBtn.render(g, mx, my, 0F);
        // тосты справа сверху не закрывают шапку меню (вкладки, «Закрыть»), главную кнопку и строку «Создать / В ОТРЯД»
        // (её avoid — где она рисуется); стенд 30.11: «Вы вошли в мейн-зону» лёг на заголовок и кнопки при GUI 3–4
        com.pwp.coreclient.ui.UIToast.avoid(top);
        com.pwp.coreclient.ui.UIToast.avoid(close.outset(Spacing.XXS));
        com.pwp.coreclient.ui.UIToast.avoid(l.deployButton().outset(Spacing.XXS));
        // и заголовок колонки «Роли» (бой на стенде 30.11: тост мейн-зоны закрыл его в момент выбора роли)
        if (l.roles().h() > 0) {
            com.pwp.coreclient.ui.UIToast.avoid(
                    Rect.of(l.roles().x(), l.roles().y(), l.roles().w(), headerH()));
        }
        // тосты на экране K — над картой по центру, мимо колонок «Роли»/«Снаряжение», отрядов, шапки и главной кнопки
        // (живая игра 02.12: тост мейн-зоны лёг на «Роли» и закрыл «Разведчик»; сдвиг вниз уводил его на снаряжение).
        // Карты на узком макете нет — остаётся прежний обход справа сверху.
        if (l.map().w() > 0 && l.map().h() > 0) {
            com.pwp.coreclient.ui.UIToast.slot(
                    this,
                    l.map(),
                    java.util.List.of(
                            top,
                            close.outset(Spacing.XXS),
                            l.deployButton().outset(Spacing.XXS),
                            l.roles(),
                            l.loadout(),
                            l.squads(),
                            l.spawns()));
        }
        renderHeaderCenter(g, l, o);
        renderHeaderSide(g, l, rightStart, o);
    }

    /** Дивизия своей команды из ответа {@code divisionMatchup} (фракция, id, имя ru); null — ещё нет/не выбрана. */
    private static String[] myDivision;

    private static boolean divisionListening;

    /** Тест-стенд: дивизия в шапке без сервера. */
    public DeployScreen previewDivision(String faction, String id, String name) {
        myDivision = name == null || name.isEmpty() ? null : new String[] {faction, id, name};
        return this;
    }

    /** Ответ сервера с дивизиями — в кэш шапки (подписка одна на запуск клиента). */
    private static void requestDivision() {
        if (!divisionListening) {
            divisionListening = true;
            com.pwp.coreclient.network.data.ClientDataResponses.listen((type, json) -> {
                if (!com.pigeostudios.pwp.warfare.server.DivisionMatchup.TYPE.equals(type)) return;
                try {
                    var o = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
                    String[] d = null;
                    if (o.has("mine") && o.get("mine").isJsonObject()) {
                        var m = o.getAsJsonObject("mine");
                        boolean voting = m.has("voting") && m.get("voting").getAsBoolean();
                        String name = m.has("division") ? m.get("division").getAsString() : "";
                        if (!voting && !name.isEmpty()) {
                            d = new String[] {
                                m.has("faction") ? m.get("faction").getAsString() : "",
                                m.has("id") ? m.get("id").getAsString() : "",
                                name
                            };
                        }
                    }
                    String[] fd = d;
                    Minecraft.getInstance().execute(() -> myDivision = fd);
                } catch (RuntimeException e) {
                    PWP_LOG.warn("Деплой: битый ответ дивизий", e);
                }
            });
        }
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(new com.pwp.coreclient.network.data.DataRequest(
                com.pigeostudios.pwp.warfare.server.DivisionMatchup.TYPE, "{}"));
    }

    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(DeployScreen.class);

    /** Время боя «ЧЧ:ММ:СС» (до старта — нули, как у Squad). */
    private String matchClock() {
        long s = preview
                ? 4163
                : ClientData.matchStartTime > 0 ? (System.currentTimeMillis() - ClientData.matchStartTime) / 1000L : 0;
        return String.format("%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    /**
     * Середина шапки как у Squad (A_0820, J_0019): флаг своей фракции, число тикетов и значок билета · время боя и
     * значок часов. Тикеты врага клиенту не приходят (TeamVisibility) — его группа рисуется только модератору-
     * наблюдателю, которому их шлют. Не влезает — сначала уходит группа врага, потом флаг.
     */
    private void renderHeaderCenter(GuiGraphics g, Layout l, float o) {
        Rect c = l.headerCenter();
        if (c.w() <= 0) return;
        boolean isBlue = getPlayerTeam().toUpperCase().contains("BLUE");
        String myFaction = preview ? DeployData.blueFaction : isBlue ? ClientData.BLUE_FACTION : ClientData.RED_FACTION;
        String enFaction = preview ? DeployData.redFaction : isBlue ? ClientData.RED_FACTION : ClientData.BLUE_FACTION;
        int mine = preview ? DeployData.blueTickets : isBlue ? ClientData.BLUE_TICKETS : ClientData.RED_TICKETS;
        int enemy = preview
                ? com.pigeostudios.pwp.warfare.match.TeamVisibility.HIDDEN_TICKETS
                : isBlue ? ClientData.RED_TICKETS : ClientData.BLUE_TICKETS;
        Component tk = Component.literal(com.pigeostudios.pwp.warfare.match.TeamVisibility.ticketsText(mine));
        Component ek = Component.literal(com.pigeostudios.pwp.warfare.match.TeamVisibility.ticketsText(enemy));
        Component clock = Component.literal(matchClock());
        ResourceLocation fl = TeamRoster.flag(myFaction);
        ResourceLocation efl = TeamRoster.flag(enFaction);
        int ic = WTheme.ICON_ROW, gap = Spacing.XS, sep = Spacing.LG;
        int flagW = fl != null ? WTheme.FLAG_W + gap : 0;
        int own = flagW + font.width(tk) + gap + ic;
        boolean showEnemy = enemy != com.pigeostudios.pwp.warfare.match.TeamVisibility.HIDDEN_TICKETS;
        int en = showEnemy ? sep + (efl != null ? WTheme.FLAG_W + gap : 0) + font.width(ek) : 0;
        int time = sep + font.width(clock) + gap + ic;
        // слой боя: значки времени суток и погоды справа от часов (день и ясно — без значков), подсказка — условия
        var sky = preview ? null : com.pigeostudios.pwp.warfare.client.ClientLayerSky.current();
        com.pwp.coreclient.ui.UIIcon skyTime = null, skyWeather = null;
        if (sky != null && com.pwp.coreclient.lobby.LayerText.sky(sky.time(), sky.weather()) != null) {
            skyTime = com.pwp.coreclient.lobby.LayerText.timeIcon(sky.time());
            skyWeather = com.pwp.coreclient.lobby.LayerText.weatherIcon(sky.weather());
        }
        int skyW = skyTime == null ? 0 : sep + ic + (skyWeather == null ? 0 : gap + ic);
        if (own + en + time + skyW > c.w()) {
            skyW = 0;
            skyTime = null;
        }
        time += skyW;
        if (own + en + time > c.w()) {
            showEnemy = false;
            en = 0;
        }
        if (own + time > c.w()) {
            flagW = 0;
            own = font.width(tk) + gap + ic;
        }
        int x = c.centerX() - (own + en + time) / 2;
        int ty = c.centerY() - font.lineHeight / 2 + 1;
        int white = UIDraw.fade(PWPTheme.Text.HEADING, o);
        if (flagW > 0) {
            TeamRoster.drawFlag(g, fl, Rect.of(x, c.centerY() - WTheme.FLAG_H / 2, WTheme.FLAG_W, WTheme.FLAG_H));
            x += flagW;
        }
        int ownX = x;
        UIDraw.text(g, font, tk, x, ty, white, true);
        x += font.width(tk) + gap;
        WDraw.icon(g, WarfareIcon.TICKET, x, c.centerY() - ic / 2, ic, white);
        x += ic;
        headerTickets = Rect.of(ownX, c.y(), x - ownX, c.h());
        if (showEnemy) {
            x += sep;
            if (efl != null) {
                TeamRoster.drawFlag(g, efl, Rect.of(x, c.centerY() - WTheme.FLAG_H / 2, WTheme.FLAG_W, WTheme.FLAG_H));
                x += WTheme.FLAG_W + gap;
            }
            UIDraw.text(g, font, ek, x, ty, white, true);
            x += font.width(ek);
        }
        x += sep;
        int clockX = x;
        UIDraw.text(g, font, clock, x, ty, white, true);
        x += font.width(clock) + gap;
        WDraw.icon(g, WarfareIcon.CLOCK, x, c.centerY() - ic / 2, ic, white);
        headerClock = Rect.of(clockX, c.y(), x + ic - clockX, c.h());
        headerSky = Rect.of(0, 0, 0, 0);
        if (skyTime != null) {
            x += ic + sep;
            int skyX = x;
            int timeColor = UIDraw.fade(com.pwp.coreclient.lobby.LayerText.timeColor(sky.time()), o);
            UIDraw.icon(g, skyTime, x, c.centerY() - ic / 2, ic, timeColor);
            x += ic;
            if (skyWeather != null) {
                x += gap;
                UIDraw.icon(g, skyWeather, x, c.centerY() - ic / 2, ic, white);
                x += ic;
            }
            headerSky = Rect.of(skyX, c.y(), x - skyX, c.h());
        }
    }

    /** Где в шапке значки слоя (время суток, погода) — для подсказки с условиями. */
    private Rect headerSky = Rect.of(0, 0, 0, 0);

    /** Где в шапке нарисованы свои тикеты и часы боя (для подсказок при наведении). */
    private Rect headerTickets = Rect.of(0, 0, 0, 0), headerClock = Rect.of(0, 0, 0, 0);

    private final com.pwp.coreclient.ui.UITooltip.Hover headerTip = new com.pwp.coreclient.ui.UITooltip.Hover();

    /** Подсказки значков шапки (тикеты, время боя) — общая задержка UI-кита. */
    private void renderHeaderTip(GuiGraphics g, int mx, int my) {
        String key = null;
        com.pwp.coreclient.ui.UITooltip.Content c = null;
        if (!contextMenu.isVisible() && headerTickets.contains(mx, my)) {
            key = "tickets";
            c = new com.pwp.coreclient.ui.UITooltip.Content(
                    Component.translatable("pwp_ui_game.deploy.tip.tickets"),
                    java.util.List.of(Component.translatable("pwp_ui_game.deploy.tip.tickets_desc")));
        } else if (!contextMenu.isVisible() && headerClock.contains(mx, my)) {
            key = "clock";
            c = com.pwp.coreclient.ui.UITooltip.Content.of(Component.translatable("pwp_ui_game.deploy.tip.clock"));
        } else if (!contextMenu.isVisible() && headerSky.contains(mx, my)) {
            var sky = com.pigeostudios.pwp.warfare.client.ClientLayerSky.current();
            if (sky != null) {
                key = "sky";
                c = new com.pwp.coreclient.ui.UITooltip.Content(
                        Component.translatable("pwp_ui_game.deploy.tip.layer"),
                        java.util.List.of(com.pwp.coreclient.lobby.LayerText.conditions(
                                sky.time(), sky.weather(), sky.fog(), sky.nvg())));
            }
        }
        headerTip.render(g, key, c, mx, my, width, height);
    }

    /**
     * Справа в шапке — имя дивизии крупно (Squad: «6 CANADIAN COMBAT SUPPORT BRIGADE», «ARMED FORCES OF UKRAINE»),
     * прижато к правому полю; дивизии ещё нет — фракция. Крупно не влезает — обычным шрифтом, и только потом ужимается
     * (без «…»).
     */
    private void renderHeaderSide(GuiGraphics g, Layout l, int titleRight, float o) {
        Rect s = l.headerSide();
        int x0 = Math.max(s.x(), titleRight);
        int w = s.right() - x0;
        if (w <= 0) return;
        boolean isBlue = getPlayerTeam().toUpperCase().contains("BLUE");
        String faction = preview ? DeployData.blueFaction : isBlue ? ClientData.BLUE_FACTION : ClientData.RED_FACTION;
        Component name;
        if (myDivision != null) {
            name = com.pigeostudios.pwp.warfare.util.DivisionNames.of(myDivision[0], myDivision[1], myDivision[2]);
        } else if (faction != null && !faction.isEmpty() && !faction.equals("none")) {
            name = com.pwp.coreclient.gui.screens.tabs.LobbyText.faction(faction);
        } else {
            String custom = isBlue ? ClientData.customBlueName : ClientData.customRedName;
            name = Component.literal(custom == null ? "" : custom);
        }
        if (name.getString().isEmpty()) return;
        Component caps = com.pwp.coreclient.ui.UIType.caps(name);
        var role = com.pwp.coreclient.ui.UIType.Role.TITLE;
        int big = com.pwp.coreclient.ui.UIType.width(font, caps, role, height);
        if (big <= w) {
            com.pwp.coreclient.ui.UIType.drawOnWorld(
                    g, font, caps, role, s.right() - big, s.y(), height, PWPTheme.Text.PRIMARY, o);
        } else {
            // крупно не влезло — обычным шрифтом в две строки высоты заголовка, прижато вправо (не ужимаем: TINY_TEXT)
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                    g,
                    font,
                    caps,
                    Rect.of(x0, s.y(), w, Math.max(s.h(), 2 * font.lineHeight + 1)),
                    UIDraw.fade(PWPTheme.Text.PRIMARY, o),
                    false,
                    true,
                    true);
        }
    }

    /**
     * Плоская колонка «как Squad» ({@link com.pwp.coreclient.ui.UIFlatColumn}); возвращает область содержимого с теми
     * же полями, что прежний {@code WDraw.panel} (по ним считаются клики списков).
     */
    private Rect flatPanel(GuiGraphics g, Rect r, Component title, Component aside, float o) {
        com.pwp.coreclient.ui.UIFlatColumn.draw(g, font, r, title, aside, o);
        return r.inset(Spacing.XS, headerH() + Spacing.XS, Spacing.XS, Spacing.XS);
    }

    private void renderSquadColumn(GuiGraphics g, Layout l, int mx, int my, float o) {
        boolean narrow = isNarrow(l);
        if (narrow) renderSquadCompact(g, l, mx, my, o);
        if (l.squads().w() <= 0) return;
        flatPanel(
                g,
                l.squads(),
                Component.translatable("gui.pwpwarfare.deploy.squads.title"),
                // узко: справа в шапке — переключатель «Роли», счётчик не встаёт
                narrow ? null : Component.literal(String.valueOf(DeployData.squads.size())),
                o);
        Rect list = l.squadList();
        var cmd = cmdButton();
        boolean applyVisible = cmd != com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.NONE;
        applyCmdBtn.label(cmdButtonLabel(cmd));
        applyCmdBtn.setVisible(applyVisible);
        renderCommanderRow(g, l, applyVisible, mx, my, o);
        if (!SquadList.hasSquads()) {
            // пусто — одна серая строка под строкой командира (Squad колонку просто не заполняет)
            Rect empty = Rect.of(list.x(), l.commanderRow().bottom() + Spacing.XS, list.w(), font.lineHeight);
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                    g,
                    font,
                    Component.translatable("gui.pwpwarfare.deploy.squads.empty"),
                    empty.x() + Spacing.XS,
                    empty.y(),
                    empty.w() - Spacing.XS,
                    UIDraw.fade(PWPTheme.Text.MUTED, o),
                    false);
        } else {
            // строки высокие (5 % экрана) — список прокручивается колесом под строкой командира, рисуются целые строки
            Rect area = squadArea(l);
            int content = SquadList.contentHeight(area, 0, expandedSquads, height);
            squadScroll = Math.max(0, Math.min(squadScroll, content - area.h()));
            g.enableScissor(area.x(), area.y(), area.right(), area.bottom());
            SquadList.render(g, area, -squadScroll, mx, my, expandedSquads, height);
            g.disableScissor();
            WDraw.scrollbar(g, area, content, squadScroll, o);
            SquadList.renderTooltip(g, mx, my, contextMenu.isVisible() || mapCtx.visible);
            // лидер несёт бойца: зоны поверх колонки и ник у курсора (Squad)
            SquadList.renderDrag(g, area, mx, my);
        }

        // создание отряда (только без отряда; на узком — в строке отряда)
        if (narrow) {
            chatInput.setVisible(false);
            return;
        }
        if (mySquadId < 0 && l.createRow().h() > 0) {
            Rect row = l.createRow();
            int bw = Math.min(createSquadBtn.preferredWidth(), row.w() / 3);
            int qw = Math.min(quickJoinBtn.preferredWidth(), row.w() / 3);
            Rect[] parts = Flow.row(row, Spacing.XS, Flow.Justify.START, Flow.flex(1), bw, qw);
            // колонка уже кнопок с полем — без поля (имя даст сервер), две кнопки пополам: раньше «Соз…» и «В О…»
            // (UX-аудит 30.11)
            boolean roomy =
                    row.w() >= createSquadBtn.preferredWidth() + quickJoinBtn.preferredWidth() + 2 * Spacing.XS + 48;
            if (!roomy) {
                squadInput.setVisible(false);
                Rect[] two = Flow.row(row, Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
                parts = new Rect[] {Rect.of(row.x(), row.y(), 0, 0), two[0], two[1]};
            } else {
                WDraw.field(g, parts[0], squadInput.isFocused(), o);
                placeField(squadInput, parts[0]);
                squadInput.setVisible(true);
            }
            createSquadBtn.setVisible(true);
            createSquadBtn.setBounds(parts[1]);
            createSquadBtn.render(g, mx, my, 0F);
            quickJoinBtn.setVisible(true);
            quickJoinBtn.setBounds(parts[2]);
            quickJoinBtn.render(g, mx, my, 0F);
            com.pwp.coreclient.ui.UIToast.avoid(row.outset(Spacing.XXS));
        } else {
            squadInput.setVisible(false);
            createSquadBtn.setVisible(false);
            quickJoinBtn.setVisible(false);
        }

        // чат: история + [канал][поле]
        Rect chat = l.chat();
        if (chat.h() < WTheme.DEPLOY_CHAT_MIN_H / 2) {
            chatInput.setVisible(false);
            return;
        }
        WDraw.well(g, chat, o);
        Rect head = chat.top(font.lineHeight + Spacing.XS).inset(Spacing.XS, 0);
        WDraw.icon(
                g,
                WarfareIcon.CHAT,
                head.x(),
                head.centerY() - WTheme.ICON_SMALL / 2,
                WTheme.ICON_SMALL,
                UIDraw.fade(PWPTheme.Text.CAPTION, o));
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                g,
                font,
                Component.translatable("gui.pwpwarfare.deploy.chat.title"),
                head.inset(WTheme.ICON_SMALL + Spacing.XS, 0, 0, 0),
                Align.START,
                PWPTheme.Text.CAPTION,
                false,
                o);
        Rect input = chat.bottomStrip(WTheme.FIELD_H).inset(Spacing.XXS, 0, Spacing.XXS, Spacing.XXS);
        Rect channel = channelRect(input);
        Rect field = Rect.of(
                channel.right() + Spacing.XXS, input.y(), input.right() - channel.right() - Spacing.XXS, input.h());
        Rect history = Rect.of(
                chat.x() + Spacing.XS,
                head.bottom(),
                chat.w() - 2 * Spacing.XS,
                input.y() - head.bottom() - Spacing.XXS);
        g.enableScissor(history.x(), history.y(), history.right(), history.bottom());
        int y = history.y();
        // строки чата переносятся по словам (как у Squad), не режутся «…»; рисуются только целые строки
        outer:
        for (int ci = 0; ci < ClientData.menuChatHistory.size(); ci++) {
            Component msg = ClientData.menuChatHistory.get(ci);
            for (String line : com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.lines(
                    font, msg, Math.max(1, history.w()), 0)) {
                if (y + font.lineHeight > history.bottom()) break outer;
                UIDraw.text(
                        g,
                        font,
                        Component.literal(line).withStyle(msg.getStyle()),
                        history.x(),
                        y,
                        UIDraw.fade(PWPTheme.Text.MUTED, o),
                        false);
                y += font.lineHeight + 1;
            }
        }
        g.disableScissor();
        // канал: ALL / TEAM / SQD — цвет по каналу, клик переключает
        int chColor = channelColor();
        float chH = hover.get("channel", channel.contains(mx, my));
        UIDraw.rect(g, channel, UIDraw.fade(Colors.withAlpha(chColor, WTheme.PILL_ALPHA + Math.round(0x30 * chH)), o));
        UIDraw.outline(g, channel, UIDraw.fade(chColor, o));
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                g, font, channelLabel(), channel, Align.CENTER, chColor, false, o);
        WDraw.field(g, field, chatInput.isFocused(), o);
        placeField(chatInput, field);
        chatInput.setVisible(true);
    }

    /** Узкий экран: одна строка — «Отряд: имя (N)» или поле + «Создать» + «Вступить». */
    private void renderSquadCompact(GuiGraphics g, Layout l, int mx, int my, float o) {
        chatInput.setVisible(false);
        applyCmdBtn.setVisible(false);
        // строка отряда — во всю ширину колонки (переключатель «Отряды | Роли» — в шапке колонки): раньше кнопки
        // делили её с переключателем и резались — «Созд…», «В ОТ…» (slot3)
        Rect row = l.createRow();
        if (mySquadId >= 0) {
            squadInput.setVisible(false);
            createSquadBtn.setVisible(false);
            quickJoinBtn.setVisible(false);
            String name = "?";
            int members = 0;
            for (var sq : DeployData.squads) {
                if (sq.id() == mySquadId) {
                    name = sq.name();
                    members = sq.members().size();
                }
            }
            WDraw.well(g, row, o);
            int is = WTheme.ICON_SMALL;
            WDraw.icon(
                    g,
                    WarfareIcon.SQUAD,
                    row.x() + Spacing.XS,
                    row.centerY() - is / 2,
                    is,
                    UIDraw.fade(PWPTheme.Text.ACCENT, o));
            Component t = Component.translatable("gui.pwpwarfare.deploy.squads.mine", name, members);
            // длинное имя — переносом в две строки (аудит slot4: ужатая строка лезла на «Карта | Снаряжение»)
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                    g,
                    font,
                    t,
                    row.inset(is + 2 * Spacing.XS, 0, Spacing.XS, 0),
                    UIDraw.fade(PWPTheme.Text.BODY, o),
                    false,
                    true,
                    false);
            return;
        }
        // узко: без поля названия (имя даст сервер) — две кнопки пополам, подписи целиком
        squadInput.setVisible(false);
        Rect[] parts = Flow.row(row, Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        createSquadBtn.setVisible(true);
        createSquadBtn.setBounds(parts[0]);
        createSquadBtn.render(g, mx, my, 0F);
        quickJoinBtn.setVisible(true);
        quickJoinBtn.setBounds(parts[1]);
        quickJoinBtn.render(g, mx, my, 0F);
        com.pwp.coreclient.ui.UIToast.avoid(row.outset(Spacing.XXS));
    }

    /** Узкий экран (GUI 3–4): колонки отрядов и чата нет. */
    private static boolean isNarrow(Layout l) {
        return l.content().w() < WTheme.DEPLOY_WIDE_MIN_W;
    }

    private Component narrowToggleLabel() {
        return Component.translatable(
                narrowSquads ? "gui.pwpwarfare.deploy.roles.title" : "gui.pwpwarfare.deploy.squads.title");
    }

    /**
     * Переключатель «Отряды / Роли» — справа в шапке левой колонки (узкий экран), как вкладка «Карта | Снаряжение» в
     * шапке колонки карты: подпись без плашки, подсветка при наведении.
     */
    private Rect narrowToggle(Layout l) {
        Rect panel = narrowSquads ? l.squads() : l.roles();
        if (panel.w() <= 0 || panel.h() <= 0) return Rect.of(0, 0, 0, 0);
        Rect head = panel.top(headerH() - Spacing.ACCENT_BAR);
        int w = Math.min(font.width(narrowToggleLabel()) + 2 * Spacing.SM, head.w() / 2);
        return Rect.of(head.right() - w - Spacing.XXS, head.y() + Spacing.XXS, w, head.h() - 2 * Spacing.XXS);
    }

    private void renderNarrowToggle(GuiGraphics g, Rect r, int mx, int my, float o) {
        if (r.w() <= 0) return;
        boolean over = r.contains(mx, my);
        if (over) UIDraw.rect(g, r, UIDraw.fade(WTheme.ROW_HOVER, o));
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                g,
                font,
                narrowToggleLabel(),
                r,
                Align.CENTER,
                over ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED,
                false,
                o);
    }

    private boolean applyCmdVisible() {
        return cmdButton() != com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.NONE;
    }

    /**
     * Кнопка строки командира ({@code CommanderOffice}, как у Squad): лидеру без командира — «Стать командиром»,
     * кандидату — «Снять кандидатуру», командиру — «Сложить полномочия». Превью — «Стать командиром», пока в фикстуре
     * нет командира.
     */
    private com.pigeostudios.pwp.warfare.match.CommanderOffice.Button cmdButton() {
        var none = com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.NONE;
        if (preview)
            return SquadList.previewCmdId < 0
                    ? com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.VOLUNTEER
                    : none;
        var mc = Minecraft.getInstance();
        if (mc.player == null) return none;
        String me = mc.player.getScoreboardName();
        boolean blue = getPlayerTeam().toUpperCase().contains("BLUE");
        WarfareWorldData.Squad sq = SquadUIHelper.mySquad();
        String cand = blue ? ClientData.blueCmdCandidateName : ClientData.redCmdCandidateName;
        return com.pigeostudios.pwp.warfare.match.CommanderOffice.button(
                sq != null && me.equals(sq.leader),
                sq != null ? sq.id : -1,
                blue ? ClientData.blueCMDId : ClientData.redCMDId,
                blue ? ClientData.blueCmdVoteActive : ClientData.redCmdVoteActive,
                me.equals(cand));
    }

    /** Подпись кнопки строки командира по её состоянию. */
    private Component cmdButtonLabel(com.pigeostudios.pwp.warfare.match.CommanderOffice.Button b) {
        return switch (b) {
            case WITHDRAW -> Component.translatable("pwp_ui_game.cmd.withdraw");
            case RESIGN -> Component.translatable("pwp_ui_game.cmd.resign");
            default -> Component.translatable("gui.pwpwarfare.deploy.squad.apply_cmd");
        };
    }

    /** Прокрутка списка отрядов (px). */
    private int squadScroll;

    /** Область списка отрядов — под строкой командира (она всегда первая и не прокручивается). */
    private static Rect squadArea(Layout l) {
        Rect list = l.squadList();
        Rect cmd = l.commanderRow();
        if (cmd.h() <= 0) return list;
        int top = cmd.bottom() + Spacing.XS;
        return Rect.of(list.x(), top, list.w(), Math.max(0, list.bottom() - top));
    }

    /**
     * Строка командира — первой в колонке отрядов, как у Squad (A_0820 «HanzoStyle [VOLUNTEER]», J_0019 «COMMANDER
     * PENDING»): жёлтый кружок со звездой, ник командира (лидер командного отряда) или «Командир не выбран», идёт
     * голосование — «Выборы командира: ник»; справа «Стать командиром», пока можно подать заявку.
     */
    private void renderCommanderRow(GuiGraphics g, Layout l, boolean applyVisible, int mx, int my, float o) {
        Rect row = l.commanderRow();
        if (row.h() <= 0) return;
        UIDraw.rect(g, row, UIDraw.fade(PWPTheme.Styles.Cell.BG, o));
        int d = Math.min(font.lineHeight + 5, row.h() - 4);
        float rad = d / 2F;
        int bx = row.x() + 3, by = row.centerY() - d / 2;
        MapDraw.arc(g, bx + rad, by + rad, 0F, rad, 0, 360, UIDraw.fade(PWPTheme.Colors.ACCENT, o));
        int is = Math.max(6, d - 4);
        WDraw.icon(g, WarfareIcon.STAR, bx + (d - is) / 2, by + (d - is) / 2, is, 0xFF1A1A1A);
        String team = getPlayerTeam().toUpperCase();
        boolean blue = team.contains("BLUE");
        int cmdId = preview ? SquadList.previewCmdId : blue ? ClientData.blueCMDId : ClientData.redCMDId;
        String commander = null;
        if (preview) {
            if (cmdId >= 0 && SquadList.previewSquads != null)
                for (var sq : SquadList.previewSquads) if (sq.id == cmdId) commander = sq.leader;
        } else if (cmdId != -1) {
            for (var sq : ClientData.clientSquads) if (sq.id == cmdId) commander = sq.leader;
        }
        boolean vote = !preview && (blue ? ClientData.blueCmdVoteActive : ClientData.redCmdVoteActive);
        Component text;
        int color;
        if (commander != null && !commander.isEmpty()) {
            text = Component.literal(commander);
            color = PWPTheme.Text.HEADING;
        } else if (vote) {
            String cand = blue ? ClientData.blueCmdCandidateName : ClientData.redCmdCandidateName;
            text = Component.translatable("pwp_ui_game.deploy.commander.vote", cand == null ? "" : cand);
            color = PWPTheme.Colors.TEXT_ACCENT;
        } else {
            text = com.pwp.coreclient.ui.UIType.caps(Component.translatable("pwp_ui_game.deploy.commander.pending"));
            color = PWPTheme.Text.HEADING;
        }
        int tx = bx + d + Spacing.XS;
        int right = applyVisible ? l.applyCmd().x() - Spacing.XS : row.right() - Spacing.XS;
        // рядом с кнопкой «КОМАНДИР НЕ ВЫБРАН» не влезал в строку («КОМАНДИР Н…») — перенос по словам в высоту строки
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                g,
                font,
                text,
                Rect.of(tx, row.y() + 1, Math.max(0, right - tx), Math.max(0, row.h() - 2)),
                UIDraw.fade(color, o),
                false,
                true,
                false);
        if (applyVisible) {
            applyCmdBtn.setBounds(l.applyCmd());
            applyCmdBtn.render(g, mx, my, 0F);
        }
    }

    private Rect channelRect(Rect input) {
        int w = 0;
        for (String c : CHAT_CHANNELS) {
            w = Math.max(
                    w, font.width(Component.translatable("gui.pwpwarfare.deploy.chat.channel." + c.toLowerCase())));
        }
        return input.left(Math.min(input.w() / 2, w + 2 * Spacing.XS));
    }

    private Component channelLabel() {
        return Component.translatable("gui.pwpwarfare.deploy.chat.channel." + chatChannel.toLowerCase());
    }

    private int channelColor() {
        return chatChannel.equals("ALL")
                ? PWPTheme.Text.MUTED
                : (chatChannel.equals("TEAM") ? PWPTheme.Colors.INFO : WTheme.STATUS_OK);
    }

    /** EditBox без рамки внутри нарисованного поля: текст по вертикальному центру. */
    private void placeField(EditBox box, Rect field) {
        // подсказку EditBox ваниль не обрезает: в узком поле она наезжала на соседние кнопки
        if (box == squadInput) {
            Component hint = Component.translatable("gui.pwpwarfare.deploy.squad.name_hint");
            box.setHint(font.width(hint) <= field.w() - 2 * Spacing.XS ? hint : Component.empty());
        }
        int ty = field.y() + (field.h() - font.lineHeight) / 2 + 1;
        box.setX(field.x() + Spacing.XS);
        box.setY(ty);
        box.setWidth(Math.max(1, field.w() - 2 * Spacing.XS));
        box.setHeight(Math.max(1, field.bottom() - ty));
    }

    /** Точка спавна под курсором на карте деплоя ("" — нет); подсвечивается и в списке. */
    private String mapHoverSpawn = "";

    private DeployData.SpawnPoint spawnById(String id) {
        for (var sp : DeployData.spawns) if (sp.id().equals(id)) return sp;
        return null;
    }

    private java.util.Optional<DeployData.KitRecord> kitRecord() {
        return DeployData.kits.stream()
                .filter(k -> k.name().equals(selectedKit))
                .findFirst();
    }

    /** Центр колонки: карта всегда видна (как в Squad), точки спавна кликаются прямо на ней. */
    private void renderRight(GuiGraphics g, Layout l, int mx, int my, float pt, float o) {
        // колонка карты «как Squad»: плоская колонка; выбрал роль — колонку занимают снаряжение и боец
        // (SQUAD_KIT_MENU.md §1), переключатель «Карта | Снаряжение» — справа в шапке колонки
        // режим снаряжения — «СНАРЯЖЕНИЕ : РОЛЬ», как LOADOUT : COMBAT ENGINEER у Squad
        int capW = (l.panelSwitch().w() > 0 ? l.panelSwitch().x() : l.mapPanel().right())
                - l.mapPanel().x()
                - 8;
        Component caption = compactLoadout
                ? loadoutCaption(font, selectedKit, capW)
                : Component.translatable("gui.pwpwarfare.deploy.map.title");
        com.pwp.coreclient.ui.UIFlatColumn.draw(g, font, l.mapPanel(), caption, o);
        renderPanelSwitch(g, l, mx, my, o);
        if (compactLoadout) {
            renderKitView(g, l, mx, my, o);
            mapHoverSpawn = "";
            return;
        }
        if (preview && (Minecraft.getInstance().player == null || Minecraft.getInstance().level == null)) {
            // галерея без мира: условная карта (сетка, дороги, точки спавна) вместо заглушки — сравнение со Squad
            renderPreviewMap(g, l.map(), mx, my, o);
        } else if (Minecraft.getInstance().player == null || Minecraft.getInstance().level == null) {
            WDraw.emptyState(
                    g,
                    font,
                    l.map(),
                    WarfareIcon.MAP,
                    Component.translatable("gui.pwpwarfare.deploy.map.no_world"),
                    null,
                    o);
            mapHoverSpawn = "";
        } else {
            if (mapNeedsInit || !l.map().equals(lastMapRect)) initRightMap(l.map());
            rightMapRenderer.tickAnim();
            rightMapRenderer.render(g, mx, my, pt);
            renderSpawnOverlay(g, l, mx, my);
            renderMapPlates(g, l.map(), mx, my, o);
            mapCtx.render(g, mx, my);
            if (pathActive) {
                Rect hint = l.map().top(font.lineHeight + Spacing.SM).inset(Spacing.XS, Spacing.XS, Spacing.XS, 0);
                UIDraw.rect(g, hint.outset(Spacing.XXS), UIDraw.fade(PWPTheme.Styles.Tooltip.BG, o));
                com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                        g,
                        font,
                        Component.translatable("gui.pwpwarfare.deploy.map.path_hint"),
                        hint,
                        Align.CENTER,
                        WTheme.STATUS_OK,
                        true,
                        o);
            }
        }
    }

    /** Мир фикстуры для условной карты: квадрат ±1200 блоков. */
    private static final int PREVIEW_MAP_HALF = 1200;

    /**
     * Тест-стенд: условная карта на месте карты матча — песочный фон, поля, дорога, река, сетка квадратов и точки
     * спавна фикстуры кольцами с подписями (как на настоящей карте деплоя: выбранная — акцентом, недоступная —
     * красным). Ничего не шлёт, данных мира не читает.
     */
    private void renderPreviewMap(GuiGraphics g, Rect map, int mx, int my, float o) {
        if (map.w() <= 0 || map.h() <= 0) return;
        int side = Math.min(map.w(), map.h());
        Rect m = Rect.of(map.centerX() - side / 2, map.centerY() - side / 2, side, side);
        UIDraw.rect(g, map, UIDraw.fade(0xFF2A2822, o));
        UIDraw.rect(g, m, UIDraw.fade(0xFFB9A57E, o));
        g.enableScissor(m.x(), m.y(), m.right(), m.bottom());
        // поля и перелески — прямоугольники разных тонов (детерминированно от размера)
        int[] tones = {0xFFA8996F, 0xFFC4B28A, 0xFF8E8A5E, 0xFF9FA070};
        for (int i = 0; i < 14; i++) {
            int px = m.x() + (int) ((i * 0.37 % 1.0) * side);
            int py = m.y() + (int) ((i * 0.61 % 1.0) * side);
            int pw = side / 6 + (i * 7 % 5) * side / 40;
            int ph = side / 8 + (i * 3 % 4) * side / 40;
            UIDraw.rect(g, Rect.of(px, py, pw, ph), UIDraw.fade(tones[i % tones.length], o));
        }
        // река — ступенчатая полоса, дорога — светлая диагональ
        for (int x = 0; x < side; x += 2) {
            int ry = m.y() + side * 3 / 4 + (int) (Math.sin(x / (double) side * 7.0) * side / 18);
            g.fill(m.x() + x, ry, m.x() + x + 2, ry + Math.max(2, side / 60), UIDraw.fade(0xFF5F7D86, o));
            int dy = m.y() + side / 5 + x * 3 / 5;
            g.fill(m.x() + x, dy, m.x() + x + 2, dy + 2, UIDraw.fade(0xFFE2D6B6, o));
        }
        // сетка квадратов 7 × 7 (волосяные линии)
        for (int i = 1; i < 7; i++) {
            int gx = m.x() + side * i / 7, gy = m.y() + side * i / 7;
            UIDraw.vline(g, gx, m.y(), m.bottom(), UIDraw.fade(0x40000000, o));
            g.fill(m.x(), gy, m.right(), gy + 1, UIDraw.fade(0x40000000, o));
        }
        // точки спавна: кольцо и подпись (выбранная/наведённая — со статусом), без наложений подписей
        spawnLabels.reset(m.x(), m.y(), m.w(), m.h());
        for (var sp : DeployData.spawns) {
            float sx = (float) (m.x() + (sp.pos().getX() + PREVIEW_MAP_HALF) / (2.0 * PREVIEW_MAP_HALF) * side);
            float sy = (float) (m.y() + (sp.pos().getZ() + PREVIEW_MAP_HALF) / (2.0 * PREVIEW_MAP_HALF) * side);
            boolean off = SpawnPanel.blocked(sp);
            boolean sel = sp.id().equals(selectedSpawn);
            int color = off
                    ? WTheme.DEPLOY_SPAWN_RING_OFF
                    : sel ? WTheme.DEPLOY_SPAWN_RING_SELECTED : WTheme.DEPLOY_SPAWN_RING;
            float r = sel ? WTheme.DEPLOY_SPAWN_RING_SEL_R : WTheme.DEPLOY_SPAWN_RING_R;
            MapDraw.arc(g, sx, sy, r - 1.5F, r, 0, 360, UIDraw.fade(color, o));
            int ri = (int) Math.ceil(r);
            spawnLabels.block((int) sx - ri, (int) sy - ri, 2 * ri, 2 * ri);
        }
        for (var sp : DeployData.spawns) {
            float sx = (float) (m.x() + (sp.pos().getX() + PREVIEW_MAP_HALF) / (2.0 * PREVIEW_MAP_HALF) * side);
            float sy = (float) (m.y() + (sp.pos().getZ() + PREVIEW_MAP_HALF) / (2.0 * PREVIEW_MAP_HALF) * side);
            boolean off = SpawnPanel.blocked(sp);
            boolean sel = sp.id().equals(selectedSpawn);
            Component label = Component.literal(sp.name());
            if (sel) label = label.copy().append("  ").append(SpawnPanel.statusText(sp.status()));
            int tc = off ? WTheme.DEPLOY_SPAWN_RING_OFF : sel ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Text.HEADING;
            int ri = (int) Math.ceil(sel ? WTheme.DEPLOY_SPAWN_RING_SEL_R : WTheme.DEPLOY_SPAWN_RING_R);
            var spot = spawnLabels.place(
                    (int) sx,
                    (int) sy,
                    ri,
                    MapDraw.labelWidth(font, label),
                    MapDraw.labelHeight(font),
                    Spacing.XXS,
                    com.pigeostudios.pwp.warfare.map.LabelPlacer.ABOVE_FIRST);
            if (spot != null) MapDraw.labelAt(g, font, label, spot.x(), spot.y(), UIDraw.fade(tc, o));
        }
        g.disableScissor();
        mapHoverSpawn = "";
    }

    /** Снаряжение и боец на месте карты (как меню кита Squad): слева панель кита, справа боец в полный рост. */
    private void renderKitView(GuiGraphics g, Layout l, int mx, int my, float o) {
        if (l.loadout().h() <= 0) return;
        loadout.render(g, l.loadout(), mx, my, selectedKit, o);
        if (l.portrait().w() <= 0) return;
        var p = com.pwp.coreclient.ui.layout.DeployKitLayout.portrait(
                l.portrait(), font.lineHeight, font.lineHeight * PWPTheme.Text.SCALE_TITLE);
        portrait.render(g, p.figure(), mx, my, getSelectedWeapon(), getSelectedArmor(), o);
        renderRoleCaption(g, p, kitRecord().orElse(null), selectedKit, o);
    }

    /**
     * Шапка колонки снаряжения: «СНАРЯЖЕНИЕ : РОЛЬ», а если не влезает до переключателя — просто «СНАРЯЖЕНИЕ» (имя роли
     * крупно под бойцом; аудит slot4: «…» в заголовке и наложение на «Карта | Снаряжение»).
     */
    static Component loadoutCaption(net.minecraft.client.gui.Font font, String kit, int maxW) {
        Component full = Component.translatable("pwp_ui_game.deploy.loadout.title", DeployData.getDisplayName(kit));
        if (font.width(com.pwp.coreclient.ui.UIType.caps(full)) <= maxW) return full;
        return Component.translatable("gui.pwpwarfare.deploy.loadout.panel");
    }

    /** Окно вариантов ствола открывается поверх колонки ролей и точек (как у Squad). */
    private static Rect variantArea(Layout l) {
        Rect a = l.roles().h() > 0 ? l.roles() : l.spawns();
        int bottom = Math.max(l.spawns().bottom(), l.chat().bottom());
        return Rect.of(a.x(), a.y(), a.w(), Math.max(0, bottom - a.y()));
    }

    /**
     * Подпись роли под бойцом, как у Squad (SQUAD_KIT_MENU.md §2.7): значок роли, имя КАПС крупно, зелёная линия 2 px,
     * описание до трёх строк. Общая для K и {@link KitPreviewScreen}.
     */
    static void renderRoleCaption(
            GuiGraphics g,
            com.pwp.coreclient.ui.layout.DeployKitLayout.Portrait p,
            DeployData.KitRecord kit,
            String kitName,
            float o) {
        var font = Minecraft.getInstance().font;
        if (p.name().h() <= 0) return;
        String file = DeployData.kitIconFileName(kitName == null ? "" : kitName);
        ResourceLocation tex = ResourceLocation.tryBuild("pwpwarfare", "textures/gui/kits/" + file + ".png");
        if (tex != null
                && Minecraft.getInstance().getResourceManager().getResource(tex).isPresent()) {
            int is = Math.min(p.icon().w(), p.icon().h());
            int ix = p.icon().x(), iy = p.icon().centerY() - is / 2;
            UIDraw.blitTinted(g, UIDraw.fade(0xFFFFFFFF, o), () -> g.blit(tex, ix, iy, 0, 0, is, is, is, is));
        }
        Component name = com.pwp.coreclient.ui.UIType.caps(Component.literal(DeployData.getDisplayName(kitName)));
        var role = com.pwp.coreclient.ui.UIType.Role.TITLE;
        int sh = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int big = com.pwp.coreclient.ui.UIType.width(font, name, role, sh);
        if (big <= p.name().w()) {
            com.pwp.coreclient.ui.UIType.drawOnWorld(
                    g, font, name, role, p.name().x(), p.name().y(), sh, PWPTheme.Text.PRIMARY, o);
        } else {
            // длинное имя — ×1 в две строки высоты крупного шрифта (не ужимаем)
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                    g, font, name, p.name(), UIDraw.fade(PWPTheme.Text.PRIMARY, o), true, true, false);
        }
        UIDraw.rect(g, p.rule(), UIDraw.fade(WTheme.STATUS_OK, o));
        String desc = kit != null ? kit.description() : null;
        Component what = kitName == null ? null : RoleGrid.whatYouDo(kitName);
        int maxLines = com.pwp.coreclient.ui.layout.DeployKitLayout.DESC_LINES;
        int dw = Math.max(1, p.desc().w());
        Component text = desc != null && !desc.isEmpty() ? Component.literal(desc) : what;
        // описание длиннее трёх строк — короткая фраза роли «что делаешь» (вместо обрезки «…»)
        if (text != null
                && what != null
                && com.pwp.coreclient.ui.layout.WordWrap.wrap(text.getString(), dw, 0, font::width)
                                .size()
                        > maxLines) text = what;
        if (text != null) {
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                    g, font, text, p.desc(), UIDraw.fade(PWPTheme.Text.BODY, o), false, false, false);
        }
    }

    /**
     * Плашки сверху карты (этап 10 беты): приглашение в отряд «Ник зовёт в Alpha · 45 с [Вступить] [Отклонить]» и,
     * пока игрок мёртв или в ноке, «чем убит» (оружие/техника, расстояние, сторона; врага — без ника).
     */
    private void renderMapPlates(GuiGraphics g, Rect map, int mx, int my, float o) {
        int lh = font.lineHeight;
        int y = map.y() + Spacing.XS;
        int w = Math.min(map.w() - 2 * Spacing.XS, WTheme.DEPLOY_CTA_MAX_W * 2);
        var p = Minecraft.getInstance().player;
        var inv = preview ? null : com.pigeostudios.pwp.warfare.client.ClientSquadInvite.pending();
        inviteYesBtn.setVisible(inv != null);
        inviteNoBtn.setVisible(inv != null);
        if (inv != null) {
            int bh = WTheme.SMALL_BUTTON_H + Spacing.XXS;
            Rect plate = Rect.of(map.centerX() - w / 2, y, w, lh + Spacing.XS + bh + 2 * Spacing.XS);
            UIDraw.glass(g, plate, o, true);
            UIDraw.accentBar(
                    g, plate.x(), plate.y(), plate.h(), Spacing.ACCENT_BAR, UIDraw.fade(PWPTheme.Colors.ACCENT, o));
            Rect in = plate.inset(Spacing.SM, Spacing.XS, Spacing.SM, Spacing.XS);
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                    g,
                    font,
                    Component.translatable(
                            "gui.pwpwarfare.squad.invite.plate", inv.inviter(), inv.squadName(), inv.secondsLeft()),
                    in.top(lh),
                    Align.CENTER,
                    PWPTheme.Text.HEADING,
                    false,
                    o);
            Rect[] b = Flow.row(in.bottomStrip(bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
            inviteYesBtn.setBounds(b[0]);
            inviteNoBtn.setBounds(b[1]);
            inviteYesBtn.render(g, mx, my, 0F);
            inviteNoBtn.render(g, mx, my, 0F);
            y = plate.bottom() + Spacing.XS;
        }
        boolean dead = p != null && (p.isDeadOrDying() || ClientData.DOWNED_PLAYERS.contains(p.getId()));
        Component cause = dead ? com.pigeostudios.pwp.warfare.client.ClientDeathInfo.line() : null;
        if (cause != null) {
            Rect plate = Rect.of(map.centerX() - w / 2, y, w, lh + 2 * Spacing.XS);
            UIDraw.glass(g, plate, o, true);
            UIDraw.accentBar(
                    g, plate.x(), plate.y(), plate.h(), Spacing.ACCENT_BAR, UIDraw.fade(PWPTheme.Colors.DANGER, o));
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                    g, font, cause, plate.inset(Spacing.SM, 0), Align.CENTER, PWPTheme.Text.DANGER, false, o);
        }
    }

    /**
     * Точки спавна поверх карты: кольцо (под курсором — ярче, выбранная — пульсирует акцентом,
     * недоступная — красная) и подпись с именем; у выбранной/наведённой — ещё статус.
     */
    private final com.pigeostudios.pwp.warfare.map.LabelPlacer spawnLabels =
            new com.pigeostudios.pwp.warfare.map.LabelPlacer();

    private void renderSpawnOverlay(GuiGraphics g, Layout l, int mx, int my) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        Rect map = l.map();
        String hit = !mapCtx.visible && map.contains(mx, my) ? getSpawnAtMap(mx, my) : null;
        mapHoverSpawn = hit != null ? hit : "";
        int headerH = headerH();
        String listHover =
                spawns.hoveredId(mx, my, l.spawns().inset(Spacing.XS, headerH + Spacing.XS, Spacing.XS, Spacing.XS));
        var v = rightMapRenderer.view(p);
        double ph = (System.currentTimeMillis() % WTheme.DEPLOY_SPAWN_PULSE_MS) / (double) WTheme.DEPLOY_SPAWN_PULSE_MS;
        float pulse = (float) (0.5 + 0.5 * Math.sin(ph * Math.PI * 2));
        g.enableScissor(map.x(), map.y(), map.right(), map.bottom());
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        // подписи без наложений (этап 12): выбранная и наведённая — первыми, остальные — куда влезут
        spawnLabels.reset(map.x(), map.y(), map.w(), map.h());
        // плашки зума/шкалы/розы карты — подписи точек спавна их обходят
        var viewer = Minecraft.getInstance().player;
        if (viewer != null) {
            com.pigeostudios.pwp.warfare.client.gui.map.MapHud.blockHud(
                    spawnLabels, font, rightMapRenderer.view(viewer));
        }
        // значки самой карты (мейн, техника, точки) и её подписи — тоже заняты: «Основа» не ложится на машину
        for (int[] r : rightMapRenderer.occupied()) spawnLabels.block(r[0], r[1], r[2] - r[0], r[3] - r[1]);
        var ordered = new java.util.ArrayList<>(DeployData.spawns);
        ordered.sort(java.util.Comparator.comparingInt(sp -> sp.id().equals(selectedSpawn)
                ? 0
                : sp.id().equals(mapHoverSpawn) || sp.id().equals(listHover) ? 1 : 2));
        for (var sp : ordered) {
            float sx = (float) v.sx(sp.pos().getX() + 0.5);
            float sy = (float) v.sy(sp.pos().getZ() + 0.5);
            if (!map.contains((int) sx, (int) sy)) continue;
            boolean off = SpawnPanel.blocked(sp);
            boolean sel = sp.id().equals(selectedSpawn);
            boolean hov = sp.id().equals(mapHoverSpawn) || sp.id().equals(listHover);
            int color = off
                    ? WTheme.DEPLOY_SPAWN_RING_OFF
                    : sel
                            ? WTheme.DEPLOY_SPAWN_RING_SELECTED
                            : hov ? WTheme.DEPLOY_SPAWN_RING_HOVER : WTheme.DEPLOY_SPAWN_RING;
            float r =
                    sel ? WTheme.DEPLOY_SPAWN_RING_SEL_R + pulse * 2F : WTheme.DEPLOY_SPAWN_RING_R + (hov ? 1.5F : 0F);
            MapDraw.arc(g, sx, sy, r - 1.5F, r, 0, 360, color);
            if (sel) MapDraw.arc(g, sx, sy, r + 2F, r + 3F, 0, 360, Colors.multiplyAlpha(color, 1F - pulse));
            Component label = Component.literal(sp.name());
            if (sel || hov) label = label.copy().append("  ").append(SpawnPanel.statusText(sp.status()));
            int tc = off ? WTheme.DEPLOY_SPAWN_RING_OFF : sel ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Text.HEADING;
            int ri = (int) Math.ceil(r);
            spawnLabels.block((int) sx - ri, (int) sy - ri, 2 * ri, 2 * ri);
            var spot = spawnLabels.place(
                    (int) sx,
                    (int) sy,
                    ri,
                    MapDraw.labelWidth(font, label),
                    MapDraw.labelHeight(font),
                    Spacing.XXS,
                    com.pigeostudios.pwp.warfare.map.LabelPlacer.ABOVE_FIRST);
            if (spot != null) MapDraw.labelAt(g, font, label, spot.x(), spot.y(), tc);
        }
        g.pose().popPose();
        g.disableScissor();
    }

    /** Что мешает деплою прямо сейчас (или «готово»): подсказка под шагами. Цвет — в colorOut[0]. */
    private Component deployHint(int[] colorOut) {
        var p = Minecraft.getInstance().player;
        colorOut[0] = WTheme.DEPLOY_STEP_TODO;
        if (p == null) return Component.empty();
        boolean dead = p.isDeadOrDying() || ClientData.DOWNED_PLAYERS.contains(p.getId());
        var kit = kitRecord();
        DeployData.SpawnPoint sp = spawnById(selectedSpawn);
        var rb = roleButton(dead);
        if (rb == com.pigeostudios.pwp.warfare.match.RoleView.Button.UNAVAILABLE && kit.isPresent()) {
            // кнопка «Роль недоступна» — причина здесь же, без наведения (Squad: баннер правила)
            String reason = kit.get().reason();
            return reason == null || reason.isEmpty()
                    ? Component.translatable("gui.pwpwarfare.deploy.hint.kit_unavailable")
                    : Component.translatable(
                            "gui.pwpwarfare.deploy.hint.kit_reason",
                            com.pigeostudios.pwp.warfare.network.KitReasonText.withHint(reason));
        }
        if (rb == com.pigeostudios.pwp.warfare.match.RoleView.Button.SWITCH) {
            return Component.translatable(
                    "pwp_ui_game.deploy.hint.take_role",
                    DeployData.getDisplayName(selectedKit),
                    Component.translatable("pwp_ui_game.deploy.take_role"));
        }
        if (!dead) {
            // одна строка «что сейчас делать» — по шагу DeployGuide
            var step = guideStep();
            colorOut[0] = switch (step) {
                case WAIT_START, FIGHT -> WTheme.DEPLOY_STEP_DONE;
                default -> WTheme.DEPLOY_STEP_TODO;
            };
            if (step == com.pigeostudios.pwp.warfare.match.DeployGuide.Step.ROLE
                    && kit.isPresent()
                    && !kit.get().available()
                    && !kit.get().reason().isEmpty()) {
                return Component.translatable(
                        "gui.pwpwarfare.deploy.hint.kit_reason",
                        com.pigeostudios.pwp.warfare.network.KitReasonText.withHint(
                                kit.get().reason()));
            }
            String key = "gui.pwpwarfare.deploy.guide." + step.name().toLowerCase(java.util.Locale.ROOT);
            return switch (step) {
                case SQUAD -> Component.translatable(
                        key, Component.translatable("gui.pwpwarfare.deploy.button.join_squad"));
                case TAKE_KIT -> Component.translatable(
                        key, Component.translatable("gui.pwpwarfare.deploy.button.take_kit"));
                case WAIT_START -> Component.translatable(
                        key,
                        com.pigeostudios.pwp.warfare.client.ClientStaging.mmss(
                                com.pigeostudios.pwp.warfare.client.ClientStaging.secondsLeft()));
                default -> Component.translatable(key);
            };
        }
        if (kit.isPresent() && !kit.get().available()) {
            String reason = kit.get().reason();
            return reason == null || reason.isEmpty()
                    ? Component.translatable("gui.pwpwarfare.deploy.hint.kit_unavailable")
                    : Component.translatable(
                            "gui.pwpwarfare.deploy.hint.kit_reason",
                            com.pigeostudios.pwp.warfare.network.KitReasonText.withHint(reason));
        }
        if (sp == null) return Component.translatable("gui.pwpwarfare.deploy.hint.pick_spawn");
        if (SpawnPanel.blocked(sp)) return Component.translatable("gui.pwpwarfare.deploy.hint.spawn_blocked");
        int sec = secondsLeft();
        if (sec > 0) {
            colorOut[0] = PWPTheme.Text.BODY;
            return Component.translatable("gui.pwpwarfare.deploy.hint.wait", mmss(sec));
        }
        colorOut[0] = WTheme.DEPLOY_STEP_DONE;
        return Component.translatable(
                "gui.pwpwarfare.deploy.hint.ready", Component.translatable("gui.pwpwarfare.deploy.button.respawn"));
    }

    /**
     * Низ как у Squad (A_0820: внизу только кнопка): главная кнопка справа внизу — её подпись уже шаг {@code DeployGuide}
     * («Вступить в отряд», «Выбрать роль», «Взять снаряжение», таймер, «Возродиться»); слева от неё, прижата к кнопке,
     * одна подсказка «что сейчас делать» до двух строк (причина отказа роли — целиком). Полосы шагов «1 точка · 2 роль ·
     * 3 снаряжение» нет: выбранные точка и роль видны подсветкой в своих колонках.
     */
    private void renderBottom(GuiGraphics g, Layout l, int mx, int my, float o) {
        Rect area = l.steps();
        // голосование «готовы» (ожидание): ЗА/ПРОТИВ рядом слева от главной кнопки, в той же строке
        boolean vote = ClientData.voteActive;
        readyYesBtn.setVisible(vote);
        readyNoBtn.setVisible(vote);
        if (vote && area.w() > 0) {
            int vw = Math.min(Math.max(readyYesBtn.preferredWidth(), readyNoBtn.preferredWidth()), area.w() / 4);
            Rect nr = Rect.of(area.right() - vw, area.y(), vw, area.h());
            Rect vr = Rect.of(nr.x() - Spacing.XS - vw, area.y(), vw, area.h());
            readyYesBtn.setBounds(vr);
            readyNoBtn.setBounds(nr);
            readyYesBtn.render(g, mx, my, 0F);
            readyNoBtn.render(g, mx, my, 0F);
            area = Rect.of(area.x(), area.y(), Math.max(0, vr.x() - area.x() - Spacing.SM), area.h());
        }
        int[] hc = {0};
        Component hint = deployHint(hc);
        // подсказка не влезает в две строки (узкое окно, длинная причина отказа) — она важнее строки «текущая роль»:
        // забирает её место, а не режется «…»
        boolean roleRow = true;
        if (area.w() > 0
                && !hint.getString().isEmpty()
                && com.pwp.coreclient.ui.layout.WordWrap.wrap(hint.getString(), area.w(), 0, font::width)
                                .size()
                        > 2) {
            roleRow = false;
            area = Rect.of(
                    l.currentRole().x(),
                    area.y(),
                    area.right() - l.currentRole().x(),
                    area.h());
        }
        if (roleRow) renderCurrentRole(g, l, o);
        if (area.w() > 0 && !hint.getString().isEmpty()) {
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                    g, font, hint, area, UIDraw.fade(hc[0], o), false, true, true);
        }

        // справа: крупная кнопка деплоя + полоса таймера (заполняется к готовности)
        int sec = secondsLeft();
        selectSpawnBtn.setBounds(l.deployButton());
        selectSpawnBtn.render(g, mx, my, 0F);
        float frac = DeployData.deployTimer > 0 ? 1F - sec / (float) DeployData.deployTimer : 1F;
        WDraw.progress(g, l.timerBar(), frac, WTheme.TIMER_TRACK, sec > 0 ? WTheme.TIMER_FILL : WTheme.STATUS_OK, o);
    }

    /**
     * «ТЕКУЩАЯ РОЛЬ │ ◇ Роль» слева внизу под колонкой отрядов, как у Squad (J_0019, A_2149): роль, которая сейчас у
     * игрока (сервер — {@code myCurrentKit}), а не та, что подсвечена в сетке; своей роли нет — выбранная в сетке
     * (рекомендация RoleAdvice), нет и её — «не выбрана».
     */
    private void renderCurrentRole(GuiGraphics g, Layout l, float o) {
        Rect r = l.currentRole();
        if (r.w() <= 0) return;
        String cur = preview ? selectedKit : ClientData.myCurrentKit;
        // своей роли нет — рекомендованная (RoleAdvice), но не открытая для просмотра: «смотришь ≠ взял» (RoleView)
        if (cur == null || cur.isEmpty() || "Unassigned".equals(cur)) cur = preview ? selectedKit : recommendedKit;
        boolean known = cur != null && !cur.isEmpty() && !"Unassigned".equals(cur);
        Component caption =
                com.pwp.coreclient.ui.UIType.caps(Component.translatable("pwp_ui_game.deploy.current_role"));
        int ty = r.centerY() - font.lineHeight / 2 + 1;
        int cw = com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                g, font, caption, r.x(), ty, r.w() / 2, UIDraw.fade(PWPTheme.Text.HEADING, o), false);
        int x = r.x() + cw + Spacing.SM;
        UIDraw.rect(g, Rect.of(x, r.y() + 3, 1, r.h() - 6), UIDraw.fade(PWPTheme.Styles.Glass.BORDER, o));
        x += 1 + Spacing.SM;
        int is = font.lineHeight + 2;
        if (known) {
            ResourceLocation tex = kitIconTex(cur);
            if (tex != null) {
                int ix = x, iy = r.centerY() - is / 2;
                UIDraw.blitTinted(g, UIDraw.fade(WTheme.STATUS_OK, o), () -> g.blit(tex, ix, iy, 0, 0, is, is, is, is));
                x += is + Spacing.XS;
            }
        }
        Component name = known
                ? com.pwp.coreclient.ui.UIType.caps(Component.literal(DeployData.getDisplayName(cur)))
                : Component.translatable("pwp_ui_game.deploy.current_role.none");
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                g,
                font,
                name,
                x,
                ty,
                r.right() - x,
                UIDraw.fade(known ? WTheme.STATUS_OK : PWPTheme.Text.MUTED, o),
                false);
    }

    private final Map<String, Boolean> kitIconExists = new java.util.HashMap<>();

    /** Значок роли из ресурсов (как в сетке ролей) или null. */
    private ResourceLocation kitIconTex(String kit) {
        String file = DeployData.kitIconFileName(kit);
        ResourceLocation rl = ResourceLocation.tryBuild("pwpwarfare", "textures/gui/kits/" + file + ".png");
        if (rl == null) return null;
        boolean ok = kitIconExists.computeIfAbsent(file, f -> Minecraft.getInstance()
                .getResourceManager()
                .getResource(rl)
                .isPresent());
        return ok ? rl : null;
    }

    private String getPlayerTeam() {
        var p = Minecraft.getInstance().player;
        return p != null && p.getTeam() != null ? p.getTeam().getName() : "NEUTRAL";
    }

    // ══════════════════ ПРЕДМЕТЫ ══════════════════

    private ItemStack getSelectedWeapon() {
        var ko = DeployData.kits.stream()
                .filter(k -> k.name().equals(selectedKit))
                .findFirst();
        if (ko.isEmpty()) return ItemStack.EMPTY;
        for (var sl : ko.get().loadout()) {
            if (sl.label().equals("PRIMARY")) {
                int s = DeployData.getSelectedIndex(ko.get().name(), sl.label());
                if (s >= 0 && s < sl.options().size())
                    return sl.options().get(s).stack();
            }
        }
        return ItemStack.EMPTY;
    }

    private List<ItemStack> getSelectedArmor() {
        var ko = DeployData.kits.stream()
                .filter(k -> k.name().equals(selectedKit))
                .findFirst();
        return ko.map(DeployData.KitRecord::armor).orElse(List.of());
    }

    // ══════════════════ МЫШЬ ══════════════════

    private static boolean isPlayerCMD(LocalPlayer p) {
        String name = p.getScoreboardName();
        String team = p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "NEUTRAL";
        int cmdId = team.contains("BLUE") ? ClientData.blueCMDId : ClientData.redCMDId;
        if (cmdId == -1) return false;
        for (var sq : ClientData.clientSquads) {
            if (sq.id == cmdId && sq.members.contains(name)) return true;
        }
        return false;
    }

    private int toWorldX(double mx) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return 0;
        return (int) (rightMapRenderer.getCenterX(p)
                + (mx - (rightMapRenderer.mapX + rightMapRenderer.mapWidth / 2.0))
                        * rightMapRenderer.getBlocksPerPixel());
    }

    private int toWorldZ(double my) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return 0;
        return (int) (rightMapRenderer.getCenterZ(p)
                + (my - (rightMapRenderer.mapY + rightMapRenderer.mapHeight / 2.0))
                        * rightMapRenderer.getBlocksPerPixel());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int btn) {
        if (mapCtx.visible) return mapCtx.mouseClicked(mx, my, btn);
        if (contextMenu.isVisible()) {
            contextMenu.mouseClicked(mx, my, btn);
            return true;
        }
        Layout l = layout();
        if (btn == 0 && closeBtn.mouseClicked(mx, my, btn)) return true;
        if (activeTab == TAB_TEAMS && switchTeamBtn.isVisible() && switchTeamBtn.mouseClicked(mx, my, btn)) return true;
        if (activeTab == TAB_TEAMS && btn == 0) {
            // лидер зовёт союзника в свой отряд (этап 10 беты); право проверит сервер
            String target = roster.inviteAt(mx, my);
            if (target != null) {
                send(new com.pigeostudios.pwp.warfare.squad.SquadInviteService.Invite(target));
                return true;
            }
        }
        if (activeTab == TAB_DEPLOY && compactLoadout && loadout.windowOpen()) {
            // окно вариантов поверх колонок: плитка выбирает, клик мимо закрывает
            if (loadout.mouseClicked(mx, my, btn, l.loadout(), variantArea(l), selectedKit)
                    == LoadoutPanel.Click.CHANGED) sendKitSelection();
            return true;
        }
        if (activeTab == TAB_DEPLOY) {
            if (inviteYesBtn.isVisible() && inviteYesBtn.mouseClicked(mx, my, btn)) return true;
            if (inviteNoBtn.isVisible() && inviteNoBtn.mouseClicked(mx, my, btn)) return true;
            if (btn == 0 && isNarrow(l) && narrowToggle(l).contains(mx, my)) {
                narrowSquads = !narrowSquads;
                return true;
            }
            if (readyYesBtn.isVisible() && readyYesBtn.mouseClicked(mx, my, btn)) return true;
            if (readyNoBtn.isVisible() && readyNoBtn.mouseClicked(mx, my, btn)) return true;
            if (quickJoinBtn.isVisible() && quickJoinBtn.mouseClicked(mx, my, btn)) return true;
            if (selectSpawnBtn.isVisible() && selectSpawnBtn.mouseClicked(mx, my, btn)) return true;
            if (applyCmdBtn.isVisible() && applyCmdBtn.mouseClicked(mx, my, btn)) return true;
            if (createSquadBtn.isVisible() && createSquadBtn.mouseClicked(mx, my, btn)) return true;
        }
        if (super.mouseClicked(mx, my, btn)) return true;

        // вкладки
        for (int i = 0; i < l.tabs().length; i++) {
            if (l.tabs()[i].contains(mx, my)) {
                activeTab = i;
                return true;
            }
        }

        if (activeTab == TAB_RULES) {
            Rect c = l.content().inset(Spacing.XS, headerH() + Spacing.XS, Spacing.XS, Spacing.XS);
            rules.mouseClicked(mx, my, btn, c);
            return true;
        }

        if (activeTab == TAB_DEPLOY) {
            // ── ОТРЯДЫ: ПКМ — меню отряда / бойца (Squad) ──
            if (btn == 1
                    && l.squadList().contains(mx, my)
                    && !preview
                    && Minecraft.getInstance().level != null
                    && SquadList.rightClick(squadArea(l), -squadScroll, mx, my, expandedSquads, contextMenu, height))
                return true;
            // ── ОТРЯДЫ (SquadUIHelper) ──
            if (btn == 0 && l.squads().contains(mx, my)) {
                Rect list = l.squadList();
                if (list.contains(mx, my) && !preview && Minecraft.getInstance().level != null) {
                    SquadList.click(squadArea(l), -squadScroll, mx, my, expandedSquads, contextMenu, height);
                    if (!contextMenu.isVisible()) return true;
                }
                // переключатель канала чата
                Rect input = l.chat().bottomStrip(WTheme.FIELD_H).inset(Spacing.XXS, 0, Spacing.XXS, Spacing.XXS);
                if (channelRect(input).contains(mx, my)) {
                    int chIdx = java.util.Arrays.asList(CHAT_CHANNELS).indexOf(chatChannel);
                    chatChannel = CHAT_CHANNELS[(chIdx + 1) % CHAT_CHANNELS.length];
                    return true;
                }
            }

            int headerH = headerH();
            // ── ПЕРЕКЛЮЧАТЕЛЬ «Роли | Снаряжение» (низкий экран) ──
            if (btn == 0 && l.panelSwitch().contains(mx, my)) {
                Rect[] h = switchHalves(l.panelSwitch());
                compactLoadout = h[1].contains(mx, my);
                return true;
            }
            // ── РОЛИ ── «смотришь ≠ взял» (как в Squad, RoleView): клик только открывает роль — и красную тоже;
            // роль уходит серверу главной кнопкой (возродиться / взять снаряжение / взять роль)
            DeployData.KitRecord picked = l.roles().h() <= 0
                    ? null
                    : roles.kitAt(
                            mx, my, btn, l.roles().inset(Spacing.XS, headerH + Spacing.XS, Spacing.XS, Spacing.XS));
            if (picked != null) {
                selectedKit = picked.name();
                kitPickedByUser = true;
                if (!picked.available()) denyRole(picked);
                // как в Squad: открыл роль — сразу её снаряжение и варианты ствола
                if (l.panelSwitch().h() > 0) compactLoadout = true;
                return true;
            }

            // ── ТОЧКИ СПАВНА ──
            Rect spawnArea = l.spawns().inset(Spacing.XS, headerH + Spacing.XS, Spacing.XS, Spacing.XS);
            DeployData.SpawnPoint spAt = btn == 0 ? spawns.pointAt(mx, my, spawnArea) : null;
            String sp = spawns.mouseClicked(mx, my, btn, spawnArea);
            if (sp != null) {
                if (sp.isEmpty()) {
                    // заблокированная точка: выбор снят, как раньше, — и причина фразой, а не молча
                    selectSpawn("");
                    if (spAt != null) denySpawn(spAt);
                    spawnClicks.reset();
                } else {
                    selectSpawn(sp);
                    // двойной щелчок по точке — «возродиться» (как в Squad)
                    if (spawnClicks.click(sp, System.currentTimeMillis())) respawnByDoubleClick();
                }
                // выбрал точку — снова карта (как в Squad: точку видно на карте)
                compactLoadout = false;
                return true;
            }

            // ── СНАРЯЖЕНИЕ (альтернативы) и КУКЛА ──
            if (l.loadout().contains(mx, my)) {
                // клик по блоку слота с вариантами открывает окно плиток
                if (loadout.mouseClicked(mx, my, btn, l.loadout(), variantArea(l), selectedKit)
                        == LoadoutPanel.Click.CHANGED) sendKitSelection();
                return true;
            }
            if (btn == 0 && portrait.startDrag(l.portrait(), mx, my)) return true;

            // ── КАРТА ──
            if (l.map().contains(mx, my) && Minecraft.getInstance().level != null) return mapClicked(mx, my, btn);
        }
        return false;
    }

    private boolean mapClicked(double mx, double my, int btn) {
        int wx = toWorldX(mx), wz = toWorldZ(my);

        // Режим рисования пути: ЛКМ добавляет точку (как в M-меню)
        if (pathActive && btn == 0) {
            if (rightMapRenderer.previewStart != null && rightMapRenderer.previewEnd != null) {
                if (activeSquadKey >= 0) {
                    var sq = rightMapRenderer.pathGroupsSquad().get(activeSquadKey);
                    if (sq != null) sq.add(new PathPoint(wx, wz));
                } else if (activeGroups != null && !activeGroups.isEmpty()) {
                    activeGroups.get(activeGroups.size() - 1).add(new PathPoint(wx, wz));
                }
            }
            rightMapRenderer.previewStart = null;
            rightMapRenderer.previewEnd = null;
            pathActive = false;
            activeSquadId = -1;
            activeSquadKey = -1;
            return true;
        }

        if (btn == 1) {
            LocalPlayer p = Minecraft.getInstance().player;
            BiConsumer<String, String> pathCb = (cat, icon) -> {
                int wx2 = toWorldX(mx), wz2 = toWorldZ(my);
                if ("cmd_squads".equals(cat)) {
                    int squadId = Parse.intOr(icon, Integer.MIN_VALUE);
                    if (squadId != Integer.MIN_VALUE) startSquadPath(wx2, wz2, squadId);
                    mapCtx.close();
                } else if ("arrow".equals(icon) || "player_self".equals(icon)) {
                    if ("team".equals(cat)) startPath(wx2, wz2, rightMapRenderer.pathGroups());
                    else if ("enemy".equals(cat)) startPath(wx2, wz2, rightMapRenderer.pathGroupsRed());
                    else startPath(wx2, wz2, rightMapRenderer.pathGroupsYellow());
                    mapCtx.close();
                } else place(cat, icon, wx2, wz2);
            };
            if (p != null) {
                MapMarker hit = rightMapRenderer.hitMarker(
                        (int) mx, (int) my, rightMapRenderer.getCenterX(p), rightMapRenderer.getCenterZ(p));
                if (hit != null) {
                    Runnable del = () -> send(new PacketRemoveMarker(hit.id));
                    mapCtx.open((int) mx, (int) my, isPlayerCMD(p), pathCb, del);
                    return true;
                }
            }
            if (p != null && !SquadUIHelper.isSquadLeaderOrFTL(p)) {
                // рядовому — причина, а не тишина (правило проекта «отказ — всегда с причиной»)
                denyToast(
                        "pwp_ui_map.deny.marks_leader_only",
                        Component.translatable("pwp_ui_map.deny.marks_leader_only"));
                return true;
            }
            boolean cmd = p != null && isPlayerCMD(p);
            mapCtx.open((int) mx, (int) my, cmd, pathCb);
            return true;
        }
        if (btn == 0) {
            String sid = getSpawnAtMap(mx, my);
            if (sid != null) {
                selectSpawn(sid);
                if (spawnClicks.click(sid, System.currentTimeMillis())) respawnByDoubleClick();
                return true;
            }
            DeployData.SpawnPoint off = blockedSpawnAtMap(mx, my);
            if (off != null) {
                // заблокированная точка на карте: как в списке — выбор снят и причина фразой
                selectSpawn("");
                denySpawn(off);
                spawnClicks.reset();
                return true;
            }
            // клик в пустую карту снимает выбор точки (Squad, MD §4) — при отпускании и только если карту не тащили:
            // сдвиг карты мышью выбор не сбрасывает
            if (!selectedSpawn.isEmpty() && !onlySpawnAutoPicked()) {
                deselectPress = new double[] {mx, my};
            }
            spawnClicks.reset();
            rightMapRenderer.mouseClicked(mx, my, btn);
            return true;
        }
        return false;
    }

    /** Нажатие в пустую карту при выбранной точке (x, y); null — нет. Снимает выбор при отпускании без сдвига. */
    private double[] deselectPress;

    /** Сдвиг мыши (px), после которого нажатие — перетаскивание карты, а не клик. */
    private static final double CLICK_SLOP = 3.0;

    /** Двойной щелчок по точке спавна — как кнопка «Возродиться», только когда она сейчас доступна. */
    private final com.pwp.coreclient.ui.DoubleClick spawnClicks = new com.pwp.coreclient.ui.DoubleClick();

    private void respawnByDoubleClick() {
        var p = Minecraft.getInstance().player;
        boolean dead = p != null && (p.isDeadOrDying() || ClientData.DOWNED_PLAYERS.contains(p.getId()));
        // живой не деплоится по K (решение 15.11): двойной щелчок у живого — только выбор точки
        if (!dead || preview) return;
        updateDeployButton();
        if (selectSpawnBtn != null && selectSpawnBtn.isEnabled()) doDeploy();
    }

    /**
     * Одна точка (обычно мейн) выбрана сама ({@code updateDeployButton}) — клик в пустую карту её не снимает: иначе
     * следующий тик выберет её снова и выбор будет мигать.
     */
    private boolean onlySpawnAutoPicked() {
        return DeployData.spawns.size() == 1;
    }

    /** Заблокированная точка под курсором на карте деплоя (null — нет). */
    private DeployData.SpawnPoint blockedSpawnAtMap(double mx, double my) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !rightMapRenderer.isMouseOver(mx, my)) return null;
        var v = rightMapRenderer.view(mc.player);
        DeployData.SpawnPoint best = null;
        double bestD = WTheme.DEPLOY_SPAWN_HIT_R;
        for (var sp : DeployData.spawns) {
            if (!SpawnPanel.blocked(sp)) continue;
            double dx = mx - v.sx(sp.pos().getX() + 0.5),
                    dy = my - v.sy(sp.pos().getZ() + 0.5);
            double d = Math.sqrt(dx * dx + dy * dy);
            if (d < bestD) {
                bestD = d;
                best = sp;
            }
        }
        return best;
    }

    /** Точка под курсором на карте деплоя — любая, в т.ч. заблокированная (для подсказки); null — нет. */
    private DeployData.SpawnPoint anySpawnAtMap(double mx, double my) {
        String id = getSpawnAtMap(mx, my);
        return id != null ? SpawnPanel.byId(id) : blockedSpawnAtMap(mx, my);
    }

    /** Отказ на клик по заблокированной точке: «ФОБ 1: рядом враг…». */
    private void denySpawn(DeployData.SpawnPoint sp) {
        Component why = SpawnPanel.whyBlocked(sp);
        if (why == null) why = Component.translatable("gui.pwpwarfare.deploy.hint.spawn_blocked");
        denyToast("pwp_ui_game.spawn.denied", Component.translatable("pwp_ui_game.spawn.denied", sp.name(), why));
    }

    /**
     * Отказ на клик по недоступной роли: роль открыта для просмотра, причина — сразу (не только тултипом). В тосте —
     * только причина: тост держит две строки, а причина с подсказкой «что сделать» резалась «…» (живая игра 03.12:
     * «лидер отряда берёт роль лидера — возьмите…»); целиком с подсказкой — строка статуса внизу и подсказка роли.
     */
    private void denyRole(DeployData.KitRecord kit) {
        Component why = kit.reason() == null || kit.reason().isEmpty()
                ? Component.translatable("gui.pwpwarfare.deploy.hint.kit_unavailable")
                : Component.translatable(
                        "gui.pwpwarfare.deploy.hint.kit_reason",
                        com.pigeostudios.pwp.warfare.network.KitReasonText.of(kit.reason()));
        denyToast("pwp_ui_game.deploy.role_denied", why);
    }

    /** Клиентский отказ — один тост по ключу (повторный клик продлевает, а не копит). */
    private void denyToast(String key, Component text) {
        com.pwp.coreclient.ui.UIToast.show(
                key, text, com.pwp.coreclient.ui.UIToast.Kind.ERROR, com.pwp.coreclient.ui.UIToast.DEFAULT_MS);
    }

    /**
     * Выбор варианта — серверу сразу, но только для текущей роли ({@code RoleView.sendVariantNow}): у открытой для
     * просмотра роли выбор держит {@link DeployData} и уйдёт вместе с ролью (возрождение / «взять»), иначе выбор
     * варианта молча взял бы роль.
     */
    private void sendKitSelection() {
        if (!preview && com.pigeostudios.pwp.warfare.match.RoleView.sendVariantNow(viewingCurrentRole()))
            send(new PacketSelectKit(selectedKit, DeployData.getSlotSelections(selectedKit)));
    }

    /** Выбор точки (список или карта): общий для обоих, карта подтягивается к точке вне вида. */
    private void selectSpawn(String id) {
        selectedSpawn = id;
        rightMapRenderer.selectedSpawnId = id;
        LocalPlayer p = Minecraft.getInstance().player;
        DeployData.SpawnPoint sp = spawnById(id);
        if (p != null
                && sp != null
                && !rightMapRenderer.isVisible(p, sp.pos().getX(), sp.pos().getZ(), Spacing.XL)) {
            rightMapRenderer.centerOn(p, sp.pos().getX() + 0.5, sp.pos().getZ() + 0.5);
        }
    }

    @Override
    public boolean mouseDragged(double mx, double my, int btn, double dx, double dy) {
        if (deselectPress != null && Math.hypot(mx - deselectPress[0], my - deselectPress[1]) > CLICK_SLOP)
            deselectPress = null;
        // боец, которого несёт лидер, важнее портрета и карты
        if (activeTab == TAB_DEPLOY && btn == 0 && SquadList.drag(mx, my)) return true;
        if (activeTab == TAB_DEPLOY && portrait.drag(dx)) return true;
        if (activeTab == TAB_DEPLOY && !mapCtx.visible && !pathActive) {
            // перетаскивание продолжается и за краем карты (начато внутри — см. mapClicked)
            rightMapRenderer.mouseDragged(mx, my, btn, dx, dy);
        }
        return super.mouseDragged(mx, my, btn, dx, dy);
    }

    @Override
    public void mouseMoved(double mx, double my) {
        if (pathActive && rightMapRenderer.previewStart != null && rightMapRenderer.inMap(mx, my))
            rightMapRenderer.previewEnd = new PathPoint(toWorldX(mx), toWorldZ(my));
        super.mouseMoved(mx, my);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int btn) {
        selectSpawnBtn.mouseReleased(mx, my, btn);
        applyCmdBtn.mouseReleased(mx, my, btn);
        createSquadBtn.mouseReleased(mx, my, btn);
        quickJoinBtn.mouseReleased(mx, my, btn);
        readyYesBtn.mouseReleased(mx, my, btn);
        readyNoBtn.mouseReleased(mx, my, btn);
        switchTeamBtn.mouseReleased(mx, my, btn);
        inviteYesBtn.mouseReleased(mx, my, btn);
        inviteNoBtn.mouseReleased(mx, my, btn);
        portrait.stopDrag();
        // отпустили бойца: зона под курсором или (без сдвига) меню бойца
        if (btn == 0 && SquadList.release(mx, my, contextMenu)) {
            setDragging(false);
            return true;
        }
        if (btn == 0 && deselectPress != null) {
            deselectPress = null;
            selectSpawn("");
        }
        if (activeTab == TAB_DEPLOY) rightMapRenderer.mouseReleased(btn);
        return super.mouseReleased(mx, my, btn);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (activeTab == TAB_TEAMS) {
            roster.scroll(delta);
            return true;
        }
        if (activeTab == TAB_RULES) {
            rules.scroll(delta);
            return true;
        }
        Layout l = layout();
        if (squadArea(l).contains(mx, my) && l.squads().w() > 0) {
            squadScroll -= (int) Math.round(
                    delta * (com.pwp.coreclient.ui.layout.DeployLayout.squadRowH(height, font.lineHeight) + 1));
            squadScroll = Math.max(0, squadScroll);
            return true;
        }
        if (l.roles().contains(mx, my)) {
            roles.scroll(delta);
            return true;
        }
        if (l.spawns().contains(mx, my)) {
            spawns.scroll(delta);
            return true;
        }
        if (!mapCtx.visible && l.map().contains(mx, my)) {
            rightMapRenderer.mouseScrolled(mx, my, delta);
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mod) {
        // только Esc: прежнее «key == 50» (цифра 2, остаток старого кода) при наборе «2» в чате/имени отряда закрывало
        // окно вариантов и меню и сбрасывало рисуемый путь — в Squad такой клавиши нет
        if (key == 256) {
            if (loadout.windowOpen()) {
                loadout.closeWindow();
                return true;
            }
            if (mapCtx.visible) {
                mapCtx.close();
                return true;
            }
            if (contextMenu.isVisible()) {
                contextMenu.hide();
                return true;
            }
            if (pathActive) {
                if (activeSquadKey >= 0) {
                    rightMapRenderer.pathGroupsSquad().remove(activeSquadKey);
                } else if (activeGroups != null && !activeGroups.isEmpty()) {
                    activeGroups.get(activeGroups.size() - 1).clear();
                }
                rightMapRenderer.previewStart = null;
                rightMapRenderer.previewEnd = null;
                pathActive = false;
                activeSquadId = -1;
                activeSquadKey = -1;
                return true;
            }
            // Esc ВСЕГДА закрывает экран (после закрытия открытых меню) — раньше его глотало поле
            // ввода с фокусом (EditBox возвращает false на Esc → super.keyPressed не вызывался),
            // в т.ч. скрытое поле названия отряда после вступления в отряд.
            if (key == 256) {
                onClose();
                return true;
            }
        }
        if (key == 257 && mySquadId < 0 && createSquadBtn.isVisible() && squadInput.isFocused()) {
            createSquad();
            return true;
        }
        if (key == 257 && chatInput.isFocused()) {
            String msg = chatInput.getValue().trim();
            if (!msg.isEmpty()) {
                int mode = chatChannel.equals("TEAM") ? 1 : (chatChannel.equals("SQD") ? 2 : 0);
                send(new PacketSquadChat(msg, mode));
                chatInput.setValue("");
            }
            chatInput.setFocused(false);
            return true;
        }
        // фокус у скрытого поля — снять (иначе оно глотает клавиши, в т.ч. K)
        if (squadInput.isFocused() && !squadInput.isVisible()) squadInput.setFocused(false);
        if (chatInput.isFocused() && !chatInput.isVisible()) chatInput.setFocused(false);
        if (chatInput.isFocused()) return chatInput.keyPressed(key, scan, mod);
        if (squadInput.isFocused()) return squadInput.keyPressed(key, scan, mod);
        // повторное K (клавиша меню отряда) закрывает экран
        if (!preview && com.pigeostudios.pwp.warfare.client.ModKeyBindings.OPEN_SQUAD_MENU_KEY.matches(key, scan)) {
            ClientData.deployToggleClosedAt = System.currentTimeMillis();
            onClose();
            return true;
        }
        if ((key == 257 || key == 335) && pathActive) {
            confirmPath();
            return true;
        }
        return super.keyPressed(key, scan, mod);
    }

    private String getSpawnAtMap(double mx, double my) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !rightMapRenderer.isMouseOver(mx, my)) return null;
        double bpp = rightMapRenderer.getBlocksPerPixel();
        double cx = rightMapRenderer.getCenterX(mc.player);
        double cz = rightMapRenderer.getCenterZ(mc.player);
        int mcx = rightMapRenderer.mapX + rightMapRenderer.mapWidth / 2;
        int mcy = rightMapRenderer.mapY + rightMapRenderer.mapHeight / 2;

        String best = null;
        double bestD = WTheme.DEPLOY_SPAWN_HIT_R;
        for (var sp : DeployData.spawns) {
            double sx = mcx + (sp.pos().getX() - cx) / bpp;
            double sy = mcy + (sp.pos().getZ() - cz) / bpp;
            double d = Math.sqrt((mx - sx) * (mx - sx) + (my - sy) * (my - sy));
            boolean blocked = com.pigeostudios.pwp.warfare.client.gui.deploy.SpawnPanel.blocked(sp);
            if (d < bestD && !blocked) {
                bestD = d;
                best = sp.id();
            }
        }
        return best;
    }

    // ───── Рисование путей и маркеров (та же логика, что и в M-меню) ─────

    private void place(String cat, String icon, int wx, int wz) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        String cleanIcon = icon.endsWith("_m") ? icon.substring(0, icon.length() - 2) : icon;
        String type = "squad";
        if ("enemy".equals(cat)) type = "enemy";
        else if ("cmd_top".equals(cat)) type = icon.endsWith("_m") ? "team" : "squad";
        send(new PacketPlaceMarker(type, cat, cleanIcon, new BlockPos(wx, 64, wz)));
    }

    private void startPath(int wx, int wz, List<List<PathPoint>> groups) {
        List<PathPoint> sub = new ArrayList<>();
        sub.add(new PathPoint(wx, wz));
        groups.add(sub);
        activeGroups = groups;
        activeSquadId = -1;
        rightMapRenderer.previewStart = new PathPoint(wx, wz);
        rightMapRenderer.previewEnd = null;
        pathActive = true;
    }

    private void startSquadPath(int wx, int wz, int squadId) {
        List<PathPoint> sub = new ArrayList<>();
        sub.add(new PathPoint(wx, wz));
        int key = pathCounter++;
        rightMapRenderer.pathGroupsSquad().put(key, sub);
        PathCache.squadNumForPath.put(key, squadId);
        activeGroups = null;
        activeSquadId = squadId;
        activeSquadKey = key;
        rightMapRenderer.previewStart = new PathPoint(wx, wz);
        rightMapRenderer.previewEnd = null;
        pathActive = true;
    }

    private void confirmPath() {
        if (rightMapRenderer.previewStart != null && rightMapRenderer.previewEnd != null) {
            double dx = rightMapRenderer.previewEnd.x - rightMapRenderer.previewStart.x;
            double dz = rightMapRenderer.previewEnd.z - rightMapRenderer.previewStart.z;
            double segLen = Math.sqrt(dx * dx + dz * dz);
            if (segLen < SquadMapRenderer.PATH_MIN_LENGTH || segLen > SquadMapRenderer.PATH_MAX_LENGTH) {
                if (Minecraft.getInstance().player != null)
                    Minecraft.getInstance()
                            .player
                            .displayClientMessage(
                                    Component.translatable(
                                            "gui.pwpwarfare.deploy.map.path_length",
                                            (int) segLen,
                                            (int) SquadMapRenderer.PATH_MIN_LENGTH,
                                            (int) SquadMapRenderer.PATH_MAX_LENGTH),
                                    true);
                rightMapRenderer.previewStart = null;
                rightMapRenderer.previewEnd = null;
                pathActive = false;
                activeSquadId = -1;
                activeSquadKey = -1;
                return;
            }
            List<PathPoint> finalPoints;
            String pathType;
            int squadNum = -1;
            if (activeSquadKey >= 0) {
                var sq = rightMapRenderer.pathGroupsSquad().get(activeSquadKey);
                if (sq == null) {
                    rightMapRenderer.previewStart = null;
                    rightMapRenderer.previewEnd = null;
                    pathActive = false;
                    activeSquadId = -1;
                    activeSquadKey = -1;
                    return;
                }
                sq.add(new PathPoint(rightMapRenderer.previewEnd.x, rightMapRenderer.previewEnd.z));
                finalPoints = new ArrayList<>(sq);
                pathType = "cmd_squads";
                squadNum = activeSquadId;
            } else if (activeGroups != null && !activeGroups.isEmpty()) {
                var grp = activeGroups.get(activeGroups.size() - 1);
                grp.add(new PathPoint(rightMapRenderer.previewEnd.x, rightMapRenderer.previewEnd.z));
                finalPoints = new ArrayList<>(grp);
                if (activeGroups == rightMapRenderer.pathGroups()) pathType = "squad";
                else if (activeGroups == rightMapRenderer.pathGroupsRed()) pathType = "enemy";
                else pathType = "team";
            } else {
                rightMapRenderer.previewStart = null;
                rightMapRenderer.previewEnd = null;
                pathActive = false;
                activeSquadId = -1;
                activeSquadKey = -1;
                return;
            }
            long gameTime = Minecraft.getInstance().level != null
                    ? Minecraft.getInstance().level.getGameTime()
                    : 0;
            if (activeSquadKey >= 0) {
                PathCache.pathCreatedAt.put(activeSquadKey, gameTime);
            } else if (activeGroups != null && !activeGroups.isEmpty()) {
                int idx = activeGroups.size() - 1;
                PathCache.pathCreatedAt.put(System.identityHashCode(activeGroups.get(idx)), gameTime);
            }
            rightMapRenderer.startPathAnim();
            LocalPlayer p = Minecraft.getInstance().player;
            String team = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
            java.util.UUID pathId = java.util.UUID.randomUUID();
            send(new PacketPlacePath(pathId, team, pathType, squadNum, finalPoints));
        }
        rightMapRenderer.previewStart = null;
        rightMapRenderer.previewEnd = null;
        pathActive = false;
        activeSquadId = -1;
    }

    /**
     * Живой, в мейн-зоне (клиентское зеркало; сервер проверит СВОЙ мейн), в отряде, без снаряжения, роль выбрана —
     * кнопка деплоя становится «ВЗЯТЬ СНАРЯЖЕНИЕ». Это не деплой: SpawnRules не участвуют. Без снаряжения — по
     * инвентарю ({@code ClientStaging.isEquipped}), а не по выбранной роли: живой без кита в мейне всегда может его взять.
     */
    private boolean canTakeKit() {
        return guideStep() == com.pigeostudios.pwp.warfare.match.DeployGuide.Step.TAKE_KIT;
    }

    /**
     * Почему сменить команду нельзя (текст причины, кулдаун — с секундами) или null — то же правило, что на сервере
     * ({@link com.pigeostudios.pwp.warfare.match.TeamBalance#check}); счётчики ClientData — вместе с собой.
     */
    private Component switchLockReason() {
        String my = getPlayerTeam();
        boolean blue = my.toUpperCase().contains("BLUE");
        String target = blue ? "Red" : "Blue";
        int blueOthers = ClientData.BLUE_PLAYER_COUNT - (blue ? 1 : 0);
        int redOthers = ClientData.RED_PLAYER_COUNT - (blue ? 0 : 1);
        // кулдаун решает сервер; клиент знает остаток из его последнего ответа (отказ или смена в бою) — секунды тикают
        int cooldown = com.pigeostudios.pwp.warfare.client.ClientStaging.switchCooldownLeft();
        var v = com.pigeostudios.pwp.warfare.match.TeamBalance.check(
                blue ? "Blue" : "Red",
                target,
                ClientData.isGameStarted,
                Math.max(0, blueOthers),
                Math.max(0, redOthers),
                cooldown);
        if (v == com.pigeostudios.pwp.warfare.match.TeamBalance.Verdict.OK) return null;
        if (v == com.pigeostudios.pwp.warfare.match.TeamBalance.Verdict.COOLDOWN) {
            return Component.translatable("pwpwarfare.team.switch_cooldown", cooldown);
        }
        return Component.translatable("pwpwarfare.team.result." + v.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Смена команды из меню K: на другую команду (своя — сервер ничего не делает). */
    private void switchTeam() {
        String my = getPlayerTeam().toUpperCase();
        send(new com.pigeostudios.pwp.warfare.network.PacketTeamSelect(my.contains("BLUE") ? "RED" : "BLUE"));
    }

    private void doDeploy() {
        var self = Minecraft.getInstance().player;
        boolean alive = self != null && !self.isDeadOrDying() && !ClientData.DOWNED_PLAYERS.contains(self.getId());
        if (alive) {
            if (preview) return;
            var rb = roleButton(false);
            if (rb == com.pigeostudios.pwp.warfare.match.RoleView.Button.UNAVAILABLE) return;
            if (rb == com.pigeostudios.pwp.warfare.match.RoleView.Button.SWITCH) {
                // «Взять роль»: тот же пакет, что раньше уходил на клик по роли (в мейне сервер выдаёт кит сразу,
                // вне мейна — роль на следующее возрождение); права — KitAccess на сервере
                send(new PacketSelectKit(selectedKit, DeployData.getSlotSelections(selectedKit)));
                return;
            }
            switch (com.pigeostudios.pwp.warfare.match.DeployGuide.action(guideStep())) {
                case QUICK_JOIN -> send(new com.pigeostudios.pwp.warfare.staging.StagingPackets.QuickJoinSquad());
                case TAKE_KIT -> {
                    send(new PacketSelectKit(selectedKit, DeployData.getSlotSelections(selectedKit)));
                    send(new com.pigeostudios.pwp.warfare.staging.StagingPackets.TakeKit());
                }
                case CLOSE -> onClose();
                default -> {}
            }
            return;
        }
        if (selectedSpawn.isEmpty() || preview) return;
        if (roleButton(true) == com.pigeostudios.pwp.warfare.match.RoleView.Button.UNAVAILABLE) return;
        if (waveSecondsLeft() > 0) {
            waveQueued = !waveQueued; // повторное нажатие — снять очередь
            return;
        }
        send(new PacketSelectKit(selectedKit, DeployData.getSlotSelections(selectedKit)));
        send(new PacketRespawnRequest(selectedSpawn));
        Minecraft.getInstance().player.respawn();
        ClientData.deployRequested = true;
        ClientData.awaitingRespawn = true;
        ClientData.deployBlockedUntil = System.currentTimeMillis() + 5000;
        Minecraft.getInstance().setScreen(null);
    }

    @Override
    public void onClose() {
        // Закрыл сам игрок (Esc / K / «Закрыть»): запоздавший ответ на запрос китов не должен
        // открыть меню заново (ClientHooks.openPlayerKitMenu)
        if (!preview) ClientData.deployDismissedAt = System.currentTimeMillis();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

package com.pigeostudios.pwp.warfare.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeConfigSpec.BooleanValue;
import net.minecraftforge.common.ForgeConfigSpec.Builder;
import net.minecraftforge.common.ForgeConfigSpec.ConfigValue;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;
import net.minecraftforge.common.ForgeConfigSpec.IntValue;

// Конфигурация мода
// Содержит все настройки игрового процесса, баланса и клиента
public class WarfareConfig {
    public static final Builder BUILDER = new Builder();
    public static final Builder CLIENT_BUILDER = new Builder();
    public static ForgeConfigSpec SPEC;
    public static ForgeConfigSpec CLIENT_SPEC;
    /**
     * Устарело с этапа 3 HUD: компас масштабируется общей настройкой «Масштаб HUD» (hud.scale), это
     * значение больше не читается (ключ оставлен, чтобы не ломать client-конфиг).
     */
    public static final IntValue COMPASS_SCALE = CLIENT_BUILDER
            .comment("Scale of the HUD compass (1 = Small, 2 = Normal, 3 = Large)")
            .defineInRange("compassScale", 2, 1, 3);

    /**
     * Отделки стволов (кейсы, docs/SKINS_CASES_PLAN.md 2.2): узор поверх родной текстуры TaCZ на клиенте. Серая зона
     * лицензии ганпаков (CC BY-NC-ND) — выключить до приёма денег, если авторы не дали письменного «да».
     */
    public static final BooleanValue GUN_FINISHES = BUILDER.comment(
                    "Procedural gun finishes from cases (client-side recolor of TaCZ textures). Turn off before any",
                    "real-money sales unless the gunpack authors gave written permission.")
            .define("gunFinishes", true);

    /**
     * Как клиент кладёт узор отделки: {@code true} — запекает в текстуру ствола по текселям в системе модели
     * (docs/COSMETICS_DESIGN.md), {@code false} — прежний путь, цвет кубика целиком. Анимированные (★) всегда цветом
     * кубиков.
     */
    public static final BooleanValue GUN_FINISH_BAKE = BUILDER.comment(
                    "Bake gun finish patterns into the gun texture per texel in model space (sharper pattern, edge wear,",
                    "pattern seed). false = previous path: one colour per model cube.")
            .define("gunFinishBake", true);

    /** Паки (неймспейсы GunId), чьи авторы согласились на отделки; {@code *} — все. Убрал пак — его стволы снова родные. */
    public static final ConfigValue<java.util.List<? extends String>> GUN_FINISH_PACKS = BUILDER.comment(
                    "Gunpack namespaces (GunId prefix, e.g. tacz, cib, maxstuff, rfp) whose authors agreed to finishes.",
                    "\"*\" = all packs. Remove a pack here and its guns render original again.")
            .defineListAllowEmpty(
                    java.util.List.of("gunFinishPacks"), () -> java.util.List.of("*"), o -> o instanceof String);

    public static final BooleanValue LOW_TICKETS_SIREN =
            BUILDER.comment("Play siren at 50 tickets").define("lowTicketsSiren", true);
    public static final BooleanValue AGS_PROJECTILE_DESTRUCTION =
            BUILDER.comment("Grenade destruction").define("agsProjectileDestruction", true);
    public static final BooleanValue AMMO_STACK_DESTRUCTION =
            BUILDER.comment("Ammo explosion destruction").define("ammoStackDestruction", true);
    public static final DoubleValue DIGGING_SPEED_MULTIPLIER =
            BUILDER.comment("Digging speed multiplier").defineInRange("diggingSpeedMultiplier", 1.0, 0.1, 10.0);
    public static final BooleanValue PREVENT_BLOCK_BREAKING =
            BUILDER.comment("Prevent players from breaking blocks").define("preventBlockBreaking", true);
    public static final BooleanValue PREVENT_ALL_ITEM_DROPS = BUILDER.comment(
                    "Prevent item dropping in survival when game is started")
            .define("preventAllItemDrops", true);
    public static final IntValue HUB_RESUPPLY_COST =
            BUILDER.comment("Cost for kit resupply").defineInRange("hubResupplyCost", 10, 0, 1000);
    public static final BooleanValue ENABLE_KNOCKOUT =
            BUILDER.comment("Enable knockout mechanic").define("enableKnockout", true);
    public static final ConfigValue<String> REVIVE_ITEM = BUILDER.comment(
                    "Registry name of the item used to revive (e.g. 'pwp_medicine:medkit')")
            .define("reviveItem", "pwp_medicine:medkit");
    public static final IntValue LOBBY_PORT = BUILDER.comment(
                    "Port of the lobby server players are sent back to after a match (was hardcoded 25565)")
            .defineInRange("lobbyPort", 25565, 1, 65535);
    public static final IntValue REVIVE_TIME_SECONDS = BUILDER.comment(
                    "How long a medic holds right-click with the revive item to revive a downed teammate (seconds)")
            .defineInRange("reviveTimeSeconds", 5, 0, 30);
    public static final IntValue TEAMKILL_SPECTATOR_THRESHOLD = BUILDER.comment(
                    "Team kills after which the player is banned (community.teamkillBanMinutes) or, if that is 0, removed from the match")
            .defineInRange("teamkillSpectatorThreshold", 8, 1, 100);
    public static final IntValue REVIVE_COOLDOWN_SECONDS = BUILDER.comment(
                    "Time in seconds where dying again results in instant death")
            .defineInRange("reviveCooldownSeconds", 120, 0, 600);
    public static final BooleanValue HUB_SPAWN_COSTS_MATERIALS =
            BUILDER.comment("Does spawning at FOB cost materials?").define("hubSpawnCostsMaterials", true);
    public static final IntValue HUB_SPAWN_MATERIAL_COST =
            BUILDER.comment("Material cost to spawn at FOB").defineInRange("hubSpawnMaterialCost", 10, 0, 1000);
    public static final BooleanValue MAIN_SUPPLY_HEALING =
            BUILDER.comment("Give regeneration near Main Base?").define("mainSupplyHealing", true);
    public static final IntValue MAIN_SUPPLY_HEAL_RADIUS =
            BUILDER.comment("Radius for Main Base healing").defineInRange("mainSupplyHealRadius", 5, 1, 50);
    public static final BooleanValue ALLOW_BREAKING_DEFENSES = BUILDER.comment(
                    "Allow players to break walls and barbed wire even if PREVENT_BLOCK_BREAKING is true")
            .define("allowBreakingDefenses", true);
    public static final BooleanValue AUTO_GIVE_SL_RADIO =
            BUILDER.comment("Automatically give radio to new Squad Leaders").define("autoGiveSlRadio", false);
    public static final BooleanValue HUB_PLACEMENT_REQUIRES_CRATE = BUILDER.comment(
                    "Does placing a FOB radio require your logistics truck within 30 blocks? (like Squad)")
            .define("hubPlacementRequiresCrate", true);
    public static final IntValue MAX_DOWNED_TIME_SECONDS = BUILDER.comment(
                    "Max time in downed state before bleeding out (seconds)")
            .defineInRange("maxDownedTimeSeconds", 180, 5, 3600);
    public static final IntValue VOTE_AUTO_START_TIME = BUILDER.comment(
                    "Time in minutes until game starts automatically during voting")
            .defineInRange("voteAutoStartTime", 10, 1, 60);
    public static final IntValue VOTE_REQUIRED_PERCENTAGE = BUILDER.comment(
                    "Percentage of team members needed to be 'Ready'")
            .defineInRange("voteRequiredPercentage", 100, 1, 100);
    public static final BooleanValue PREVENT_VEHICLE_INVENTORY_ACCESS = BUILDER.comment(
                    "Completely block access to the vehicle inventory (from the outside via Shift+RMB and from the inside by pressing E)")
            .define("preventVehicleInventoryAccess", true);
    public static final BooleanValue REQUIRE_OFFICER_FOR_SL = BUILDER.comment(
                    "If the squad leader does not have the \"Officer\" kit, the squad will disband after 120 seconds.")
            .define("requireOfficerForSL", true);
    public static final BooleanValue PREVENT_ENEMY_VEHICLE_ENTRY = BUILDER.comment(
                    "Prevent players from entering vehicles claimed by the enemy team")
            .define("preventEnemyVehicleEntry", true);
    public static final BooleanValue REQUIRE_SPECIALIST_TO_DRIVE = BUILDER.comment(
                    "If true, only Pilots can fly and only Mechanics can drive heavy vehicles. Others are kicked from driver seat after 5 seconds.")
            .define("requireSpecialistToDrive", true);
    public static final BooleanValue REQUIRE_SL_PERMISSION_TO_DRIVE = BUILDER.comment(
                    "Require Squad Leader permission to drive fresh vehicles. Non-SL players with correct kit must request access.")
            .define("requireSlPermissionToDrive", true);
    public static final IntValue RESPAWN_COMMAND_COOLDOWN_SECONDS = BUILDER.comment(
                    "Cooldown for /pwp respawn command in seconds")
            .defineInRange("respawnCommandCooldown", 240, 0, 3600);
    public static final IntValue ART_STRIKE_RADIUS =
            BUILDER.comment("Artillery strike impact radius").defineInRange("artStrikeRadius", 20, 5, 100);
    public static final IntValue MIN_HUB_DISTANCE = BUILDER.defineInRange("minHubDistance", 150, 0, 10000);
    public static final IntValue MIN_RALLY_POINT_DISTANCE =
            BUILDER.defineInRange("minRallyPointDistance", 150, 0, 10000);
    public static final IntValue MAX_HUBS_PER_TEAM = BUILDER.defineInRange("maxHubsPerTeam", 8, 1, 100);
    public static final IntValue HUB_BLOCK_RADIUS = BUILDER.defineInRange("hubBlockRadius", 40, 5, 200);
    public static final IntValue RALLY_BLOCK_RADIUS = BUILDER.defineInRange("rallyBlockRadius", 40, 5, 200);
    public static final IntValue HUB_SOUND_RADIUS = BUILDER.defineInRange("hubSoundRadius", 15, 1, 128);
    public static final IntValue HUB_BUILD_RADIUS = BUILDER.defineInRange("hubBuildRadius", 50, 10, 200);
    public static final IntValue HUB_BLOCK_ENEMY_COUNT = BUILDER.defineInRange("hubBlockEnemyCount", 3, 1, 20);
    public static final IntValue RALLY_BLOCK_ENEMY_COUNT = BUILDER.defineInRange("rallyBlockEnemyCount", 1, 1, 20);
    public static final IntValue SUPPLY_TRUCK_CAPACITY = BUILDER.comment(
                    "Logistics truck capacity: construction + ammo points in one tank (spawns half/half), like Squad")
            .defineInRange("supplyTruckCapacity", 1000, 100, 10000);
    public static final IntValue SUPPLY_CRATE_MATERIALS =
            BUILDER.comment("Materials per dropped supply crate").defineInRange("supplyCrateMaterials", 50, 10, 1000);
    public static final ConfigValue<String> BLUE_TEAM_CUSTOM_NAME = BUILDER.define("blueTeamCustomName", "BLUEFOR");
    public static final ConfigValue<String> RED_TEAM_CUSTOM_NAME = BUILDER.define("redTeamCustomName", "REDFOR");

    // ===== Дроны (деплой каналом, uncomplicated-fpv) =====

    public static final IntValue DRONE_DEPLOY_TIME_TICKS =
            BUILDER.comment("Drone deployment channel time (ticks)").defineInRange("droneDeployTimeTicks", 80, 20, 400);
    public static final IntValue DRONE_DEPLOY_CD_TICKS = BUILDER.comment(
                    "Drone deployment cooldown (ticks). Counted from the START of the deployment,",
                    "so losing the drone never extends it - the class stays playable.")
            .defineInRange("droneDeployCooldownTicks", 900, 100, 7200);
    public static final IntValue DRONE_IDLE_DESPAWN_TICKS = BUILDER.comment(
                    "A drone that landed and has no active control link despawns after N ticks",
                    "(abandoned drones must not litter the map or hold the active limit)")
            .defineInRange("droneIdleDespawnTicks", 1200, 40, 2400);
    public static final IntValue DRONE_MAX_ACTIVE_PER_PLAYER =
            BUILDER.comment("Max active drones per player (total)").defineInRange("droneMaxActivePerPlayer", 2, 1, 8);
    public static final IntValue DRONE_MAX_ACTIVE_PER_TYPE = BUILDER.comment(
                    "Max active drones of the SAME type per player (e.g. 1 FPV + 1 Mavic)")
            .defineInRange("droneMaxActivePerType", 1, 1, 4);
    public static final IntValue DRONE_RELOAD_TIME_TICKS = BUILDER.comment(
                    "Mavic grenade reload channel time (ticks) via drone_ammo_pouch")
            .defineInRange("droneReloadTimeTicks", 40, 10, 200);

    // ===== РЭБ (uncomplicated-fpv reb / reb_mini через стройку) =====

    public static final IntValue REB_BUILD_TIME_TICKS = BUILDER.comment(
                    "REB construction progress (ticks of digging, ~25s at 1/s)")
            .defineInRange("rebBuildTimeTicks", 500, 100, 3600);
    public static final IntValue REB_MINI_BUILD_TIME_TICKS = BUILDER.comment(
                    "Mini REB construction progress (ticks of digging)")
            .defineInRange("rebMiniBuildTimeTicks", 250, 50, 3600);
    public static final IntValue REB_BUILD_COST =
            BUILDER.comment("Materials cost to build an REB").defineInRange("rebBuildCost", 150, 10, 1000);
    public static final IntValue REB_MINI_BUILD_COST =
            BUILDER.comment("Materials cost to build a mini REB").defineInRange("rebMiniBuildCost", 60, 10, 1000);
    public static final IntValue REB_MAX_PER_TEAM =
            BUILDER.comment("Max REB/mini-REB entities per team (anti-spam)").defineInRange("rebMaxPerTeam", 3, 1, 20);

    // ===== Ретранслятор связи дронов (uncomplicated-fpv drone_relay через стройку; один на ФОБ) =====
    public static final IntValue RELAY_BUILD_TIME_TICKS = BUILDER.comment(
                    "Drone relay construction progress (ticks of digging, ~20s at 1/s)")
            .defineInRange("relayBuildTimeTicks", 400, 50, 3600);
    public static final IntValue RELAY_BUILD_COST =
            BUILDER.comment("Materials cost to build a drone relay").defineInRange("relayBuildCost", 120, 10, 1000);
    public static final IntValue RELAY_MAX_PER_TEAM = BUILDER.comment(
                    "Max drone relays per team on the map (one per FOB as well)")
            .defineInRange("relayMaxPerTeam", 2, 1, 10);

    // ===== Установки Frontline Combat Pack через стройку (АГС-17, «Корнет», ДШК) =====

    public static final IntValue FCP_AGS_BUILD_COST = BUILDER.comment(
                    "Materials cost to build an FCP AGS-17 emplacement")
            .defineInRange("fcpAgsBuildCost", 150, 10, 1000);
    public static final IntValue FCP_ATGM_BUILD_COST = BUILDER.comment(
                    "Materials cost to build an FCP Kornet ATGM emplacement")
            .defineInRange("fcpAtgmBuildCost", 250, 10, 1000);
    public static final IntValue FCP_MG_BUILD_COST = BUILDER.comment("Materials cost to build an FCP DShK emplacement")
            .defineInRange("fcpMgBuildCost", 120, 10, 1000);

    // этап 2: значения, раньше зашитые в код
    public static final IntValue WAITING_PHASE_SECONDS = BUILDER.comment(
                    "Waiting-for-players phase before the match countdown, seconds (was hardcoded 300)")
            .defineInRange("waitingPhaseSeconds", 300, 0, 3600);
    // как PrepTimeSmallScale в Squad: малые режимы (SmallModeRules) ждут своё время, не дольше waitingPhaseSeconds
    public static final IntValue WAITING_PHASE_SECONDS_SMALL = BUILDER.comment(
                    "Waiting phase for small-scale modes (Skirmish, Bridgehead, Warmup), seconds; never longer than"
                            + " waitingPhaseSeconds")
            .defineInRange("waitingPhaseSecondsSmall", 90, 0, 3600);
    // этап 4 ROADMAP (25.11.2026): сторож матч-сервера — цикл лобби не встаёт из-за пустого/бесконечного матча
    public static final IntValue EMPTY_MATCH_SHUTDOWN_MINUTES = BUILDER.comment(
                    "Match server: shut down after everyone left for this many minutes (0 = never)")
            .defineInRange("emptyMatchShutdownMinutes", 3, 0, 120);
    public static final IntValue NO_SHOW_SHUTDOWN_MINUTES = BUILDER.comment(
                    "Match server: shut down if nobody joined within this many minutes after it got ready (0 = never)")
            .defineInRange("noShowShutdownMinutes", 15, 0, 240);
    public static final IntValue MATCH_MAX_MINUTES = BUILDER.comment(
                    "Battle time limit in minutes; on timeout the team with more tickets wins (0 = no limit)")
            .defineInRange("matchMaxMinutes", 120, 0, 600);
    public static final IntValue FOB_DISMANTLE_PENALTY = BUILDER.comment(
                    "Tickets lost when a team dismantles its own FOB radio (Squad: 0)")
            .defineInRange("fobDismantlePenalty", 0, 0, 1000);
    public static final IntValue FOB_DESTROY_PENALTY = BUILDER.comment(
                    "Tickets lost when a team's FOB radio burns out after the enemy took it to zero (Squad: 20)")
            .defineInRange("fobDestroyPenalty", 20, 0, 1000);
    /** Как в Squad: вражескую точку сбивают только от стольких своих на ней (нейтральную берёт и один). */
    public static final IntValue CAPTURE_MIN_ENEMY = BUILDER.comment(
                    "Players of a team needed on an enemy-held point to neutralize it, like in Squad (neutral: 1)")
            .defineInRange("captureMinEnemy", 3, 1, 20);

    public static final IntValue FOB_HEALTH = BUILDER.comment(
                    "FOB radio hit points against explosions without a caliber (FPV, C4, mortar); direct hits by caliber take a fixed share (StructureFire)")
            .defineInRange("fobHealth", 1000, 100, 100000);
    /** Новый ключ в минутах (29.11): прежний vehicleAbandonSeconds = 180 записан в конфигах серверов и не читается. */
    public static final IntValue VEHICLE_ABANDON_MINUTES = BUILDER.comment(
                    "Abandoned vehicle (no crew, no player of any team within vehicleAbandonRadius, outside mains) returns"
                            + " to its pad pool after this many minutes, like in Squad; 0 = off")
            .defineInRange("vehicleAbandonMinutes", 10, 0, 60);

    public static final IntValue VEHICLE_ABANDON_RADIUS = BUILDER.comment(
                    "Blocks: any player (friend or enemy) this close keeps the vehicle from being abandoned")
            .defineInRange("vehicleAbandonRadius", 100, 8, 1000);
    public static final BooleanValue BLOCK_START_ON_LAYOUT_ERRORS = BUILDER.comment(
                    "Block match start (all paths) while the map layout validator reports ERRORs;"
                            + " admins can still force-start from the admin panel or with /pwpwarfare gamestart true force")
            .define("blockStartOnLayoutErrors", true);

    static {
        BUILDER.push("Gameplay Settings");
        BUILDER.pop();
        BUILDER.push("Balance Settings");
        BUILDER.pop();
        BUILDER.push("Faction Settings");
        BUILDER.pop();
        CLIENT_BUILDER.push("Client Visuals");
        CLIENT_BUILDER.pop();
        SPEC = BUILDER.build();
        CLIENT_SPEC = CLIENT_BUILDER.build();
    }
}

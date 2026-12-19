package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.build.FobSupply;
import com.pigeostudios.pwp.warfare.build.RoleSource;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.network.KitReasonText;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.PlayerFeedback;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * Смена роли живым (как в Squad) — единственная точка: клиент присылает только имя кита, источник сервер ищет сам
 * рядом с игроком ({@link #REACH} блоков): своя мейн-зона (бесплатно), свой ФОБ или ящик боеприпасов (платят
 * боеприпасами: новая роль минус стоимость оставшегося снаряжения, дешевле — возврат), своя техника (бронетехника —
 * любая роль, прочая — только экипаж; бесплатно). Доступность роли — {@link KitAccess#unavailableReason}.
 */
public final class RoleChangeService {
    private RoleChangeService() {}

    /** Радиус поиска источника, блоков. */
    public static final double REACH = 8;

    private static final int MAX_KIT_NAME = 64;

    /** Смена роли рассылает синхронизацию всем — антиспам: пачка 3, дальше раз в секунду. */
    private static final PacketThrottle SPAM = new PacketThrottle(3, 1000);

    /** Запрос «сменить роль на kit». */
    public record Change(String kit) implements Net.C2S {
        public static void encode(Change m, FriendlyByteBuf b) {
            b.writeUtf(m.kit, MAX_KIT_NAME);
        }

        public static Change decode(FriendlyByteBuf b) {
            return new Change(b.readUtf(MAX_KIT_NAME));
        }

        @Override
        public String validate() {
            return Validate.label("kit", kit, MAX_KIT_NAME);
        }

        @Override
        public void handle(ServerPlayer sender) {
            change(sender, kit);
        }
    }

    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Change.class, Change::encode, Change::decode)
                .nextId();
    }

    /** Найденный источник: вид и пул (ФОБ, ящик, машина с запасом; иначе бесплатно). */
    private record Source(RoleSource.Kind kind, HubBlockEntity hub, SupplyCrateEntity crate, Entity vehicle) {
        Source(RoleSource.Kind kind) {
            this(kind, null, null, null);
        }

        boolean paid() {
            return hub != null || crate != null || (vehicle != null && VehicleActionService.hasPool(vehicle));
        }

        int available() {
            if (hub != null) return hub.getAmmo();
            if (crate != null) return crate.getMaterials();
            if (vehicle != null) return WarfareData.of(vehicle).getInt(WarfareKeys.VEHICLE_MATS);
            return Integer.MAX_VALUE;
        }

        void spend(int n) {
            if (n <= 0) return;
            if (hub != null) hub.consumeAmmo(n);
            if (crate != null) crate.setMaterials(Math.max(0, crate.getMaterials() - n));
            if (vehicle != null) setMats(Math.max(0, available() - n));
        }

        void refund(int n) {
            if (n <= 0) return;
            if (hub != null) hub.addAmmo(n);
            if (crate != null) crate.setMaterials(crate.getMaterials() + n);
            if (vehicle != null) {
                int max = WarfareData.of(vehicle).getInt(WarfareKeys.VEHICLE_MAX_MATS);
                setMats(Math.min(max, available() + n));
            }
        }

        private void setMats(int v) {
            WarfareData.of(vehicle).putInt(WarfareKeys.VEHICLE_MATS, v);
        }
    }

    static Source findSource(ServerPlayer p, WarfareWorldData data, String team) {
        // только свой мейн: во вражеском (до гибели от зоны) роль не меняют
        if (com.pigeostudios.pwp.warfare.staging.StagingService.inOwnMain(p, data)) {
            return new Source(RoleSource.Kind.MAIN);
        }
        ServerLevel level = p.serverLevel();
        String dim = level.dimension().location().toString();
        double r2 = REACH * REACH;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.constructed || !team.equalsIgnoreCase(h.team) || !dim.equals(h.dimension)) continue;
            if (h.pos.getCenter().distanceToSqr(p.position()) > r2) continue;
            if (level.getBlockEntity(h.pos) instanceof HubBlockEntity hub) {
                return new Source(RoleSource.Kind.FOB, hub, null, null);
            }
        }
        AABB box = p.getBoundingBox().inflate(REACH);
        for (SupplyCrateEntity c : level.getEntitiesOfClass(SupplyCrateEntity.class, box)) {
            if (c.isAmmoCrate() && team.equalsIgnoreCase(c.getTeamOwner())) {
                return new Source(RoleSource.Kind.AMMO_CRATE, null, c, null);
            }
        }
        Source best = null;
        for (var rec : data.vehicles.markedVehicles) {
            // мина в списке техники только ради значка — у неё роль не меняют
            if (rec.uuid == null || rec.isMine() || !team.equalsIgnoreCase(rec.team)) continue;
            Entity e = level.getEntity(rec.uuid);
            if (e == null || e.distanceToSqr(p) > r2) continue;
            RoleSource.Kind k = RoleSource.ofVehicle(rec.category);
            if (k == RoleSource.Kind.ARMOR) return new Source(k, null, null, e);
            best = new Source(k, null, null, e);
        }
        return best;
    }

    static void change(ServerPlayer p, String kitName) {
        if (!p.isAlive() || WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED) || p.isSpectator()) return;
        if (p.getTeam() == null) return;
        // пауза матча: замороженный игрок роль не меняет (как и всё прочее)
        if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(p)) {
            PlayerFeedback.deny(p, "pwpwarfare.pause.denied");
            return;
        }
        if (!SPAM.allow(p)) return;
        String team = p.getTeam().getName().toUpperCase();
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        Map<String, WarfareWorldData.KitInfo> kits = KitAccess.teamKits(p, data);
        WarfareWorldData.KitInfo kit = kits != null ? kits.get(kitName) : null;
        if (kit == null) return; // битый ввод
        String current = WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT);
        if (kitName.equals(current)) {
            PlayerFeedback.info(p, "pwpwarfare.msg.role.same");
            return;
        }
        Source src = findSource(p, data, team);
        if (src == null && !p.isCreative()) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.role.no_source");
            return;
        }
        RoleSource.Kind kind = src == null ? RoleSource.Kind.MAIN : src.kind();
        if (!RoleSource.allows(kind, kitName)) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.role.crew_only");
            return;
        }
        String reason = KitAccess.unavailableReason(p, data, kitName, kit);
        if (reason != null) {
            PlayerFeedback.deny(
                    p,
                    "pwpwarfare.message.kit_unavailable",
                    KitAccess.displayName(kitName),
                    KitReasonText.withHint(reason));
            return;
        }
        int value = 0;
        WarfareWorldData.KitInfo old = kits.get(current);
        if (old != null) {
            int[] mu = ResupplyHandler.missingUnits(p, old, false);
            value = FobSupply.kitValue(FobSupply.roleCost(current), mu[0], mu[1]);
        }
        boolean paid = src != null && src.paid();
        var rc = paid
                ? FobSupply.roleChange(FobSupply.roleCost(kitName), value, src.available(), p.isCreative())
                : new FobSupply.RoleChange(0, 0, null);
        if (rc.denyKey() != null) {
            PlayerFeedback.deny(p, rc.denyKey());
            return;
        }
        if (paid) {
            src.spend(rc.spend());
            src.refund(rc.refund());
        }
        ResupplyHandler.applyKitToPlayer(p, kit);
        WarfareData.of(p).remove(WarfareKeys.PENDING_KIT);
        PacketHandler.sendToAllClients(p.serverLevel(), data);
        if (rc.spend() > 0) {
            PlayerFeedback.info(p, "pwpwarfare.msg.role.changed_paid", KitAccess.displayName(kitName), rc.spend());
        } else if (rc.refund() > 0) {
            PlayerFeedback.info(p, "pwpwarfare.msg.role.changed_refund", KitAccess.displayName(kitName), rc.refund());
        } else {
            PlayerFeedback.info(p, "pwpwarfare.msg.role.changed", KitAccess.displayName(kitName));
        }
    }
}

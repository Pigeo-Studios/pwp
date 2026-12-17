package com.pwp.cosmetics.support;

import com.pwp.api.bot.Bots;
import com.pwp.api.cosmetics.Paintball;
import com.pwp.api.security.Supporters;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * Пейнтбол в лобби ({@code docs/SUPPORT.md}, правила — {@link Paintball}): «Ветеран» и выше (или «Всем всё») стреляет
 * маркером из хотбара лобби, любая ступень — хлопушкой; сервер ведёт шарик сам (взгляд игрока, тяжесть), ищет попадание в блок или игрока и рассылает его
 * ближним. Урона, отбрасывания и следов в мире нет — кляксы рисует клиент. На матче молчит.
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PaintballService {
    /** Шариков в полёте на весь сервер — больше не выпускаем. */
    private static final int MAX_SHOTS = 256;

    private record Shot(
            int id,
            ServerPlayer shooter,
            ServerLevel level,
            double[] pos,
            double[] vel,
            int color,
            byte kind,
            int[] age) {}

    private static final List<Shot> SHOTS = new ArrayList<>();
    /** Когда игроку можно стрелять снова (абсолютный тик сервера). */
    private static final Map<UUID, Long> NEXT = new ConcurrentHashMap<>();
    /** То же для хлопушки (своя перезарядка). */
    private static final Map<UUID, Long> NEXT_CONFETTI = new ConcurrentHashMap<>();
    /** Попаданий за заход в лобби — для плашки стрелку. */
    private static final Map<UUID, Integer> HITS = new ConcurrentHashMap<>();

    private static int nextId;

    private PaintballService() {}

    /**
     * Выстрел маркером ({@link Paintball#PAINT}) или хлопушкой ({@link Paintball#CONFETTI}) — ПКМ предметом лобби
     * ({@link com.pwp.lobby.gadget.LobbyGadgets}); зажатая ПКМ — очередь (игра повторяет нажатие раз в 4 тика).
     */
    public static void fire(ServerPlayer p, byte kind) {
        if (!SupportFxService.enabled() || Bots.isBot(p) || p.isSpectator() || !p.isAlive()) return;
        if (!Paintball.allowed(kind, Supporters.perkTier(p))) {
            PlayerFeedback.deny(p, "pwp_core.paintball.locked");
            return;
        }
        long now = GameClock.serverTicks(p.server);
        Map<UUID, Long> cd = kind == Paintball.CONFETTI ? NEXT_CONFETTI : NEXT;
        Long next = cd.get(p.getUUID());
        if (next != null && now < next) {
            if (kind == Paintball.CONFETTI)
                PlayerFeedback.deny(p, "pwp_core.paintball.confetti_wait", (next - now + 19) / 20);
            return; // лишние нажатия маркера — молча
        }
        cd.put(p.getUUID(), now + Paintball.cooldown(kind));
        if (SHOTS.size() >= MAX_SHOTS) return;
        Vec3 look = p.getViewVector(1F);
        Vec3 eye = p.getEyePosition();
        double[] pos = {eye.x + look.x * 0.4, eye.y - 0.12 + look.y * 0.4, eye.z + look.z * 0.4};
        double[] vel = {look.x * Paintball.SPEED, look.y * Paintball.SPEED, look.z * Paintball.SPEED};
        int color = Paintball.color(p.getUUID());
        Shot s = new Shot(++nextId, p, p.serverLevel(), pos, vel, color, kind, new int[1]);
        SHOTS.add(s);
        send(
                s.level,
                pos[0],
                pos[1],
                pos[2],
                new PaintballPackets.Shot(
                        s.id,
                        p.getId(),
                        pos[0],
                        pos[1],
                        pos[2],
                        (float) vel[0],
                        (float) vel[1],
                        (float) vel[2],
                        color,
                        kind));
        s.level.playSound(
                null,
                p.getX(),
                p.getEyeY(),
                p.getZ(),
                kind == Paintball.CONFETTI ? SoundEvents.FIREWORK_ROCKET_LAUNCH : SoundEvents.SNOWBALL_THROW,
                SoundSource.PLAYERS,
                0.45F,
                1.8F);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || SHOTS.isEmpty()) return;
        MinecraftServer server = e.getServer();
        Iterator<Shot> it = SHOTS.iterator();
        while (it.hasNext()) {
            Shot s = it.next();
            if (server.getLevel(s.level.dimension()) != s.level) {
                it.remove();
                continue;
            }
            if (++s.age[0] > Paintball.maxTicks(s.kind)) {
                it.remove();
                if (s.kind == Paintball.CONFETTI) { // хлопушка хлопает в воздухе
                    Vec3 at = new Vec3(s.pos[0], s.pos[1], s.pos[2]);
                    send(s.level, at.x, at.y, at.z, hit(s, -2, at, (byte) -1));
                    pop(s, at);
                }
                continue;
            }
            Vec3 from = new Vec3(s.pos[0], s.pos[1], s.pos[2]);
            Paintball.step(s.pos, s.vel);
            Vec3 to = new Vec3(s.pos[0], s.pos[1], s.pos[2]);
            BlockHitResult bh = s.level.clip(
                    new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, s.shooter));
            Vec3 end = bh.getType() == HitResult.Type.MISS ? to : bh.getLocation();
            EntityHitResult eh = ProjectileUtil.getEntityHitResult(
                    s.level,
                    s.shooter,
                    from,
                    end,
                    new AABB(from, end).inflate(1.0),
                    en -> en instanceof Player pl && pl != s.shooter && pl.isAlive() && !pl.isSpectator());
            if (eh != null && eh.getEntity() instanceof ServerPlayer target) {
                it.remove();
                hitPlayer(s, target, from, end);
            } else if (bh.getType() != HitResult.Type.MISS) {
                it.remove();
                Vec3 at = bh.getLocation();
                send(s.level, at.x, at.y, at.z, hit(s, -1, at, (byte)
                        bh.getDirection().get3DDataValue()));
                if (s.kind == Paintball.CONFETTI) pop(s, at);
                else
                    s.level.playSound(
                            null, at.x, at.y, at.z, SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.5F, 1.3F);
            }
        }
    }

    private static void hitPlayer(Shot s, ServerPlayer target, Vec3 from, Vec3 end) {
        Optional<Vec3> clip = target.getBoundingBox().inflate(0.3).clip(from, end);
        Vec3 at = clip.orElse(target.getBoundingBox().getCenter());
        send(s.level, at.x, at.y, at.z, hit(s, target.getId(), at, (byte) -1));
        ServerPlayer shooter = s.shooter;
        if (s.kind == Paintball.CONFETTI) {
            pop(s, at);
            if (!shooter.isRemoved())
                PlayerFeedback.info(
                        target,
                        "pwp_core.paintball.congrats",
                        shooter.getGameProfile().getName());
            return;
        }
        s.level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.6F, 1.1F);
        if (shooter.isRemoved()) return;
        int n = HITS.merge(shooter.getUUID(), 1, Integer::sum);
        shooter.playNotifySound(SoundEvents.ARROW_HIT_PLAYER, SoundSource.PLAYERS, 0.35F, 1.5F);
        PlayerFeedback.info(
                shooter, "pwp_core.paintball.hit", target.getGameProfile().getName(), n);
        PlayerFeedback.info(
                target, "pwp_core.paintball.got_hit", shooter.getGameProfile().getName());
    }

    private static PaintballPackets.Hit hit(Shot s, int target, Vec3 at, byte face) {
        double len = Math.sqrt(s.vel[0] * s.vel[0] + s.vel[1] * s.vel[1] + s.vel[2] * s.vel[2]);
        if (len < 1e-6) len = 1;
        return new PaintballPackets.Hit(
                s.id,
                target,
                at.x,
                at.y,
                at.z,
                face,
                (float) (s.vel[0] / len),
                (float) (s.vel[1] / len),
                (float) (s.vel[2] / len),
                s.color,
                s.kind);
    }

    /** Хлоп хлопушки: звук фейерверка (конфетти рассыпает клиент). */
    private static void pop(Shot s, Vec3 at) {
        s.level.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.PLAYERS, 0.7F, 1.4F);
    }

    private static void send(ServerLevel level, double x, double y, double z, Object msg) {
        com.pwp.coreclient.network.PacketHandler.INSTANCE.send(
                PacketDistributor.NEAR.with(
                        () -> new PacketDistributor.TargetPoint(x, y, z, Paintball.SEND_RANGE, level.dimension())),
                msg);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        NEXT.remove(e.getEntity().getUUID());
        NEXT_CONFETTI.remove(e.getEntity().getUUID());
        HITS.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        SHOTS.clear();
        NEXT.clear();
        NEXT_CONFETTI.clear();
        HITS.clear();
    }
}

package com.pigeostudios.pwp.warfare.bots;

import com.pigeostudios.pwp.warfare.events.DownedHandler;
import com.pigeostudios.pwp.warfare.match.CombatRules;
import com.pigeostudios.pwp.warfare.server.DragService;
import com.pigeostudios.pwp.warfare.util.Downed;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pwp.api.time.GameClock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Нок и подъём ботов для съёмки и проверок ({@code /pwpbot down|up|medic}). Нок — штатный
 * {@link DownedHandler#enterDownedState} (поза, таймер истечения, можно поднять бинтом или аптечкой). Подъём — бот той
 * же команды подходит к раненому и перевязывает его настоящим бинтом ({@code BandageItem}: тот же канал
 * {@link CombatRules#BANDAGE_REVIVE_TICKS}, проверки дистанции и видимости, анимация использования предмета у всех
 * клиентов); бинт кладётся во вторую руку на время подъёма, прежний предмет возвращается. Пока бот поднимает,
 * {@code BotBrain} его не водит и не даёт стрелять.
 */
public final class BotMedic {
    /** Где искать бота-медика для {@code up} (блоков); дальше — подъём сразу, без анимации. */
    private static final double REACH = 24;
    /** Самостоятельные медики ({@code medic on}) замечают раненых в таком радиусе. */
    private static final double AUTO_REACH = 16;
    /** С такого расстояния начинают перевязку (дальность бинта — 3 блока). */
    private static final double CLOSE = 1.6;
    /** Не дошёл за столько тиков (застрял) — встаёт рядом с раненым. */
    private static final int APPROACH_TICKS = 200;
    /** Подъём целиком не дольше (подход, перевязка, запас). */
    private static final int TIMEOUT = APPROACH_TICKS + CombatRules.BANDAGE_REVIVE_TICKS + 60;

    private static final ResourceLocation BANDAGE = new ResourceLocation("pwp_medicine", "bandage");

    private static boolean auto;
    /** Медик (uuid бота) → кого поднимает. В памяти: рестарт сервера = подъёмы сброшены. */
    private static final Map<UUID, Job> JOBS = new HashMap<>();

    private BotMedic() {}

    private static final class Job {
        final UUID target;
        final long start;
        boolean bandaging;
        /** Что было во второй руке до бинта; null — рука не тронута. */
        ItemStack offhand;

        Job(UUID target, long start) {
            this.target = target;
            this.start = start;
        }
    }

    /** Уложить в нок бота по имени или всех ({@code all}); null — готово, иначе ключ ошибки. */
    public static String down(MinecraftServer server, String who) {
        forgetGone(server);
        int n = 0;
        for (ServerPlayer bot : BotService.bots(server)) {
            if (!who.equalsIgnoreCase("all") && !bot.getScoreboardName().equalsIgnoreCase(who)) continue;
            if (!bot.isAlive() || bot.isSpectator() || Downed.is(bot)) continue;
            DownedHandler.enterDownedState(bot);
            n++;
        }
        return n == 0 ? BotService.ERR_NONE : null;
    }

    /** Поднять раненого по имени: ближайший бот его команды перевязывает бинтом, а если такого рядом нет — сразу. */
    public static String up(MinecraftServer server, String who) {
        forgetGone(server);
        ServerPlayer target = server.getPlayerList().getPlayerByName(who);
        if (target == null || !target.isAlive() || !Downed.is(target)) return BotService.ERR_NONE;
        if (treated(target.getUUID())) return null;
        ServerPlayer medic = nearestMedic(server, target, REACH);
        if (medic == null) DownedHandler.revivePlayer(target);
        else JOBS.put(medic.getUUID(), new Job(target.getUUID(), GameClock.serverTicks(server)));
        return null;
    }

    /** Боты сами поднимают раненых союзников рядом. */
    public static void setAuto(boolean on) {
        auto = on;
    }

    public static boolean auto() {
        return auto;
    }

    /** Ход бота-медика (из {@code BotBrain.tick}); true — бот занят подъёмом, остальное в этом тике не делать. */
    static boolean tick(ServerPlayer bot) {
        Job job = JOBS.get(bot.getUUID());
        if (job == null && auto && (GameClock.serverTicks(bot.server) + bot.getId()) % 20 == 0) {
            job = scan(bot);
        }
        if (job == null) return false;
        ServerPlayer target = bot.server.getPlayerList().getPlayer(job.target);
        long age = GameClock.serverTicks(bot.server) - job.start;
        boolean lost = target == null
                || target.level() != bot.level()
                || !target.isAlive()
                || !Downed.is(target)
                || DragService.isDragged(target);
        if (!bot.isAlive() || Downed.is(bot) || bot.isPassenger() || lost || age > TIMEOUT) {
            finish(bot, job);
            return false;
        }
        bot.zza = 0;
        bot.xxa = 0;
        bot.setSprinting(false);
        Vec3 at = target.getBoundingBox().getCenter();
        if (job.bandaging) {
            face(bot, at);
            // перевязка кончилась: поднял (BandageItem.finishUsingItem) или канал сорвался
            if (!bot.isUsingItem()) {
                finish(bot, job);
                return false;
            }
            return true;
        }
        double distance = Math.sqrt(bot.distanceToSqr(target.getX(), bot.getY(), target.getZ()));
        if (distance > CLOSE) {
            if (age > APPROACH_TICKS) {
                // не дошёл — встать рядом (съёмка важнее честной ходьбы)
                Vec3 off = new Vec3(bot.getX() - target.getX(), 0, bot.getZ() - target.getZ());
                off = off.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : off.normalize();
                bot.teleportTo(target.getX() + off.x * 1.2, target.getY(), target.getZ() + off.z * 1.2);
            } else {
                face(bot, at);
                bot.zza = 1;
                bot.setJumping(bot.horizontalCollision || bot.isInWater());
                return true;
            }
        }
        bot.setJumping(false);
        face(bot, at);
        bandage(bot, target, job);
        return true;
    }

    /** Бинт во вторую руку и использование, как ПКМ игрока по раненому. */
    private static void bandage(ServerPlayer bot, ServerPlayer target, Job job) {
        Item item = ForgeRegistries.ITEMS.getValue(BANDAGE);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            // мода медицины нет — поднять сразу
            DownedHandler.revivePlayer(target);
            finish(bot, job);
            return;
        }
        job.offhand = bot.getItemInHand(InteractionHand.OFF_HAND).copy();
        ItemStack stack = new ItemStack(item);
        bot.setItemInHand(InteractionHand.OFF_HAND, stack);
        stack.use(bot.level(), bot, InteractionHand.OFF_HAND);
        if (bot.isUsingItem()) {
            job.bandaging = true;
        } else {
            // бинт не взял раненого (не на прицеле) — поднять сразу, чтобы дубль не встал
            DownedHandler.revivePlayer(target);
            finish(bot, job);
        }
    }

    private static void finish(ServerPlayer bot, Job job) {
        JOBS.remove(bot.getUUID());
        if (bot.isUsingItem()) bot.stopUsingItem();
        if (job.offhand != null) bot.setItemInHand(InteractionHand.OFF_HAND, job.offhand);
    }

    /** Самостоятельный медик: ближайший раненый союзник рядом, которого ещё никто не поднимает. */
    private static Job scan(ServerPlayer bot) {
        if (!bot.isAlive() || bot.isSpectator() || bot.isPassenger() || Downed.is(bot)) return null;
        if (DragService.isDragging(bot)) return null;
        String team = Teams.of(bot);
        if (team.isEmpty()) return null;
        ServerPlayer best = null;
        double bestSq = AUTO_REACH * AUTO_REACH;
        for (ServerPlayer p : bot.serverLevel().players()) {
            if (p == bot || !p.isAlive() || !Downed.is(p) || DragService.isDragged(p)) continue;
            if (!Teams.of(p).equals(team) || treated(p.getUUID())) continue;
            double d = bot.distanceToSqr(p);
            if (d < bestSq) {
                bestSq = d;
                best = p;
            }
        }
        if (best == null) return null;
        Job job = new Job(best.getUUID(), GameClock.serverTicks(bot.server));
        JOBS.put(bot.getUUID(), job);
        return job;
    }

    private static ServerPlayer nearestMedic(MinecraftServer server, ServerPlayer target, double reach) {
        String team = Teams.of(target);
        if (team.isEmpty()) return null;
        ServerPlayer best = null;
        double bestSq = reach * reach;
        for (ServerPlayer bot : BotService.bots(server)) {
            if (bot == target || bot.level() != target.level() || !bot.isAlive() || bot.isSpectator()) continue;
            if (bot.isPassenger() || Downed.is(bot) || DragService.isDragging(bot)) continue;
            if (!Teams.of(bot).equals(team) || JOBS.containsKey(bot.getUUID())) continue;
            double d = bot.distanceToSqr(target);
            if (d < bestSq) {
                bestSq = d;
                best = bot;
            }
        }
        return best;
    }

    private static boolean treated(UUID target) {
        for (Job j : JOBS.values()) if (j.target.equals(target)) return true;
        return false;
    }

    /** Медики, которых уже нет на сервере (убраны, вышли). */
    private static void forgetGone(MinecraftServer server) {
        JOBS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static void face(ServerPlayer bot, Vec3 at) {
        Vec3 d = at.subtract(bot.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90F;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        bot.setYRot(yaw);
        bot.setXRot(pitch);
        bot.setYHeadRot(yaw);
        bot.yBodyRot = yaw;
    }
}

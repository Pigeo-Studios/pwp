package com.pigeostudios.pwp.warfare.bots;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Боты под управлением «Режиссёра»: такой бот не меняет снаряжение сам, не уходит по задаче команды и не вертит
 * головой в машине (башня может идти за взглядом наводчика) — стоит, где поставили, или идёт к точке сцены.
 * Отпускает «Конец съёмки».
 */
public final class BotDirection {
    private BotDirection() {}

    public static void direct(ServerPlayer bot) {
        BotBrain brain = BotService.BRAINS.get(bot.getUUID());
        if (brain != null) brain.directed = true;
    }

    /** Бот снимается у «Режиссёра» (правила ожидания боя, вроде удержания в мейне, его не трогают). */
    public static boolean isDirected(ServerPlayer player) {
        BotBrain brain = BotService.BRAINS.get(player.getUUID());
        return brain != null && brain.directed;
    }

    /** Куда идти на «Мотор!»; null — стоять. */
    public static void goal(ServerPlayer bot, Vec3 goal) {
        BotBrain brain = BotService.BRAINS.get(bot.getUUID());
        if (brain == null) return;
        brain.directed = true;
        brain.directGoal = goal;
        brain.forgetPlace();
    }

    public static void clearGoals() {
        for (BotBrain brain : BotService.BRAINS.values()) brain.directGoal = null;
    }

    public static void releaseAll() {
        for (BotBrain brain : BotService.BRAINS.values()) {
            brain.directed = false;
            brain.directGoal = null;
            brain.forgetPlace();
        }
    }

    /** Огонь всех ботов; возвращает прежний (вернуть после дубля). */
    public static BotFire setFire(BotFire fire) {
        BotFire before = BotService.settings().fire();
        BotService.apply(BotService.settings().withFire(fire));
        return before;
    }
}

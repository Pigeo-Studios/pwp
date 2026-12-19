package com.pigeostudios.pwp.warfare.server;

import net.minecraft.world.entity.Entity;
import ru.lavafrai.uncomplicatedfpv.entity.DroneRelayEntity;

/**
 * Ретранслятор связи дронов из мода uncomplicated-fpv: стройка PWP ставит ему команду. Отдельный класс — классы мода
 * грузятся, только когда сущность ретранслятора есть (её тип найден в реестре).
 */
public final class DroneRelayBridge {
    private DroneRelayBridge() {}

    /** Команда ретранслятора — имя команды табло, как у игроков ({@code player.getTeam().getName()}). */
    public static void claim(Entity entity, String team) {
        if (entity instanceof DroneRelayEntity relay) relay.setTeamName(team);
    }
}

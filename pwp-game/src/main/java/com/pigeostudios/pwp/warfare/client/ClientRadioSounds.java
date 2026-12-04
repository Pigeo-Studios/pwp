package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.hud.WorldMarks;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;

/**
 * Звуки связи: щелчок рации в начале и конце чужой передачи (отряд и командный канал), свой — по тангенте
 * ({@link RadioPtt}), и сигнал, когда в отряде появилась новая метка или приказ. Всё решается на клиенте по уже
 * присланным данным — новых пакетов нет. Тик — из {@code ClientEvents.onClientTick}.
 */
public final class ClientRadioSounds {
    private ClientRadioSounds() {}

    /** Голос идёт кадрами по 20 мс: тишина дольше — передача окончена. */
    private static final long SILENCE_MS = 500L;

    private static final Set<String> TALKING = new HashSet<>();
    private static final Set<String> MARKS = new HashSet<>();
    private static int markSquad = -1;

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            TALKING.clear();
            MARKS.clear();
            markSquad = -1;
            return;
        }
        radio(mc);
        marks(mc);
    }

    /** Своя тангента: нажал / отпустил. */
    public static void ownTransmission(boolean started) {
        play((started ? ModSounds.RADIO_CLICK_ON : ModSounds.RADIO_CLICK_OFF).get(), 0.45F);
    }

    private static void radio(Minecraft mc) {
        long now = System.currentTimeMillis();
        String me = mc.player.getScoreboardName();
        Set<String> active = new HashSet<>();
        collect(active, ClientData.RADIO_SPEAKERS, me, now);
        collect(active, ClientData.SQUAD_SPEAKERS, me, now);
        // несколько говорящих разом — один щелчок на тик
        if (!TALKING.containsAll(active)) play(ModSounds.RADIO_CLICK_ON.get(), 0.35F);
        else if (!active.containsAll(TALKING)) play(ModSounds.RADIO_CLICK_OFF.get(), 0.3F);
        TALKING.clear();
        TALKING.addAll(active);
    }

    private static void collect(Set<String> into, Map<String, Long> speakers, String me, long now) {
        for (Map.Entry<String, Long> e : speakers.entrySet()) {
            if (now - e.getValue() <= SILENCE_MS && !e.getKey().equals(me)) into.add(e.getKey());
        }
    }

    private static void marks(Minecraft mc) {
        String me = mc.player.getScoreboardName();
        WarfareWorldData.Squad s = ClientData.mySquad(me);
        if (s == null) {
            MARKS.clear();
            markSquad = -1;
            return;
        }
        long now = mc.level.getGameTime();
        boolean sl = me.equals(s.leader);
        boolean bravo = WorldMarks.seesFireteamMark(sl, s.bravoMembers.contains(me) || me.equals(s.bravoLeader));
        boolean charlie = WorldMarks.seesFireteamMark(sl, s.charlieMembers.contains(me) || me.equals(s.charlieLeader));
        Set<String> current = new HashSet<>();
        order(current, "o", s.marker, now);
        ping(current, "p", s.pingPos, s.pingExpiry, now);
        if (bravo) {
            order(current, "bo", s.bravoMarker, now);
            ping(current, "bp", s.bravoPingPos, s.bravoPingExpiry, now);
        }
        if (charlie) {
            order(current, "co", s.charlieMarker, now);
            ping(current, "cp", s.charliePingPos, s.charliePingExpiry, now);
        }
        // сменился отряд — его старые метки не новость
        if (s.id == markSquad && !MARKS.containsAll(current)) play(ModSounds.SQUAD_MARK.get(), 0.6F);
        markSquad = s.id;
        MARKS.clear();
        MARKS.addAll(current);
    }

    private static void order(Set<String> into, String slot, WarfareWorldData.SquadMarker m, long now) {
        if (m != null && now < m.expiryTick) into.add(slot + ':' + m.x + ',' + m.z + ',' + m.type);
    }

    private static void ping(Set<String> into, String slot, Object pos, long expiry, long now) {
        if (pos != null && now < expiry) into.add(slot + ':' + pos);
    }

    private static void play(SoundEvent sound, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1F, volume));
    }
}

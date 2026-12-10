package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper;
import com.pigeostudios.pwp.warfare.match.DirectRadio;
import com.pigeostudios.pwp.warfare.network.DirectVoicePacket;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketVoiceChannelState;
import com.pigeostudios.pwp.warfare.network.PacketVoiceChannelState.Channel;
import net.minecraft.client.Minecraft;

/**
 * Рация на одной клавише: B — отряд, G — командиры, нампад — прямая связь командира отряда ({@link DirectRadio}). Пока клавиша зажата, канал уходит на сервер,
 * а микрофон SVC считается открытым ({@code SvcRadioPttMixin}) — клавишу SVC жать не нужно.
 *
 * <p>Опрос {@link net.minecraft.client.KeyMapping#isDown()} раз в тик, а не события клавиш: автоповтор
 * зажатой клавиши (GLFW action 2) раньше читался как «отпустил» и обрывал рацию через полсекунды;
 * кнопки мыши (боковые — частый выбор для рации) событием клавиатуры не ловились.
 */
public final class RadioPtt {
    /** Микрофон открыт рацией. Читает поток микрофона SVC. */
    public static volatile boolean active;

    private RadioPtt() {}

    /** Адресат прямой рации, уже отправленный серверу ({@code DirectRadio.OFF} — выключена). */
    private static int directSent = DirectRadio.OFF;

    /** Адресат по зажатой клавише нампада: id отряда, командир или «выключено». Только командиру отряда. */
    private static int directWanted(Minecraft mc) {
        if (mc.player == null || mc.screen != null) return DirectRadio.OFF;
        int key = -1;
        for (int i = 0; i < ModKeyBindings.DIRECT_PTT_KEYS.length; i++) {
            if (ModKeyBindings.DIRECT_PTT_KEYS[i].isDown()) {
                key = i;
                break;
            }
        }
        if (key < 0) return DirectRadio.OFF;
        var mine = SquadUIHelper.mySquad();
        if (mine == null || !mc.player.getScoreboardName().equals(mine.leader)) return DirectRadio.OFF;
        if (key == 0) return DirectRadio.COMMANDER;
        for (var s : ClientData.clientSquads) {
            if (s == mine || s.team == null || !s.team.equalsIgnoreCase(mine.team)) continue;
            if (SquadUIHelper.displayNumber(s) == key) return s.id;
        }
        return DirectRadio.OFF;
    }

    /** Раз в клиентский тик. */
    public static void tick(Minecraft mc) {
        Channel want = Channel.LOCAL;
        if (mc.player != null && mc.screen == null) {
            // G важнее B: лидер, зажавший обе, говорит командирам
            if (ModKeyBindings.COMMAND_PTT_KEY.isDown()) want = Channel.COMMAND;
            else if (ModKeyBindings.SQUAD_PTT_KEY.isDown()) want = Channel.SQUAD;
        }
        int direct = directWanted(mc);
        if (direct != directSent) {
            boolean was = directSent != DirectRadio.OFF;
            directSent = direct;
            if (mc.player != null && mc.getConnection() != null) {
                PacketHandler.INSTANCE.sendToServer(new DirectVoicePacket(direct));
                // щелчок рации — только если обычный канал сейчас не держит эфир сам
                if (want == Channel.LOCAL && was != (direct != DirectRadio.OFF)) {
                    ClientRadioSounds.ownTransmission(direct != DirectRadio.OFF);
                }
            }
        }
        active = want != Channel.LOCAL || direct != DirectRadio.OFF;
        if (want == ClientData.currentVoiceChannel) return;
        if (mc.player != null) {
            boolean wasRadio = ClientData.currentVoiceChannel != Channel.LOCAL;
            boolean nowRadio = want != Channel.LOCAL;
            if (wasRadio != nowRadio && direct == DirectRadio.OFF) ClientRadioSounds.ownTransmission(nowRadio);
        }
        ClientData.currentVoiceChannel = want;
        if (mc.player != null && mc.getConnection() != null) {
            PacketHandler.INSTANCE.sendToServer(new PacketVoiceChannelState(want));
        }
    }
}

package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketVoiceChannelState;
import com.pigeostudios.pwp.warfare.network.PacketVoiceChannelState.Channel;
import net.minecraft.client.Minecraft;

/**
 * Рация на одной клавише: B — отряд, G — командиры. Пока клавиша зажата, канал уходит на сервер,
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

    /** Раз в клиентский тик. */
    public static void tick(Minecraft mc) {
        Channel want = Channel.LOCAL;
        if (mc.player != null && mc.screen == null) {
            // G важнее B: лидер, зажавший обе, говорит командирам
            if (ModKeyBindings.COMMAND_PTT_KEY.isDown()) want = Channel.COMMAND;
            else if (ModKeyBindings.SQUAD_PTT_KEY.isDown()) want = Channel.SQUAD;
        }
        active = want != Channel.LOCAL;
        if (want == ClientData.currentVoiceChannel) return;
        if (mc.player != null) {
            boolean wasRadio = ClientData.currentVoiceChannel != Channel.LOCAL;
            if (wasRadio != active) ClientRadioSounds.ownTransmission(active);
        }
        ClientData.currentVoiceChannel = want;
        if (mc.player != null && mc.getConnection() != null) {
            PacketHandler.INSTANCE.sendToServer(new PacketVoiceChannelState(want));
        }
    }
}

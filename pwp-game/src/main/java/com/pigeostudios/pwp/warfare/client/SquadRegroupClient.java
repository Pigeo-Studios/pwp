package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.stats.SquadRegroup;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.PartyData;
import com.pwp.coreclient.social.ClientParty;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * «Позвать отряд в пати» с экрана итогов ({@code VictoryScreen}): намерение живёт на клиенте до лобби, там уходят
 * обычные приглашения пати ({@link PartyData.Invite} — тот же пакет, что из экрана «Пати»). Кого можно позвать,
 * решает сервер лобби и core по правилам пати; получатель видит обычное приглашение. Очередь и сроки —
 * {@link SquadRegroup} (pwp-logic).
 *
 * <p>Лобби узнаём по состоянию пати: лобби шлёт его само при входе ({@code PartyService.onJoin}), на матче приходит
 * {@code lobby:false}. Учитываем только состояние, пришедшее после нажатия.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class SquadRegroupClient {
    private static SquadRegroup.Plan plan;
    /** Версия состояния пати на момент нажатия: прежний снимок лобби (до матча) не считается входом в лобби. */
    private static int armedVersion;

    private SquadRegroupClient() {}

    /** Нажата кнопка: запомнить, кого звать (только поток рендера). Пустой список — ничего. */
    public static void arm(List<String> names) {
        if (names == null || names.isEmpty()) return;
        plan = new SquadRegroup.Plan(names, Util.getMillis());
        armedVersion = ClientParty.version();
    }

    /** Намерение уже есть (кнопка показывает «позовём в лобби»). */
    public static boolean armed() {
        return plan != null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || plan == null) return;
        long now = Util.getMillis();
        if (plan.expired(now)) {
            plan = null;
            return;
        }
        ClientParty.State s = ClientParty.state();
        if (!plan.started() && s.lobby() && ClientParty.version() != armedVersion) {
            List<String> inParty = new ArrayList<>();
            for (ClientParty.Member m : s.members()) inParty.add(m.name());
            plan.onLobby(now, !s.inParty() || s.leader(), inParty);
        }
        if (Minecraft.getInstance().getConnection() == null) return;
        String name = plan.next(now);
        if (name != null) PacketHandler.INSTANCE.sendToServer(new PartyData.Invite(name));
        if (plan.started() && plan.done()) plan = null;
    }
}

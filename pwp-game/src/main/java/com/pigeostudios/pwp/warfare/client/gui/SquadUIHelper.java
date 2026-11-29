package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

public class SquadUIHelper {

    private SquadUIHelper() {}

    public static boolean isApplyCmdVisible() {
        String myName = Minecraft.getInstance().player.getScoreboardName();
        boolean isBlue = getPlayerTeam().toUpperCase().contains("BLUE");
        int teamCMDId = isBlue ? ClientData.blueCMDId : ClientData.redCMDId;
        boolean voteActive = isBlue ? ClientData.blueCmdVoteActive : ClientData.redCmdVoteActive;
        if (teamCMDId != -1 || voteActive) return false;
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s.leader.equals(myName)) return true;
        }
        return false;
    }

    public static boolean isPlayerInSquad() {
        String myName = Minecraft.getInstance().player.getScoreboardName();
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s.members.contains(myName)) return true;
        }
        return false;
    }

    public static boolean isSquadLeaderOrFTL(Player player) {
        String pName = player.getScoreboardName();
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s.leader.equals(pName) || s.bravoLeader.equals(pName) || s.charlieLeader.equals(pName)) return true;
        }
        return false;
    }

    public static String getPlayerTeam() {
        Player p = Minecraft.getInstance().player;
        return p != null && p.getTeam() != null ? p.getTeam().getName() : "NEUTRAL";
    }

    public static List<WarfareWorldData.Squad> getSortedSquads() {
        String myTeam = getPlayerTeam().toUpperCase();
        String myDim = Minecraft.getInstance().level.dimension().location().toString();
        boolean isBlue = myTeam.contains("BLUE");
        int teamCMDId = isBlue ? ClientData.blueCMDId : ClientData.redCMDId;
        return ClientData.clientSquads.stream()
                .filter(s -> s.team.equalsIgnoreCase(myTeam))
                .filter(s -> s.dimension != null && s.dimension.equals(myDim))
                .sorted((a, b) -> {
                    if (a.id == teamCMDId) return -1;
                    if (b.id == teamCMDId) return 1;
                    return Integer.compare(a.id, b.id);
                })
                .collect(Collectors.toList());
    }

    /**
     * Номер отряда, как его видят игроки (список отрядов, метки лидеров): порядок внутри команды, отряд командира — 1.
     * Внутренний id не показывать — он сквозной по командам и после распада отрядов «скачет».
     */
    public static int displayNumber(WarfareWorldData.Squad squad) {
        if (squad == null) return 0;
        int cmd = "BLUE".equalsIgnoreCase(squad.team)
                ? ClientData.blueCMDId
                : "RED".equalsIgnoreCase(squad.team) ? ClientData.redCMDId : -1;
        int n = 1;
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s == squad || s.team == null || !s.team.equalsIgnoreCase(squad.team)) continue;
            if (squad.dimension != null && s.dimension != null && !s.dimension.equals(squad.dimension)) continue;
            boolean before = squad.id == cmd ? false : (s.id == cmd || s.id < squad.id);
            if (before) n++;
        }
        return n;
    }

    /** Номер отряда своей команды по внутреннему id (0 — отряда нет). */
    public static int displayNumber(int squadId, String team) {
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s.id == squadId && s.team != null && s.team.equalsIgnoreCase(team)) return displayNumber(s);
        }
        return 0;
    }

    /** Отряд игрока (null — не в отряде). */
    public static WarfareWorldData.Squad mySquad() {
        Player p = Minecraft.getInstance().player;
        if (p == null) return null;
        String me = p.getScoreboardName();
        for (WarfareWorldData.Squad s : ClientData.clientSquads) if (s.members.contains(me)) return s;
        return null;
    }

    public static List<String> getSortedMembers(WarfareWorldData.Squad squad) {
        List<String> sorted = new ArrayList<>();
        if (!squad.leader.isEmpty() && squad.members.contains(squad.leader)) sorted.add(squad.leader);
        for (String m : squad.members) {
            if (!m.equals(squad.leader) && !squad.bravoMembers.contains(m) && !squad.charlieMembers.contains(m))
                sorted.add(m);
        }
        if (!squad.bravoLeader.isEmpty() && squad.members.contains(squad.bravoLeader)) sorted.add(squad.bravoLeader);
        for (String m : squad.bravoMembers) {
            if (!m.equals(squad.bravoLeader) && squad.members.contains(m)) sorted.add(m);
        }
        if (!squad.charlieLeader.isEmpty() && squad.members.contains(squad.charlieLeader))
            sorted.add(squad.charlieLeader);
        for (String m : squad.charlieMembers) {
            if (!m.equals(squad.charlieLeader) && squad.members.contains(m)) sorted.add(m);
        }
        return sorted;
    }
}

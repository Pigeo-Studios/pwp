package com.pigeostudios.pwp.warfare.stats;

import com.pigeostudios.pwp.warfare.social.PartyMatch;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.social.FriendRules;
import com.pwp.api.social.SocialConfig;
import com.pwp.coreserver.social.ClanService;
import com.pwp.coreserver.social.FriendService;
import com.pwp.coreserver.social.SocialSettings;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Бонус «вместе» к XP за матч ({@code docs/SOCIAL_PLAN.md} §6.1): в отряде был друг, боец своего клана или участник
 * пати — {@code clan.togetherPercent} из настроек сообщества (правило — {@link FriendRules#togetherPercent}). Считается
 * на главном потоке в конце матча по последнему отряду ({@code PlayerMatchStats.squadId}); болванчики не в счёт.
 */
final class TogetherBonus {
    private TogetherBonus() {}

    /** uuid → процент бонуса (только у кого он есть). */
    static Map<String, Integer> compute(Collection<PlayerMatchStats> players, Set<String> bots) {
        SocialConfig cfg = SocialSettings.get();
        List<PlayerMatchStats> list = new ArrayList<>();
        for (PlayerMatchStats ps : players) {
            if (ps.squadId > 0 && ps.team != null && !bots.contains(ps.uuid) && uuid(ps) != null) list.add(ps);
        }
        Map<String, Integer> out = new HashMap<>();
        for (PlayerMatchStats a : list) {
            UUID ua = uuid(a);
            ClanService.Info ca = ClanService.infoOf(ua);
            MatchHandoff.PartyEntry pa = PartyMatch.partyOf(ua);
            boolean friend = false, clan = false, party = false;
            for (PlayerMatchStats b : list) {
                if (b == a || b.squadId != a.squadId || !b.team.equalsIgnoreCase(a.team)) continue;
                UUID ub = uuid(b);
                friend |= FriendService.areFriends(ua, ub);
                ClanService.Info cb = ClanService.infoOf(ub);
                clan |= ca != null && cb != null && ca.clanId() == cb.clanId();
                party |= pa != null && Objects.equals(pa, PartyMatch.partyOf(ub));
            }
            int pct = FriendRules.togetherPercent(friend, clan, party, cfg);
            if (pct > 0) out.put(a.uuid, pct);
        }
        return out;
    }

    private static UUID uuid(PlayerMatchStats ps) {
        try {
            return ps.uuid == null ? null : UUID.fromString(ps.uuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

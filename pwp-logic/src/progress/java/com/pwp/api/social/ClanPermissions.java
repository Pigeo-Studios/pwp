package com.pwp.api.social;

import com.pwp.api.social.ClanRules.Action;
import com.pwp.api.social.ClanRules.Role;
import java.util.ArrayList;
import java.util.List;

/**
 * Права в клане ({@code docs/CLAN_ROLES_PLAN.md} §1): одна таблица для core (проверка), мода (кнопки, меню бойца) и
 * подсказок. Лестница {@code Глава → Заместитель → Офицер → Боец}; над бойцом действуют только старшие («нельзя трогать
 * равного или старшего»), повышают только до роли ниже своей. Отказ — код ({@code pwp_core.clan.deny.<код>}).
 */
public final class ClanPermissions {
    private ClanPermissions() {}

    /** Пункт меню бойца: действие, новая роль (для повышения/понижения), можно ли, причина отказа. */
    public record MenuItem(Action action, Role newRole, boolean enabled, String reasonCode) {}

    /** Занятость ступеней клана: сколько офицеров и заместителей есть и сколько можно. */
    public record Capacity(int officers, int officersMax, int deputies, int deputiesMax) {
        public static final Capacity UNLIMITED = new Capacity(0, Integer.MAX_VALUE, 0, Integer.MAX_VALUE);
    }

    /**
     * Можно ли {@code actor} сделать {@code action} над {@code target} (null — действие над кланом). Код отказа или
     * null. Лимиты ступеней и новобранец — {@link #capacityDeny}, {@link #promoteDeny}.
     */
    public static String deny(Action action, Role actor, Role target) {
        if (actor == null) return "not_member";
        return switch (action) {
            case INVITE, SET_MOTD, VIEW_JOURNAL, CONTRACT -> actor.atLeast(Role.OFFICER) ? null : "no_rights";
            case EDIT, SET_POLICY, SET_COLOR, DISCORD -> actor.atLeast(Role.DEPUTY) ? null : "no_rights";
            case RENAME, DISBAND -> actor == Role.LEADER ? null : "no_rights";
            case LEAVE -> actor == Role.LEADER ? "leader_leave" : null;
            case KICK, MUTE, UNMUTE -> overMember(action, actor, target);
            case PROMOTE -> {
                if (!actor.atLeast(Role.DEPUTY)) yield "no_rights";
                Role next = promotesTo(target);
                if (target == null || next == null) yield "bad_target";
                if (!actor.above(target)) yield "outranked";
                yield actor.above(next) ? null : "no_rights";
            }
            case DEMOTE -> {
                if (!actor.atLeast(Role.DEPUTY)) yield "no_rights";
                if (target == null || demotesTo(target) == null) yield "bad_target";
                yield actor.above(target) ? null : "outranked";
            }
            case TRANSFER -> {
                if (actor != Role.LEADER) yield "no_rights";
                yield target == null || target == Role.LEADER ? "bad_target" : null;
            }
        };
    }

    private static String overMember(Action action, Role actor, Role target) {
        if (target == null) return "not_member";
        if (action == Action.KICK && target == Role.LEADER) return "kick_leader";
        if (!actor.atLeast(Role.OFFICER)) return "no_rights";
        return actor.above(target) ? null : "outranked";
    }

    public static boolean allowed(Action action, Role actor, Role target) {
        return deny(action, actor, target) == null;
    }

    /** Следующая ступень при повышении: боец → офицер → заместитель; дальше — null (главу дают передачей). */
    public static Role promotesTo(Role from) {
        if (from == null) return null;
        return switch (from) {
            case MEMBER -> Role.OFFICER;
            case OFFICER -> Role.DEPUTY;
            default -> null;
        };
    }

    /** Ступень ниже при понижении: заместитель → офицер → боец; бойца и главу не понижают. */
    public static Role demotesTo(Role from) {
        if (from == null) return null;
        return switch (from) {
            case DEPUTY -> Role.OFFICER;
            case OFFICER -> Role.MEMBER;
            default -> null;
        };
    }

    /** Повышение с учётом новобранца (первые сутки в клане не повышают). */
    public static String promoteDeny(Role actor, Role target, boolean targetRecruit) {
        String d = deny(Action.PROMOTE, actor, target);
        if (d != null) return d;
        return targetRecruit ? "recruit" : null;
    }

    /** Есть ли место на ступени {@code to}: {@code officers_full}, {@code deputies_full} или null. */
    public static String capacityDeny(Role to, Capacity cap) {
        if (to == Role.OFFICER && cap.officers() >= cap.officersMax()) return "officers_full";
        if (to == Role.DEPUTY && cap.deputies() >= cap.deputiesMax()) return "deputies_full";
        return null;
    }

    /** Передача главы: только глава, цель — не новобранец. */
    public static String transferDeny(Role actor, Role target, boolean targetRecruit) {
        String d = deny(Action.TRANSFER, actor, target);
        if (d != null) return d;
        return targetRecruit ? "recruit" : null;
    }

    /** Кем становится бывший глава после передачи: заместителем, если есть место, иначе офицером. */
    public static Role formerLeaderRole(Capacity cap) {
        return capacityDeny(Role.DEPUTY, cap) == null ? Role.DEPUTY : Role.OFFICER;
    }

    /**
     * Меню бойца в составе клана: повысить, понизить, мут/снять мут, исключить, передать главу. Пункт виден, если
     * действие вообще имеет смысл для цели (бойца не понижают), а недоступный — серым с причиной. Себе — пусто.
     *
     * @param self цель — сам игрок
     * @param targetMuted цель сейчас заглушена в чате клана (вместо «Мут» — «Снять мут»)
     */
    public static List<MenuItem> menuFor(
            Role actor, Role target, boolean self, boolean targetRecruit, boolean targetMuted, Capacity cap) {
        List<MenuItem> out = new ArrayList<>();
        if (actor == null || target == null || self) return out;
        // рядовому меню не показываем вовсе: ему нечего делать с другими
        if (!actor.atLeast(Role.OFFICER)) return out;
        Role up = promotesTo(target);
        if (up != null) {
            String d = promoteDeny(actor, target, targetRecruit);
            if (d == null) d = capacityDeny(up, cap);
            if (d != null && actor.above(target) && !actor.above(up)) d = "need_leader";
            out.add(new MenuItem(Action.PROMOTE, up, d == null, d));
        }
        Role down = demotesTo(target);
        if (down != null) {
            String d = deny(Action.DEMOTE, actor, target);
            out.add(new MenuItem(Action.DEMOTE, down, d == null, d));
        }
        Action mute = targetMuted ? Action.UNMUTE : Action.MUTE;
        String md = deny(mute, actor, target);
        out.add(new MenuItem(mute, null, md == null, md));
        String kd = deny(Action.KICK, actor, target);
        out.add(new MenuItem(Action.KICK, null, kd == null, kd));
        if (actor == Role.LEADER) {
            String td = transferDeny(actor, target, targetRecruit);
            out.add(new MenuItem(Action.TRANSFER, Role.LEADER, td == null, td));
        }
        return out;
    }
}

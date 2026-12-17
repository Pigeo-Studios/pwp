package com.pwp.core.api;

import static com.pwp.core.api.AccountController.bool;
import static com.pwp.core.api.AccountController.raw;
import static com.pwp.core.api.AccountController.str;

import com.google.gson.JsonObject;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.security.WebAccess;
import com.pwp.core.CoreApplication;
import com.pwp.core.auth.AccountRules;
import com.pwp.core.auth.Accounts;
import com.pwp.core.auth.ClientIp;
import com.pwp.core.auth.LoginGuard;
import com.pwp.core.auth.WebAuth;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.db.ClanRepository;
import com.pwp.core.db.CommunityRepository;
import com.pwp.core.db.CosmeticsRepository;
import com.pwp.core.db.CurrencyRepository;
import com.pwp.core.db.LogRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.ReportRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.CosmeticItem;
import com.pwp.core.model.Player;
import com.pwp.core.progress.QuestService;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.mindrot.jbcrypt.BCrypt;

/**
 * Личный кабинет сайта (docs/LAUNCH_PROGRAM.md, волна 2): {@code /api/v1/me/*} только по веб-сессии ({@link WebAuth}),
 * uuid — из сессии, никогда из запроса. Правила — те же, что у игры: друзья ({@link SocialController}, FriendRepository),
 * клан ({@link ClanRepository}), обращения ({@link ReportRepository}, {@link TicketRules}), Арсенал
 * ({@link CosmeticAdminController#arsenal}, CosmeticsRepository); второго слоя правил нет.
 *
 * <ul>
 *   <li>{@code GET  /api/v1/me} — ник, уровень, Coins, привязки (Telegram, Discord), 2FA, есть ли код восстановления
 *   <li>{@code GET  /api/v1/me/quests} · {@code GET /api/v1/me/arsenal} · {@code GET /api/v1/me/clan}
 *   <li>{@code POST /api/v1/me/arsenal/equip} {skinId, role?} · {@code /unequip} {slotType, role?}
 *   <li>{@code GET  /api/v1/me/friends}; {@code POST /api/v1/me/friends/request|answer|cancel|remove|block|unblock}
 *   <li>{@code GET  /api/v1/me/tickets}; {@code POST /api/v1/me/tickets/{id}/message} {text}
 *   <li>{@code GET  /api/v1/me/sessions}; {@code POST /api/v1/me/sessions/revoke} {id} · {@code /revoke-all}
 *   <li>{@code POST /api/v1/me/password} {oldPassword, newPassword} · {@code /recovery-code} {password} ·
 *       {@code /telegram} (ссылка на бота с кодом) · {@code /2fa} {enabled}
 *   <li>{@code GET  /api/v1/me/events} — личные события (SSE, {@code EventsController}): ответ модератора и др.
 *   <li>{@code GET  /api/v1/me/support} — «Поддержка PWP»: срок, стаж, ступени; {@code POST /api/v1/me/support/wall}
 *       {on} — показывать ли ник на стене благодарности ({@code docs/SUPPORT.md})
 * </ul>
 */
public class MeController {
    private static final Pattern ROLE = Pattern.compile("^[A-Za-z_]{1,32}$");

    public MeController(Javalin app) {
        app.get("/api/v1/me", ctx -> ctx.json(ApiResponse.ok(profile(me(ctx)))));

        // ── «Поддержка PWP» (docs/SUPPORT.md): свой статус и согласие на стену благодарности ──
        app.get("/api/v1/me/support", ctx -> ctx.json(ApiResponse.ok(
                com.pwp.core.support.SupportService.playerView(WebAuth.uuid(ctx), System.currentTimeMillis()))));
        app.post("/api/v1/me/support/wall", ctx -> {
            String uuid = WebAuth.uuid(ctx);
            boolean on = bool(CommunityController.body(ctx.body()), "on");
            com.pwp.core.support.SupportRepository.setWall(uuid, on, System.currentTimeMillis());
            com.pwp.core.support.SupportService.invalidate();
            ctx.json(ApiResponse.ok(Map.of("onWall", on)));
        });

        app.get("/api/v1/me/quests", ctx ->
                ctx.json(ApiResponse.ok(QuestService.current(WebAuth.uuid(ctx), System.currentTimeMillis()))));

        // ── Арсенал ──
        app.get("/api/v1/me/arsenal", ctx -> ctx.json(ApiResponse.ok(CosmeticAdminController.arsenal(WebAuth.uuid(ctx)))));

        app.post("/api/v1/me/arsenal/equip", ctx -> {
            String uuid = WebAuth.uuid(ctx);
            JsonObject o = CommunityController.body(ctx.body());
            String skinId = str(o, "skinId");
            CosmeticItem item = null;
            for (CosmeticItem i : CosmeticsRepository.getInventory(uuid)) {
                if (skinId.equals(i.skinId)) {
                    item = i;
                    break;
                }
            }
            if (item == null) {
                ctx.json(ApiResponse.error("not_owned"));
                return;
            }
            String role = role(o);
            if (!CosmeticsRepository.equipItem(uuid, item.itemUuid, item.slotType, role)) {
                ctx.json(ApiResponse.error("failed to equip"));
                return;
            }
            LogRepository.log(uuid, "COSMETIC_EQUIP", 0,
                    "{\"item_uuid\":\"" + item.itemUuid + "\",\"slot\":\"" + item.slotType + "\",\"via\":\"site\"}");
            ctx.json(ApiResponse.ok(Map.of("slotType", item.slotType, "role", role)));
        });

        app.post("/api/v1/me/arsenal/unequip", ctx -> {
            String uuid = WebAuth.uuid(ctx);
            JsonObject o = CommunityController.body(ctx.body());
            String slot = str(o, "slotType");
            if (!ROLE.matcher(slot).matches()) throw new BadRequestResponse("bad slot");
            CosmeticsRepository.unequipItem(uuid, slot, role(o));
            ctx.json(ApiResponse.ok("unequipped"));
        });

        // ── друзья: те же правила и события, что в игре ──

        // переписки вне игры (волна 3Б): ЛС друзей и чат клана — те же правила, что у игры (OffGameChat)
        OffGameChatController.register(app, "/api/v1/me", WebAuth::uuid, "site");

        // управление кланом из кабинета (волна 3Б J): те же дела, что в игре, uuid — из сессии; роспуск и передача
        // главы — с паролем
        ClanController.cabinet(app, WebAuth::uuid, (ctx, uuid, o) -> {
            Player me = me(ctx);
            return passwordOk(ctx, me, raw(o, "password"), "invalid login or password");
        });

        friendRoutes(app, "/api/v1/me", WebAuth::uuid);
        // приватность (Privacy): те же маршруты, что у лаунчера и игры
        PrivacyController.personal(app, "/api/v1/me", WebAuth::uuid);

        // ── клан: вид с подсказкой кнопок (can/acts); дела — ClanController.cabinet, те же права, что в игре ──
        app.get("/api/v1/me/clan", ctx -> {
            long now = System.currentTimeMillis();
            Map<String, Object> me = ClanRepository.me(WebAuth.uuid(ctx), now);
            ClanController.withPresence(me, WebAuth.uuid(ctx), now);
            ClanController.withCan(me, WebAuth.uuid(ctx));
            ctx.json(ApiResponse.ok(me));
        });

        // ── мои обращения ──
        app.get("/api/v1/me/tickets", ctx -> ctx.json(ApiResponse.ok(tickets(WebAuth.uuid(ctx)))));

        app.post("/api/v1/me/tickets/{id}/message", ctx -> {
            Player me = me(ctx);
            long id = Params.longOr(ctx.pathParam("id"), -1);
            if (id <= 0) throw new BadRequestResponse("bad id");
            String text = TicketRules.clean(str(CommunityController.body(ctx.body()), "text"), TicketRules.TEXT_MAX);
            if (text.isEmpty()) throw new BadRequestResponse("empty text");
            // своё и открытое — проверяет playerMessage (reporter_uuid = uuid сессии)
            TicketRules.Decision d = ReportRepository.playerMessage(id, me.uuid, me.nickname, text, System.currentTimeMillis());
            if (d == null) ctx.json(ApiResponse.error("closed"));
            else ctx.json(d.accepted() ? ApiResponse.ok("added") : ApiResponse.error(d.code()));
        });

        // ── входы ──
        app.get("/api/v1/me/sessions", ctx -> {
            String uuid = WebAuth.uuid(ctx);
            long current = WebAuth.sessionId(ctx);
            List<Map<String, Object>> web = new ArrayList<>();
            for (AccountRepository.WebSession s : AccountRepository.webSessions(uuid, System.currentTimeMillis())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", s.id());
                m.put("current", s.id() == current);
                m.put("agent", s.agent());
                m.put("ip", AccountRepository.maskIp(s.ip()));
                m.put("createdAt", s.createdAt());
                m.put("lastSeen", s.lastSeen());
                web.add(m);
            }
            ctx.json(ApiResponse.ok(Map.of("web", web, "launcher", AccountRepository.launcherSessions(uuid))));
        });

        app.post("/api/v1/me/sessions/revoke", ctx -> {
            String uuid = WebAuth.uuid(ctx);
            long id = Params.longOr(str(CommunityController.body(ctx.body()), "id"), -1);
            boolean was = AccountRepository.deleteWebSession(uuid, id);
            if (id == WebAuth.sessionId(ctx)) WebAuth.end(ctx);
            ctx.json(was ? ApiResponse.ok("revoked") : ApiResponse.error("not_found"));
        });

        // «выйти везде»: остальные веб-сессии, все лаунчеры, игровые токены; эта вкладка остаётся. С текущим паролем:
        // вор с украденной cookie не выбьет хозяина
        app.post("/api/v1/me/sessions/revoke-all", ctx -> {
            Player me = me(ctx);
            if (!passwordOk(ctx, me, raw(CommunityController.body(ctx.body()), "password"), "invalid login or password")) return;
            int closed = Accounts.closeSessions(me, null, WebAuth.sessionId(ctx));
            PlayerRepository.log(me.uuid, "revoke_sessions", ClientIp.of(ctx), "all sessions revoked (site), closed: " + closed);
            ctx.json(ApiResponse.ok("revoked"));
        });

        // ── настройки аккаунта ──
        app.post("/api/v1/me/password", ctx -> {
            Player me = me(ctx);
            JsonObject o = CommunityController.body(ctx.body());
            String newPassword = raw(o, "newPassword");
            String err = AccountRules.passwordError(newPassword, me.nickname);
            if (err != null) {
                ctx.json(ApiResponse.error(err));
                return;
            }
            if (!passwordOk(ctx, me, raw(o, "oldPassword"), "old password is incorrect")) return;
            PlayerRepository.updatePassword(me.uuid, BCrypt.hashpw(newPassword, BCrypt.gensalt(12)));
            // кто знал старый пароль — выходит отовсюду; эта вкладка остаётся
            Accounts.closeSessions(me, null, WebAuth.sessionId(ctx));
            PlayerRepository.log(me.uuid, "change_password", ClientIp.of(ctx), "password changed on site, other sessions closed");
            ctx.json(ApiResponse.ok("password changed"));
        });

        app.post("/api/v1/me/recovery-code", ctx -> {
            Player me = me(ctx);
            if (!passwordOk(ctx, me, raw(CommunityController.body(ctx.body()), "password"), "invalid login or password")) return;
            String code = Accounts.newRecoveryCode(me.uuid);
            PlayerRepository.log(me.uuid, "recovery_code", ClientIp.of(ctx), "new recovery code issued (site)");
            ctx.json(ApiResponse.ok(Map.of("recoveryCode", code)));
        });

        // привязка Telegram — с текущим паролем: иначе вор с cookie (или чужая ссылка «Открыть сайт») привяжет свой
        // Telegram и заберёт восстановление
        app.post("/api/v1/me/telegram", ctx -> {
            Player me = me(ctx);
            if (me.telegramId != null) {
                ctx.json(ApiResponse.error("telegram already linked"));
                return;
            }
            if (!passwordOk(ctx, me, raw(CommunityController.body(ctx.body()), "password"), "invalid login or password")) return;
            String bot = botUrl();
            if (bot.isEmpty()) {
                ctx.json(ApiResponse.error("bot not configured"));
                return;
            }
            String code = AccountRepository.issueCode(AccountRepository.CODE_TG, me.uuid, WebAccess.TG_LINK_MS,
                    System.currentTimeMillis());
            ctx.json(ApiResponse.ok(Map.of("url", bot + "?start=link_" + code, "expiresIn", WebAccess.TG_LINK_MS / 1000)));
        });

        app.post("/api/v1/me/2fa", ctx -> {
            Player me = me(ctx);
            JsonObject o = CommunityController.body(ctx.body());
            boolean on = bool(o, "enabled");
            if (on && me.telegramId == null) {
                ctx.json(ApiResponse.error("2fa requires telegram")); // код входа приходит в Telegram
                return;
            }
            // выключить 2FA — только с текущим паролем (cookie мало)
            if (!on && !passwordOk(ctx, me, raw(o, "password"), "invalid login or password")) return;
            PlayerRepository.toggle2fa(me.uuid, on);
            PlayerRepository.log(me.uuid, "toggle_2fa", ClientIp.of(ctx), "2fa: " + on + " (site)");
            ctx.json(ApiResponse.ok(Map.of("enabled", on)));
        });
    }

    /** Игрок по uuid. Шов для тестов. */
    interface Lookup {
        Player find(String uuid) throws Exception;
    }

    static volatile Lookup byUuid = PlayerRepository::findByUuid;

    /** Игрок веб-сессии. */
    /**
     * Друзья из кабинета сайта ({@code /api/v1/me}) и лаунчера ({@code /api/v1/launcher/social}, волна 3Б K): те же
     * правила и события, что в игре; uuid — только из сессии.
     */
    static void friendRoutes(Javalin app, String prefix, java.util.function.Function<Context, String> uuidOf) {
        app.get(prefix + "/friends", ctx -> ctx.json(ApiResponse.ok(SocialController.friendsView(uuidOf.apply(ctx)))));
        app.post(prefix + "/friends/request", ctx -> {
            Player me = player(uuidOf.apply(ctx));
            JsonObject o = CommunityController.body(ctx.body());
            ctx.json(SocialController.requestFriend(me.uuid, me.nickname, "", str(o, "target")));
        });
        app.post(prefix + "/friends/answer", ctx -> {
            Player me = player(uuidOf.apply(ctx));
            JsonObject o = CommunityController.body(ctx.body());
            SocialController.reply(ctx, SocialController.answerFriend(
                    me.uuid, me.nickname, CommunityController.uuid(str(o, "from")), bool(o, "accept")));
        });
        app.post(prefix + "/friends/cancel", ctx -> SocialController.reply(ctx,
                com.pwp.core.db.FriendRepository.cancel(uuidOf.apply(ctx), target(ctx))));
        app.post(prefix + "/friends/remove", ctx -> SocialController.reply(ctx,
                com.pwp.core.db.FriendRepository.remove(uuidOf.apply(ctx), target(ctx))));
        app.post(prefix + "/friends/block", ctx -> {
            String uuid = uuidOf.apply(ctx);
            JsonObject o = CommunityController.body(ctx.body());
            Player t = CommunityController.byNickname(str(o, "target"));
            if (t == null) {
                ctx.json(ApiResponse.error("not_found"));
                return;
            }
            SocialController.reply(ctx, com.pwp.core.db.FriendRepository.block(uuid, t.uuid, System.currentTimeMillis()));
        });
        app.post(prefix + "/friends/unblock", ctx -> SocialController.reply(ctx,
                com.pwp.core.db.FriendRepository.unblock(uuidOf.apply(ctx), target(ctx))));
    }

    private static Player player(String uuid) throws Exception {
        Player p = byUuid.find(uuid);
        if (p == null) throw new io.javalin.http.UnauthorizedResponse("not logged in");
        return p;
    }

    private static Player me(Context ctx) throws Exception {
        Player p = byUuid.find(WebAuth.uuid(ctx));
        if (p == null) throw new io.javalin.http.UnauthorizedResponse("not logged in");
        return p;
    }

    static Map<String, Object> profile(Player p) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nickname", p.nickname);
        m.put("role", p.role);
        XpRepository.XpData xp = XpRepository.get(p.uuid);
        int level = xp == null ? com.pwp.api.progress.LevelCurve.FIRST_LEVEL : xp.level;
        long inLevel = xp == null ? 0 : xp.xp;
        long cost = com.pwp.api.progress.LevelCurve.cost(level);
        m.put("level", level);
        m.put("xp", inLevel);
        m.put("xpNext", cost);
        m.put("levelProgress", PublicStats.levelProgress(inLevel, cost));
        m.put("coins", CurrencyRepository.getBalance(p.uuid));
        m.put("telegram", p.telegramId != null);
        m.put("discord", CommunityRepository.findLink("uuid", p.uuid) != null);
        m.put("twofa", p.launcher2faEnabled);
        m.put("recoveryCode", AccountRepository.recoveryHash(p.uuid) != null);
        m.put("registeredAt", p.firstJoin);
        String tag = ClanRepository.tags(List.of(p.uuid)).get(p.uuid);
        if (tag != null) m.put("clan", tag);
        return m;
    }

    /** Свои обращения с перепиской — то, что игрок видит в игре («Мои обращения»), без служебных полей разбора. */
    static List<Map<String, Object>> tickets(String uuid) throws Exception {
        List<ReportRepository.Report> rows = ReportRepository.byReporter(uuid, 20);
        Map<Long, List<ReportRepository.Message>> msgs = ReportRepository.messages(rows.stream().map(r -> r.id).toList());
        List<Map<String, Object>> out = new ArrayList<>();
        for (ReportRepository.Report r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id);
            m.put("kind", r.kind);
            m.put("target", r.targetName);
            m.put("reason", r.reason);
            m.put("details", r.details);
            m.put("status", r.status);
            m.put("verdict", r.verdict);
            m.put("escalated", r.escalatedTo != null && !r.escalatedTo.isEmpty());
            m.put("createdAt", r.createdAt);
            m.put("updatedAt", r.updatedAt);
            List<Map<String, Object>> list = new ArrayList<>();
            for (ReportRepository.Message x : msgs.getOrDefault(r.id, List.of())) {
                list.add(Map.of("author", x.author(), "staff", x.staff(), "text", x.text(), "at", x.at()));
            }
            m.put("messages", list);
            out.add(m);
        }
        return out;
    }

    /** Пароль игрока верен (счёт LoginGuard); иначе ответ уже отправлен. */
    private static boolean passwordOk(Context ctx, Player me, String password, String error) throws Exception {
        if (password == null || password.isEmpty() || password.length() > 256) {
            ctx.json(ApiResponse.error("password required"));
            return false;
        }
        LoginGuard.Attempt attempt = LoginGuard.begin(ctx, me, null);
        if (attempt == null) return false;
        if (me.passwordHash == null || !BCrypt.checkpw(password, me.passwordHash)) {
            LoginGuard.failed(attempt);
            ctx.json(ApiResponse.error(error));
            return false;
        }
        LoginGuard.succeeded(attempt);
        return true;
    }

    private static String role(JsonObject o) {
        String r = str(o, "role");
        return ROLE.matcher(r).matches() ? r : "ALL";
    }

    private static String target(Context ctx) {
        return CommunityController.uuid(str(CommunityController.body(ctx.body()), "target"));
    }

    /** Ссылка на бота регистрации {@code site.botUrl} ({@code https://t.me/<бот>}); пусто — не задан. */
    private static String botUrl() {
        CoreApplication.Config c = CoreApplication.config;
        String u = c == null || c.site == null || c.site.botUrl == null ? "" : c.site.botUrl.trim();
        if (!u.startsWith("https://")) return "";
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }
}

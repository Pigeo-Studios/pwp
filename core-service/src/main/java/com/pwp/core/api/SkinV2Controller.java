package com.pwp.core.api;

import com.pwp.core.db.CosmeticsRepository;
import com.pwp.core.db.SkinRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.CosmeticItem;
import com.pwp.core.model.SkinDefinition;
import io.javalin.Javalin;

import java.sql.*;
import java.util.*;

public class SkinV2Controller {

    public SkinV2Controller(Javalin app) {
        // Get weapon tags list (reads from skin_definitions)
        app.get("/api/v2/skins/weapon-tags", ctx -> {
            Set<String> tags = new HashSet<>();
            for (SkinDefinition def : SkinRepository.getAllEnabled()) {
                if (def.weaponTag != null && !def.weaponTag.isEmpty() && !def.weaponTag.equals("any")) {
                    tags.add(def.weaponTag);
                }
            }
            ctx.json(ApiResponse.ok(tags));
        });

        // Get owned skins for player
        app.get("/api/v2/skins/owned/{uuid}", ctx -> {
            String uuid = ctx.pathParam("uuid");
            try (Connection c = com.pwp.core.db.DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                    "SELECT skin_id FROM player_owned_skins WHERE uuid = ?")) {
                ps.setString(1, uuid);
                ResultSet rs = ps.executeQuery();
                List<String> list = new ArrayList<>();
                while (rs.next()) list.add(rs.getString("skin_id"));
                ctx.json(ApiResponse.ok(list));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("SkinV2Controller", e));
            }
        });

        // Grant skin to player
        app.post("/api/v2/skins/grant", ctx -> {
            GrantReq req = ctx.bodyAsClass(GrantReq.class);
            try (Connection c = com.pwp.core.db.DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO player_owned_skins (uuid, skin_id) VALUES (?, ?)")) {
                ps.setString(1, req.uuid);
                ps.setString(2, req.skinId);
                ps.executeUpdate();
                ctx.json(ApiResponse.ok("granted"));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("SkinV2Controller", e));
            }
        });

        // Get equipped skins
        app.get("/api/v2/skins/equipped/{uuid}", ctx -> {
            String uuid = ctx.pathParam("uuid");
            try (Connection c = com.pwp.core.db.DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                    "SELECT e.weapon_tag, e.skin_id, s.name, s.model_path " +
                    "FROM player_equipped_skins e " +
                    "LEFT JOIN skin_definitions s ON e.skin_id = s.skin_id " +
                    "WHERE e.uuid = ?")) {
                ps.setString(1, uuid);
                ResultSet rs = ps.executeQuery();
                List<Map<String, Object>> list = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("weaponTag", rs.getString("weapon_tag"));
                    m.put("skinId", rs.getString("skin_id"));
                    m.put("name", rs.getString("name"));
                    m.put("modelPath", rs.getString("model_path"));
                    list.add(m);
                }
                ctx.json(ApiResponse.ok(list));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("SkinV2Controller", e));
            }
        });

        // Привязать скин к оружию: только сервер (AccessPolicy), формат и владение проверяются здесь же —
        // раньше чужой или не купленный skinId и мусорный weaponTag писались как есть
        app.post("/api/v2/skins/bind", ctx -> {
            BindReq req = ctx.bodyAsClass(BindReq.class);
            String err = bindError(req.uuid, req.weaponTag, req.skinId, true);
            if (err != null) {
                ctx.status(400).json(ApiResponse.error(err));
                return;
            }
            try {
                if (!store.owns(req.uuid, req.skinId)) {
                    ctx.status(403).json(ApiResponse.error("skin not owned"));
                    return;
                }
                store.bind(req.uuid, req.weaponTag, req.skinId);
                ctx.json(ApiResponse.ok("bound"));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("SkinV2Controller", e));
            }
        });

        // Unbind skin from weapon
        app.post("/api/v2/skins/unbind", ctx -> {
            BindReq req = ctx.bodyAsClass(BindReq.class);
            String err = bindError(req.uuid, req.weaponTag, null, false);
            if (err != null) {
                ctx.status(400).json(ApiResponse.error(err));
                return;
            }
            try {
                store.unbind(req.uuid, req.weaponTag);
                ctx.json(ApiResponse.ok("unbound"));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("SkinV2Controller", e));
            }
        });
    }

    /** Тег оружия (колонка VARCHAR(32)) и id скина (VARCHAR(64)): id предметов, без пробелов и кавычек. */
    static final java.util.regex.Pattern WEAPON_TAG = java.util.regex.Pattern.compile("[A-Za-z0-9_.:/-]{1,32}");

    static final java.util.regex.Pattern SKIN_ID = java.util.regex.Pattern.compile("[A-Za-z0-9_.:/-]{1,64}");

    /** null — запрос годен; иначе причина. {@code needSkin} — привязка (нужен skinId), отвязка — без него. */
    static String bindError(String uuid, String weaponTag, String skinId, boolean needSkin) {
        if (uuid == null) return "uuid required";
        try {
            if (!UUID.fromString(uuid).toString().equalsIgnoreCase(uuid)) return "bad uuid";
        } catch (IllegalArgumentException e) {
            return "bad uuid";
        }
        if (weaponTag == null || !WEAPON_TAG.matcher(weaponTag).matches()) return "bad weaponTag";
        if (needSkin && (skinId == null || !SKIN_ID.matcher(skinId).matches())) return "bad skinId";
        return null;
    }

    /** Хранилище привязок (шов для теста без базы). */
    interface Store {
        /** Скин у игрока: выдан (player_owned_skins) или есть нераспылённый предмет с этим скином (как equipItem). */
        boolean owns(String uuid, String skinId) throws Exception;

        void bind(String uuid, String weaponTag, String skinId) throws Exception;

        void unbind(String uuid, String weaponTag) throws Exception;
    }

    static volatile Store store = new Store() {
        @Override
        public boolean owns(String uuid, String skinId) throws Exception {
            try (Connection c = com.pwp.core.db.DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                    "SELECT 1 FROM player_owned_skins WHERE uuid = ? AND skin_id = ? "
                    + "UNION ALL SELECT 1 FROM player_cosmetics WHERE player_uuid = ? AND skin_id = ? "
                    + "AND salvaged_at IS NULL LIMIT 1")) {
                ps.setString(1, uuid);
                ps.setString(2, skinId);
                ps.setString(3, uuid);
                ps.setString(4, skinId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        @Override
        public void bind(String uuid, String weaponTag, String skinId) throws Exception {
            try (Connection c = com.pwp.core.db.DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO player_equipped_skins (uuid, weapon_tag, skin_id) VALUES (?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE skin_id = VALUES(skin_id)")) {
                ps.setString(1, uuid);
                ps.setString(2, weaponTag);
                ps.setString(3, skinId);
                ps.executeUpdate();
            }
        }

        @Override
        public void unbind(String uuid, String weaponTag) throws Exception {
            try (Connection c = com.pwp.core.db.DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM player_equipped_skins WHERE uuid = ? AND weapon_tag = ?")) {
                ps.setString(1, uuid);
                ps.setString(2, weaponTag);
                ps.executeUpdate();
            }
        }
    };

    private static class GrantReq { public String uuid; public String skinId; }
    private static class BindReq { public String uuid; public String weaponTag; public String skinId; }
}
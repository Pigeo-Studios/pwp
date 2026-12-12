package com.pwp.core.progress;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.progress.FounderAward;
import com.pwp.core.db.CosmeticProgressRepository;
import com.pwp.core.db.LogRepository;
import com.pwp.core.db.SkinRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.CosmeticItem;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import com.pwp.core.model.SkinDefinition;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Выдача косметики этапа 8 беты (правила — {@link CosmeticRules}): мастерство ролей при записи матча, титулы за
 * уровень после начисления XP, выдача админом (игроку или всем участникам беты) и награда задания недели.
 * Сбой выдачи матч и XP не отменяет — следующая запись матча догонит (выдача идемпотентна).
 */
public final class CosmeticAwards {
    private static final Logger LOG = LoggerFactory.getLogger(CosmeticAwards.class);

    private CosmeticAwards() {}

    /** Матч: мастерство (подъёмы, подвоз, победа отряда) → пороги дорожек. Ответ — выданное по игрокам. */
    public static Map<String, List<String>> applyMatch(MatchResult m, long now) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (m == null || m.players == null) return out;
        for (MatchPlayer p : m.players) {
            if (!QuestService.played(p)) continue;
            try {
                CosmeticRules.MatchLine line = CosmeticRules.line(
                        m.mode, p.team, m.winner, p.revives, p.suppliesDelivered, p.wasSquadLeader);
                if (!line.empty()) CosmeticProgressRepository.addMastery(p.uuid, line, now);
                List<String> granted = checkEarned(p.uuid);
                if (!granted.isEmpty()) out.put(p.uuid, granted);
            } catch (Exception e) {
                LOG.warn("Косметика: игрок {} не обновлён: {}", p.uuid, e.getMessage());
            }
        }
        return out;
    }

    /** Все дорожки игрока (уровень + мастерство): выдать достигнутое. */
    public static List<String> checkEarned(String uuid) throws Exception {
        XpRepository.XpData xp = XpRepository.get(uuid);
        int level = xp == null ? 1 : xp.level;
        CosmeticRules.Mastery mastery = CosmeticProgressRepository.mastery(uuid);
        Set<String> owned = CosmeticProgressRepository.ownedIds(uuid);
        List<String> granted = new ArrayList<>();
        for (CosmeticRules.Earned e : CosmeticRules.due(level, mastery, owned)) {
            String source = e.track() == CosmeticRules.Track.LEVEL
                    ? CosmeticRules.SOURCE_LEVEL
                    : CosmeticRules.SOURCE_MASTERY;
            if (CosmeticProgressRepository.grantOnce(uuid, e.skinId(), e.slot(), e.rarity(), source, true)) {
                granted.add(e.skinId());
                LogRepository.log(uuid, "ITEM_GRANT", 0,
                        "{\"skin_id\":\"" + e.skinId() + "\",\"source\":\"" + source + "\"}");
            }
        }
        return granted;
    }

    /** После начисления XP: титулы за уровень (без исключений наружу — XP уже начислен). */
    public static void afterXp(String uuid) {
        try {
            checkEarned(uuid);
        } catch (Exception e) {
            LOG.warn("Косметика за уровень игрока {} не выдана: {}", uuid, e.getMessage());
        }
    }

    /** Слот и редкость предмета: заработанный, «Основатель» или каталог; null — такого предмета нет. */
    public static String[] slotRarity(String skinId) throws Exception {
        if (FounderAward.ITEM_ID.equals(skinId)) return new String[] {FounderAward.SLOT, FounderAward.RARITY};
        CosmeticRules.Earned e = CosmeticRules.earned(skinId);
        if (e != null) return new String[] {e.slot(), e.rarity()};
        SkinDefinition d = SkinRepository.findById(skinId);
        return d == null ? null : new String[] {d.slotType, d.rarity};
    }

    /**
     * Выдать предмет каталога игроку (админ, событие, бета, задание). Ошибка — строка-ключ для ответа, null — ок
     * (в том числе «уже есть»: повторная выдача не дублирует). {@code granted[0]} — выдано сейчас.
     */
    public static String grant(String uuid, String skinId, String source, boolean[] granted) throws Exception {
        if (!CosmeticRules.validSkinId(skinId)) return "bad skin";
        String[] sr = slotRarity(skinId);
        if (sr == null) return "skin not found";
        boolean locked = !CosmeticRules.SOURCE_ADMIN.equals(source);
        boolean now = CosmeticProgressRepository.grantOnce(uuid, skinId, sr[0], sr[1], source, locked);
        if (granted != null && granted.length > 0) granted[0] = now;
        if (now) {
            LogRepository.log(uuid, "ITEM_GRANT", 0,
                    "{\"skin_id\":\"" + skinId + "\",\"source\":\"" + source + "\"}");
        }
        return null;
    }

    /**
     * API заданий недели (этап 6): награда-косметика за задание. Предмет — в каталоге (лучше с id
     * {@code quest_…}, тогда Арсенал пишет «награда задания»); выдаётся один раз, не передаётся. true — выдан сейчас.
     */
    public static boolean grantQuestReward(String uuid, String skinId) {
        boolean[] g = new boolean[1];
        try {
            String err = grant(uuid, skinId, CosmeticRules.SOURCE_QUEST, g);
            if (err != null) LOG.warn("Награда задания {} игроку {} не выдана: {}", skinId, uuid, err);
        } catch (Exception e) {
            LOG.warn("Награда задания {} игроку {} не выдана: {}", skinId, uuid, e.getMessage());
        }
        return g[0];
    }

    /** Предмет Арсенала для игрока (ответ {@code /api/v1/cosmetics/arsenal/{uuid}}). */
    public static final class ArsenalItem {
        public String skinId;
        public String name;
        /** Имена на языках из каталога (предмет, созданный формой «Создать»); null — только name. */
        public String names;
        public String slotType;
        public String rarity;
        public String weaponTag;
        public String modelPath;
        public int price;
        public boolean owned;
        public boolean equipped;
        /** «Как получить»: {@link CosmeticRules.How}. */
        public String how;

        public int howN;
        /** Ступень кейса ({@code CaseGrade}) или пусто — обычная косметика. */
        public String grade = "";
        /** Сколько экземпляров у игрока (повторы из кейсов). */
        public int count;
        /** Экземпляры (только у предметов кейса): номер, износ, узор, счётчик, гравировка. */
        public List<Instance> instances = new ArrayList<>();
        /** Ступень из каталога (служебное, наружу не уходит). */
        transient String rawGrade;
    }

    /** Экземпляр предмета кейса у игрока. */
    public record Instance(
            String itemUuid, int serial, int wear, int pattern, int kills, String nametag, boolean equipped) {}

    /**
     * Сетка Арсенала: заработанные (с «Основателем»), каталог (только титулы, нашивки и скины стволов — старые
     * скины-предметы больше ничего не меняют) и то, что уже есть у игрока. Порядок: надетое, своё, остальное.
     */
    public static List<ArsenalItem> arsenal(
            List<SkinDefinition> catalog, Map<String, Integer> prices, List<CosmeticItem> inventory) {
        Map<String, CosmeticItem> mine = new LinkedHashMap<>();
        Map<String, List<CosmeticItem>> copies = new LinkedHashMap<>();
        Set<String> equipped = new LinkedHashSet<>();
        if (inventory != null) {
            for (CosmeticItem c : inventory) {
                mine.putIfAbsent(c.skinId, c);
                copies.computeIfAbsent(c.skinId, k -> new ArrayList<>()).add(c);
                if (c.equipped) equipped.add(c.skinId);
            }
        }
        Map<String, ArsenalItem> out = new LinkedHashMap<>();
        out.put(FounderAward.ITEM_ID, item(FounderAward.ITEM_ID, "", FounderAward.SLOT, FounderAward.RARITY, "", "", 0));
        for (CosmeticRules.Earned e : CosmeticRules.EARNED) {
            out.put(e.skinId(), item(e.skinId(), "", e.slot(), e.rarity(), "", "", 0));
        }
        if (catalog != null) {
            for (SkinDefinition d : catalog) {
                if (d == null || d.skinId == null || out.containsKey(d.skinId) || !supported(d.slotType)) continue;
                // предметы кейсов — коллекция: в Арсенале только свои (что внутри — на экране кейса)
                if ((KNIFE.equals(d.slotType) || FINISH.equals(d.slotType)) && !mine.containsKey(d.skinId)) continue;
                int price = prices == null ? 0 : prices.getOrDefault(d.skinId, 0);
                ArsenalItem a = item(d.skinId, d.name, d.slotType, d.rarity, d.weaponTag, d.modelPath, price);
                a.names = d.namesJson;
                out.put(d.skinId, a);
            }
        }
        for (CosmeticItem c : mine.values()) {
            if (out.containsKey(c.skinId) || !supported(c.slotType)) continue;
            out.put(c.skinId, item(c.skinId, "", c.slotType, c.rarity, "", "", 0));
        }
        List<ArsenalItem> list = new ArrayList<>(out.values());
        for (ArsenalItem a : list) {
            a.owned = mine.containsKey(a.skinId);
            a.equipped = equipped.contains(a.skinId);
            CosmeticRules.How h = CosmeticRules.howToGet(a.skinId, a.price);
            a.how = h.kind();
            a.howN = h.n();
            if (!"price".equals(a.how)) a.price = 0; // заработанное не продаётся, даже если строка магазина есть
            List<CosmeticItem> own = copies.getOrDefault(a.skinId, List.of());
            a.count = own.size();
            for (CosmeticItem c : own) {
                if (com.pwp.api.cosmetics.CaseGrade.of(c.rarity) == null) continue;
                a.grade = c.rarity;
                a.instances.add(new Instance(c.itemUuid, c.serial == null ? 0 : c.serial, c.wear == null ? 0 : c.wear,
                        c.pattern == null ? 0 : c.pattern, c.kills, c.nametag == null ? "" : c.nametag, c.equipped));
            }
            a.instances.sort((x, y) -> Integer.compare(x.serial(), y.serial()));
            if (a.grade.isEmpty() && a.rawGrade != null) a.grade = a.rawGrade;
        }
        list.sort((x, y) -> Integer.compare(rank(x), rank(y)));
        return list;
    }

    private static int rank(ArsenalItem a) {
        return a.equipped ? 0 : a.owned ? 1 : 2;
    }

    /** Нож LR Tactical — то же, что {@code KnifeSkin.SLOT} (класс в {@code src/api}, core его не компилирует). */
    static final String KNIFE = "KNIFE";
    /** Отделка стволов — {@code GunFinish.SLOT}. */
    static final String FINISH = com.pwp.api.cosmetics.GunFinish.SLOT;

    static boolean supported(String slot) {
        return CosmeticRules.TITLE.equals(slot) || CosmeticRules.PATCH.equals(slot) || CosmeticRules.WEAPON.equals(slot)
                || KNIFE.equals(slot)
                || FINISH.equals(slot);
    }

    private static ArsenalItem item(
            String id, String name, String slot, String rarity, String weaponTag, String modelPath, int price) {
        ArsenalItem a = new ArsenalItem();
        a.skinId = id;
        a.name = name == null ? "" : name;
        a.slotType = slot;
        a.rarity = CosmeticRules.Rarity.of(rarity).name();
        a.rawGrade = com.pwp.api.cosmetics.CaseGrade.of(rarity) == null ? null : rarity.trim().toUpperCase(java.util.Locale.ROOT);
        a.weaponTag = weaponTag == null || "any".equals(weaponTag) ? "" : weaponTag;
        a.modelPath = modelPath == null ? "" : modelPath;
        a.price = Math.max(0, price);
        return a;
    }
}

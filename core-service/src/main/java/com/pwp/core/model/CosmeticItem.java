package com.pwp.core.model;

public class CosmeticItem {
    public String itemUuid;
    public String playerUuid;
    public String skinId;
    public String slotType;
    public String rarity;
    public String obtainedAt;
    public String source;
    public boolean tradeable;
    public boolean deletable;
    public boolean equipped;
    // экземпляр предмета кейса (docs/SKINS_CASES_PLAN.md); у прочей косметики — null/0
    public Integer serial;
    public Integer wear;
    public Integer pattern;
    public int kills;
    public String nametag;
    public String originCase;
}

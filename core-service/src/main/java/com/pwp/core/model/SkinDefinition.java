package com.pwp.core.model;

public class SkinDefinition {
    public String skinId;
    public String name;
    public String description;
    public String slotType;
    public String weaponTag;
    public String rarity;
    public String modelPath;
    public String imageUrl;
    public int price;
    public boolean enabled;
    public String createdAt;
    /** Имена и описание на языках ({@code CatalogNames}): {"name":{ru,en,uk},"desc":{…}}; пусто — только name. */
    public String namesJson;
}

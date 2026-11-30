package ru.lavafrai.uncomplicatedfpv.entity;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;

public final class RebMiniEntity extends BaseRebEntity<RebMiniEntity> {
    public RebMiniEntity(@NotNull EntityType<RebMiniEntity> type, @NotNull Level level) {
        super(
                type,
                level,
                RebMiniEntity::_init_$lambda$0,
                "uncomplicatedfpv.reb_mini.enabled",
                "uncomplicatedfpv.reb_mini.disabled",
                10.0F);
    }

    private static final Item _init_$lambda$0() {
        Object var10000 = ModItems.REB_MINI.get();
        return (Item) var10000;
    }
}

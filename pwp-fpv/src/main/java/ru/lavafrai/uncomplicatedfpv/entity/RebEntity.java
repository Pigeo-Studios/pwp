package ru.lavafrai.uncomplicatedfpv.entity;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;

public final class RebEntity extends BaseRebEntity<RebEntity> {
    public RebEntity(@NotNull EntityType<RebEntity> type, @NotNull Level level) {
        super(
                type,
                level,
                RebEntity::_init_$lambda$0,
                "uncomplicatedfpv.reb.enabled",
                "uncomplicatedfpv.reb.disabled",
                20.0F);
    }

    private static final Item _init_$lambda$0() {
        Object var10000 = ModItems.REB.get();
        return (Item) var10000;
    }
}

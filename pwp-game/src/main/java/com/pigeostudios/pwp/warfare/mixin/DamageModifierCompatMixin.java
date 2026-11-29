package com.pigeostudios.pwp.warfare.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.damage.DamageModifier;
import kotlin.jvm.functions.Function2;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Переходник API SBW для DragonRise:Reforge: его машины (J-16, F-16C, JAS-39E, L1A2, ЗУ-23 и др.) собраны под
 * старый SBW и при получении урона вызывают {@code DamageModifier.custom(Function2<DamageSource, Float, Float>)},
 * которого в SBW 0.8.9.2 нет (там {@code custom(CustomDamageModifier)}) — NoSuchMethodError роняет клиент и сервер
 * при первом попадании по такой машине (плейтест 29.11). Метод со старой сигнатурой добавляется в класс SBW и
 * сводится к новому.
 */
@Mixin(value = DamageModifier.class, remap = false)
public abstract class DamageModifierCompatMixin {
    @Shadow
    public abstract DamageModifier custom(DamageModifier.CustomDamageModifier modifier);

    @SuppressWarnings("unused") // вызывается байткодом DragonRise
    public DamageModifier custom(Function2<DamageSource, Float, Float> fn) {
        return custom((entity, source, amount) -> {
            Float r = fn.invoke(source, amount);
            return r == null ? amount : r;
        });
    }
}

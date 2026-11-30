package com.pwp.coreclient.gui.screens;

import com.pwp.cosmetics.gui.CosmeticsUiFixtures;
import com.pwp.cosmetics.gui.SkinInventoryScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Магазин за Coins (этап 8 ROADMAP) — больше не отдельный экран: это вкладка «Купить» витрины «Арсенала»
 * ({@link SkinInventoryScreen#shop}), одно место для своей и покупаемой косметики. Покупка — прежний
 * {@code ShopData.Buy} (сервер подставляет игрока, списание и выдача — одной транзакцией в core). Реальные деньги —
 * нигде. Класс — вход для карточки «Магазин» и галереи {@code core.shop}.
 */
@OnlyIn(Dist.CLIENT)
public final class PWPShopScreen {
    private PWPShopScreen() {}

    /** Арсенал на вкладке «Купить»; Esc — назад в {@code parent}. */
    public static Screen open(Screen parent) {
        return SkinInventoryScreen.shop(parent);
    }

    /** Тест-стенд: фикстура Арсенала на вкладке «Купить» (пустые данные — флаг галереи). */
    public static Screen preview(boolean empty) {
        return CosmeticsUiFixtures.shop();
    }
}

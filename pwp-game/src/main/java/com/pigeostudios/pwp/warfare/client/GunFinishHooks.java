package com.pigeostudios.pwp.warfare.client;

import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Сверка точек входа отделок с установленным TaCZ — один раз при старте клиента. Миксины отделок стоят с
 * {@code require = 0}: после обновления TaCZ игра запускается, но отделки молча пропадают. Здесь это становится
 * одной понятной строкой в логе: какая точка входа исчезла и что перестанет работать.
 *
 * <p>Проверяется наличие методов, в которые целятся {@code TaczGunFinishMixin} (лямбды рендера ствола — по сигнатуре,
 * номер лямбды не важен) и {@code TaczCubeTintMixin} ({@code compile} кубиков). Что миксин кубиков действительно
 * работает, дополнительно видно в кадре — {@link GunFinishRender#tintBroken()}.
 */
@OnlyIn(Dist.CLIENT)
public final class GunFinishHooks {
    private static final Logger LOG = LoggerFactory.getLogger(GunFinishHooks.class);

    private static final String WORLD_DESC = "(Lnet/minecraft/world/item/ItemDisplayContext;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II"
            + "Lnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V";
    private static final String FIRST_DESC = "(Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/client/player/LocalPlayer;FLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/world/item/ItemDisplayContext;ILnet/minecraft/client/renderer/MultiBufferSource;"
            + "Lcom/tacz/guns/client/resource/GunDisplayInstance;)V";
    private static final String COMPILE_DESC =
            "(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V";

    private static List<String> missing;

    private GunFinishHooks() {}

    /** Чего не хватает в установленном TaCZ (пусто — всё на месте). Считается один раз. */
    public static synchronized List<String> missing() {
        if (missing != null) return missing;
        List<String> out = new ArrayList<>();
        try {
            if (!has(GunItemRendererWrapper.class, "lambda$renderByItem$", WORLD_DESC))
                out.add("рендер ствола в мире и в руках других (GunItemRendererWrapper.renderByItem)");
            if (!has(GunItemRendererWrapper.class, "lambda$renderFirstPerson$", FIRST_DESC))
                out.add("рендер ствола от первого лица (GunItemRendererWrapper.renderFirstPerson)");
            if (!has(BedrockCubeBox.class, "compile", COMPILE_DESC)
                    || !has(BedrockCubePerFace.class, "compile", COMPILE_DESC))
                out.add("цвет кубиков модели (BedrockCube.compile) — нужен анимированным отделкам");
        } catch (LinkageError | RuntimeException e) {
            out.add("классы рендера TaCZ не найдены: " + e);
        }
        missing = List.copyOf(out);
        return missing;
    }

    /** Строка в лог: всё на месте (info) или что сломано (warn). */
    public static void report() {
        List<String> m = missing();
        if (m.isEmpty()) LOG.info("Отделки стволов: точки входа в рендер TaCZ на месте");
        else
            LOG.warn(
                    "Отделки стволов: TaCZ изменился, не найдено — {}. Стволы рисуются родными там, где точки входа"
                            + " нет; сверить TaczGunFinishMixin/TaczCubeTintMixin (AGENTS.md, docs/WEAPON_SKINS.md).",
                    String.join("; ", m));
    }

    private static boolean has(Class<?> owner, String namePrefix, String desc) {
        for (Method m : owner.getDeclaredMethods())
            if (m.getName().startsWith(namePrefix) && descriptor(m).equals(desc)) return true;
        return false;
    }

    private static String descriptor(Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : m.getParameterTypes()) sb.append(p.descriptorString());
        return sb.append(')').append(m.getReturnType().descriptorString()).toString();
    }
}

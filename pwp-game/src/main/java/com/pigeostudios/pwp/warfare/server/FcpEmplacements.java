package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.AGSConstructionBlock;
import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlock;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlock;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.build.Structure;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pwp.api.util.LogOnce;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Установки Frontline Combat Pack как постройки лидера отряда: АГС-17 ({@code fcp:empl_ags17}), «Корнет»
 * ({@code fcp:empl_kornet}) и ДШК ({@code fcp:empl_dshk}). Это сущности-машины SBW, которые заводит сам мод FCP, а
 * не оружие китов: у FCP нет compile-зависимости (как у РЭБ), тип берётся из реестра по id, а мод может отсутствовать
 * ({@link #available()}) — тогда постройки не показываются и не ставятся.
 *
 * <p>Каркас — блок M2/АГС/ТОУ-стройки с флагом {@link #FCP}: у него свой зелёный/красный макет в форме модели
 * установки ({@code tools/generate_emplacement_blueprints.py}), общий ход стройки лопатой не менялся. Готовая
 * установка помечается {@link Emplacements#tag}: разбор лопатой, возврат половины цены, очки стройки. Как в Squad,
 * достроенная установка пуста — заряжает боец (боеприпасы — у ФОБа, раздел «Станковое оружие»).
 */
public final class FcpEmplacements {
    private static final Logger LOG = LoggerFactory.getLogger(FcpEmplacements.class);

    /** modid мода Frontline Combat Pack. */
    public static final String MOD_ID = "fcp";

    /** Флаг блок-стейта каркаса: true — каркас установки FCP (модель-макет и спавн из FCP, а не из SBW/PWP). */
    public static final BooleanProperty FCP = BooleanProperty.create("fcp");

    /** Вид установки: каталог стройки, id сущности FCP и метка {@link Emplacements#tag}. */
    public enum Kind {
        AGS(Structure.FCP_AGS, "empl_ags17"),
        ATGM(Structure.FCP_ATGM, "empl_kornet"),
        MG(Structure.FCP_MG, "empl_dshk");

        public final Structure structure;
        public final String entityPath;

        Kind(Structure structure, String entityPath) {
            this.structure = structure;
            this.entityPath = entityPath;
        }

        public ResourceLocation entityId() {
            return new ResourceLocation(MOD_ID, entityPath);
        }
    }

    private FcpEmplacements() {}

    /** Мод FCP загружен (и клиентом, и сервером — набор модов одинаковый). */
    public static boolean available() {
        return ModList.get().isLoaded(MOD_ID);
    }

    /** Установка FCP по постройке каталога; null — это не установка FCP. */
    public static Kind of(Structure s) {
        if (s == null) return null;
        for (Kind k : Kind.values()) if (k.structure == s) return k;
        return null;
    }

    /**
     * Установка FCP, которая заменяет прежнюю оружейную постройку: M2 -> ДШК, АГС-30 -> АГС-17, ТОУ -> «Корнет».
     * Миномёт, РЭБ и мини-РЭБ не заменяются (null).
     */
    public static Kind replacement(Structure old) {
        if (old == null) return null;
        return switch (old) {
            case M2 -> Kind.MG;
            case AGS -> Kind.AGS;
            case TOW -> Kind.ATGM;
            default -> null;
        };
    }

    /**
     * Прежняя постройка заменена: пока мод FCP на месте, её не показывают в радиалке и не ставят (без мода — старая
     * работает как раньше). Уже построенные старые установки и их код остаются.
     */
    public static boolean isReplaced(Structure old) {
        return replacement(old) != null && available();
    }

    /** Цена установки FCP (материалы ФОБа) из конфига. */
    public static int cost(Structure s) {
        return switch (s) {
            case FCP_AGS -> WarfareConfig.FCP_AGS_BUILD_COST.get();
            case FCP_ATGM -> WarfareConfig.FCP_ATGM_BUILD_COST.get();
            case FCP_MG -> WarfareConfig.FCP_MG_BUILD_COST.get();
            default -> s.cost;
        };
    }

    /** Состояние блока-каркаса установки FCP (используют и сервер при постройке, и клиент для призрака). */
    public static BlockState blockState(Kind kind, Direction facing, boolean valid) {
        return switch (kind) {
            case AGS -> ModBlocks.AGS_CONSTRUCTION_BLOCK
                    .get()
                    .defaultBlockState()
                    .setValue(AGSConstructionBlock.FACING, facing)
                    .setValue(AGSConstructionBlock.VALID, valid)
                    .setValue(FCP, true);
            case ATGM -> ModBlocks.TOW_CONSTRUCTION_BLOCK
                    .get()
                    .defaultBlockState()
                    .setValue(TOWConstructionBlock.FACING, facing)
                    .setValue(TOWConstructionBlock.VALID, valid)
                    .setValue(FCP, true);
            case MG -> ModBlocks.M2_CONSTRUCTION_BLOCK
                    .get()
                    .defaultBlockState()
                    .setValue(M2ConstructionBlock.FACING, facing)
                    .setValue(M2ConstructionBlock.VALID, valid)
                    .setValue(FCP, true);
        };
    }

    /** Записать команду строителя в блок-сущность только что поставленного каркаса. */
    public static void setTeam(ServerLevel level, BlockPos pos, String team) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof AGSConstructionBlockEntity b) b.setTeam(team);
        else if (be instanceof TOWConstructionBlockEntity b) b.setTeam(team);
        else if (be instanceof M2ConstructionBlockEntity b) b.setTeam(team);
    }

    /** Рыскание сущности по направлению каркаса: макет facing=north — это сущность с yaw 180. */
    public static float yaw(Direction facing) {
        return switch (facing) {
            case NORTH -> 180.0F;
            case SOUTH -> 0.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            default -> 0.0F;
        };
    }

    /**
     * Завершить стройку: создать установку FCP на месте каркаса. Блок каркаса убирает вызывающий. false — тип сущности
     * не найден (мод FCP убрали после постановки каркаса), игроку уйдёт обычное «не удалось».
     */
    public static boolean spawn(ServerLevel level, BlockPos pos, Direction facing, String team, Kind kind) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(kind.entityId());
        if (type == null || !ForgeRegistries.ENTITY_TYPES.containsKey(kind.entityId())) {
            LogOnce.warn(LOG, "fcp-missing-" + kind.entityPath, "Нет типа сущности " + kind.entityId(), null);
            return false;
        }
        Entity e = type.create(level);
        if (e == null) {
            LogOnce.warn(LOG, "fcp-create-" + kind.entityPath, "Не создалась сущность " + kind.entityId(), null);
            return false;
        }
        float yaw = yaw(facing);
        e.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        e.setYRot(yaw);
        e.yRotO = yaw;
        setBodyYaw(e, yaw);
        Emplacements.tag(e, team, kind.structure.name(), cost(kind.structure));
        com.pigeostudios.pwp.warfare.stats.BuildCredit.completedAs(level, pos, e); // очки стройки (этап 4)
        level.addFreshEntity(e);
        return true;
    }

    /** У установок на треноге (АГС-17) корпус поворачивается отдельно от башни: {@code setBodyYaw(float)}. */
    private static void setBodyYaw(Entity e, float yaw) {
        try {
            e.getClass().getMethod("setBodyYaw", float.class).invoke(e, yaw);
        } catch (NoSuchMethodException ignored) {
            // у других установок корпуса нет — достаточно рыскания сущности
            return;
        } catch (ReflectiveOperationException ex) {
            LogOnce.warn(LOG, "fcp-bodyyaw", "setBodyYaw у " + e.getClass().getName() + " не сработал", ex);
        }
    }
}

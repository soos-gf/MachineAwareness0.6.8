package dev.machineawareness.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Поиск точки, на которой можно стоять, рядом с заданной колонкой (x, z). */
public final class Standable {
    private Standable() {
    }

    /** Широкий поиск (завал, перекрытие допустимы): для точки сигнала. */
    public static BlockPos find(ServerLevel level, int x, int hintY, int z) {
        return findRoad(level, x, hintY, z, 6, 10, false);
    }

    /**
     * Узкий поиск для патруля по улицам: пол в окне [hintY-down, hintY+up] с двумя свободными блоками над ним.
     * Сверху вниз берётся первая подходящая клетка. При requireSky клетка должна быть под открытым небом:
     * внутри зданий, под перекрытиями и на этажах неба не видно, поэтому патруль не заводит мехов в дома.
     *
     * @return позиция ног или null (чанк не загружен или подходящей точки нет)
     */
    public static BlockPos findRoad(ServerLevel level, int x, int hintY, int z, int up, int down, boolean requireSky) {
        if (!level.hasChunkAt(new BlockPos(x, hintY, z))) return null;
        int top = Math.min(level.getMaxBuildHeight() - 3, hintY + up);
        int bottom = Math.max(level.getMinBuildHeight() + 1, hintY - down);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = top; y >= bottom; y--) {
            p.set(x, y, z);
            if (!passable(level, p)) continue;
            p.set(x, y + 1, z);
            if (!passable(level, p)) continue;
            p.set(x, y - 1, z);
            if (!level.getBlockState(p).isFaceSturdy(level, p, Direction.UP)) continue;
            BlockPos feet = new BlockPos(x, y, z);
            if (requireSky && !level.canSeeSky(feet)) continue;
            return feet;
        }
        return null;
    }

    private static boolean passable(Level level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }
}

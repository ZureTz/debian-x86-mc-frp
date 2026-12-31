package net.minecraft.core;

public enum Direction {
    DOWN(Axis.Y),
    UP(Axis.Y),
    NORTH(Axis.Z),
    SOUTH(Axis.Z),
    WEST(Axis.X),
    EAST(Axis.X);

    private final Axis axis;

    Direction(Axis axis) {
        this.axis = axis;
    }

    public Axis getAxis() {
        return this.axis;
    }

    public Direction getOpposite() {
        return switch (this) {
            case DOWN -> UP;
            case UP -> DOWN;
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case WEST -> EAST;
            case EAST -> WEST;
        };
    }

    public enum Axis {
        X(true),
        Y(false),
        Z(true);

        private final boolean horizontal;

        Axis(boolean horizontal) {
            this.horizontal = horizontal;
        }

        public boolean isHorizontal() {
            return this.horizontal;
        }
    }
}

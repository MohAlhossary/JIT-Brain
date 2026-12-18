package io.github.wicrobotics.jitbrain.plan;

/**
 * One rule about when a step may start.
 *
 * Order rules ({@link After}, {@link With}, {@link AtTime}) say when the step's turn comes.
 * Condition rules ({@link AtLocation}, {@link When}) are then waited for, for at most
 * {@code wait-at-most}.
 */
public abstract class Constraint {
    /** Line in the script, for messages. */
    public final int line;
    /** True for rules the reader added by itself: the default order and "inside a block". */
    public final boolean implicit;

    Constraint(int line, boolean implicit) {
        this.line = line;
        this.implicit = implicit;
    }

    /** True for order rules, false for condition rules. */
    public abstract boolean isOrder();

    /** {@code start-after}: the other step has finished, plus an optional delay. Also stores {@code before}. */
    public static final class After extends Constraint {
        public final Step step;
        public final double delay;

        public After(Step step, double delay, int line, boolean implicit) {
            super(line, implicit);
            this.step = step;
            this.delay = delay;
        }

        @Override public boolean isOrder() { return true; }
    }

    /** {@code start-with}: the other step has started, plus an optional delay. */
    public static final class With extends Constraint {
        public final Step step;
        public final double delay;

        public With(Step step, double delay, int line, boolean implicit) {
            super(line, implicit);
            this.step = step;
            this.delay = delay;
        }

        @Override public boolean isOrder() { return true; }
    }

    /** {@code at-time}: not earlier than this many seconds after PLAY. */
    public static final class AtTime extends Constraint {
        public final double seconds;

        public AtTime(double seconds, int line) {
            super(line, false);
            this.seconds = seconds;
        }

        @Override public boolean isOrder() { return true; }
    }

    /** {@code at-location}: a point along a path, or a place on the field. */
    public static final class AtLocation extends Constraint {
        /** Path name, or null when this is a field position. */
        public final String path;
        /** 0..1 along {@link #path}. */
        public final double progress;
        public final double x;
        public final double y;
        /** Inches: how close to (x, y) counts as being there. */
        public final double within;

        public AtLocation(String path, double progress, int line) {
            super(line, false);
            this.path = path;
            this.progress = progress;
            this.x = 0;
            this.y = 0;
            this.within = 0;
        }

        public AtLocation(double x, double y, double within, int line) {
            super(line, false);
            this.path = null;
            this.progress = 0;
            this.x = x;
            this.y = y;
            this.within = within;
        }

        @Override public boolean isOrder() { return false; }
    }

    /** {@code when}: a condition named in the mapping file is true (or false, with {@code not}). */
    public static final class When extends Constraint {
        public final String condition;
        public final boolean negate;

        public When(String condition, boolean negate, int line) {
            super(line, false);
            this.condition = condition;
            this.negate = negate;
        }

        @Override public boolean isOrder() { return false; }
    }
}

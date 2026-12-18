package io.github.wicrobotics.jitbrain.plan;

import java.util.Collections;
import java.util.List;

import io.github.wicrobotics.jitbrain.geometry.Point;

/** How the robot's heading changes while it drives a path. */
public final class HeadingSpec {
    public enum Kind {
        /** Face along the path. */
        TANGENT,
        /** Keep one heading ({@link #from}). */
        CONSTANT,
        /** Turn evenly from {@link #from} to {@link #to}. */
        LINEAR,
        /** Keep facing a field point ({@link #target}). */
        FACING,
        /** Different rules on different parts of the path ({@link #pieces}). */
        PIECEWISE
    }

    /** One part of a piecewise heading: use {@link #heading} until path progress {@link #until} (0..1). */
    public static final class Piece {
        public final double until;
        public final HeadingSpec heading;

        public Piece(double until, HeadingSpec heading) {
            this.until = until;
            this.heading = heading;
        }
    }

    public final Kind kind;
    /** Degrees. */
    public final double from;
    /** Degrees. */
    public final double to;
    public final Point target;
    /** Face the opposite way (drive backwards along a tangent, or face away from a point). */
    public final boolean reverse;
    public final List<Piece> pieces;

    private HeadingSpec(Kind kind, double from, double to, Point target, boolean reverse, List<Piece> pieces) {
        this.kind = kind;
        this.from = from;
        this.to = to;
        this.target = target;
        this.reverse = reverse;
        this.pieces = pieces == null ? Collections.<Piece>emptyList() : Collections.unmodifiableList(pieces);
    }

    public static HeadingSpec tangent(boolean reverse) {
        return new HeadingSpec(Kind.TANGENT, 0, 0, null, reverse, null);
    }

    public static HeadingSpec constant(double degrees) {
        return new HeadingSpec(Kind.CONSTANT, degrees, degrees, null, false, null);
    }

    public static HeadingSpec linear(double from, double to, boolean reverse) {
        return new HeadingSpec(Kind.LINEAR, from, to, null, reverse, null);
    }

    public static HeadingSpec facing(Point target, boolean reverse) {
        return new HeadingSpec(Kind.FACING, 0, 0, target, reverse, null);
    }

    public static HeadingSpec piecewise(List<Piece> pieces) {
        return new HeadingSpec(Kind.PIECEWISE, 0, 0, null, false, pieces);
    }
}

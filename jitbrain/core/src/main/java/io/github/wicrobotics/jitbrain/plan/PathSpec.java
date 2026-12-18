package io.github.wicrobotics.jitbrain.plan;

import java.util.Collections;
import java.util.List;

import io.github.wicrobotics.jitbrain.geometry.Point;

/**
 * One named path from the {@code paths:} section.
 * A simple path is a line or curve to {@link #to}. A compound path is several of those driven as one
 * ({@link #segments}).
 */
public final class PathSpec {
    public final String name;
    public final int line;
    /** Where the path begins, or null to begin wherever the robot is (or where the previous segment ended). */
    public final Point from;
    /** Where the path ends. For a compound path, the end of its last segment. */
    public final Point to;
    /** Bezier control points between start and end. Empty for a straight line. */
    public final List<Point> curve;
    /** Points the path must pass through, instead of control points. */
    public final List<Point> through;
    /** Null for a compound path whose segments each carry their own heading. */
    public final HeadingSpec heading;
    /** The parts of a compound path, otherwise empty. */
    public final List<PathSpec> segments;

    public PathSpec(String name, int line, Point from, Point to, List<Point> curve, List<Point> through,
                    HeadingSpec heading, List<PathSpec> segments) {
        this.name = name;
        this.line = line;
        this.from = from;
        this.to = to;
        this.curve = immutable(curve);
        this.through = immutable(through);
        this.heading = heading;
        this.segments = immutable(segments);
    }

    public boolean isCompound() {
        return !segments.isEmpty();
    }

    /** The same path beginning at {@code start} (used when {@code from} was left out). */
    public PathSpec startingAt(Point start) {
        return new PathSpec(name, line, start, to, curve, through, heading, segments);
    }

    private static <T> List<T> immutable(List<T> list) {
        return list == null ? Collections.<T>emptyList() : Collections.unmodifiableList(list);
    }
}

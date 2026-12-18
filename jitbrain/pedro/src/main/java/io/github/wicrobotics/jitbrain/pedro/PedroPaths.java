package io.github.wicrobotics.jitbrain.pedro;

import com.pedropathing.api.Paths;
import com.pedropathing.math.Vector2D;
import com.pedropathing.paths.Path;
import com.pedropathing.paths.interpolator.Interpolator;
import com.pedropathing.paths.interpolator.PiecewiseInterpolator;

import java.util.ArrayList;
import java.util.List;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;

/**
 * Builds Pedro Pathing paths from JIT Brain paths. The result is what the Visualizer's own
 * "export code" would have written for the same drawing.
 *
 * JIT Brain measures angles in degrees; Pedro Pathing in radians. This class is where they meet.
 */
public final class PedroPaths {
    private PedroPaths() {
    }

    /** The Pedro path for a JIT Brain path, starting where the geometry starts. */
    public static Path path(PathGeometry geometry) {
        PathSpec spec = geometry.spec();
        if (!spec.isCompound()) return withHeading(curve(spec, geometry.start()), spec.heading);

        // Several lines and curves driven as one. A heading on the whole path overrides the parts'.
        List<Path> parts = new ArrayList<>();
        Point at = geometry.start();
        for (PathSpec segment : spec.segments) {
            Path part = curve(segment, at);
            parts.add(spec.heading == null ? withHeading(part, segment.heading) : part);
            at = segment.to;
        }
        Path whole = Paths.path(parts.toArray(new Path[0]));
        return spec.heading == null ? whole : withHeading(whole, spec.heading);
    }

    public static com.pedropathing.math.Pose toPedro(Pose pose) {
        return new com.pedropathing.math.Pose(pose.x, pose.y, Math.toRadians(pose.heading));
    }

    public static Pose fromPedro(com.pedropathing.math.Pose pose) {
        return new Pose(pose.x(), pose.y(), Math.toDegrees(pose.heading()));
    }

    private static Path curve(PathSpec spec, Point from) {
        if (!spec.through.isEmpty()) {
            List<com.pedropathing.math.Pose> poses = new ArrayList<>();
            poses.add(new com.pedropathing.math.Pose(from.x, from.y));
            for (Point p : spec.through) poses.add(new com.pedropathing.math.Pose(p.x, p.y));
            poses.add(new com.pedropathing.math.Pose(spec.to.x, spec.to.y));
            return Paths.through(poses.toArray(new com.pedropathing.math.Pose[0]));
        }
        if (spec.curve.isEmpty()) return Paths.line(vector(from), vector(spec.to));
        List<Vector2D> points = new ArrayList<>();
        points.add(vector(from));
        for (Point p : spec.curve) points.add(vector(p));
        points.add(vector(spec.to));
        return Paths.curve(points.toArray(new Vector2D[0]));
    }

    private static Path withHeading(Path path, HeadingSpec heading) {
        return path.heading(interpolator(heading == null ? HeadingSpec.tangent(false) : heading));
    }

    private static Interpolator interpolator(HeadingSpec h) {
        Interpolator result;
        switch (h.kind) {
            case CONSTANT:
                return Interpolator.constant(Math.toRadians(h.from));
            case LINEAR:
                result = Interpolator.linear(Math.toRadians(h.from), Math.toRadians(h.to));
                break;
            case FACING:
                result = Interpolator.facingPoint(vector(h.target));
                break;
            case PIECEWISE: {
                PiecewiseInterpolator pieces = Interpolator.piecewise();
                for (HeadingSpec.Piece piece : h.pieces) pieces.until(piece.until, interpolator(piece.heading));
                return pieces;
            }
            default:
                result = Interpolator.tangent;
        }
        return h.reverse ? result.reverse() : result;
    }

    private static Vector2D vector(Point p) {
        return Vector2D.cartesian(p.x, p.y);
    }
}

package io.github.wicrobotics.jitbrain.geometry;

import java.util.ArrayList;
import java.util.List;

import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;

/**
 * The shape of one path as plain maths: where the robot should be, and which way it should face,
 * at any fraction of the way along it.
 *
 * A drive adapter that wraps a path-following library (Pedro Pathing, for example) only needs
 * {@link #spec()} and {@link #start()}, and builds that library's own path from them. A follower
 * with no such library can use {@link #pointAt}, {@link #tangentAt} and {@link #headingAt} directly.
 *
 * "Progress" here always means distance travelled divided by total distance: 0 at the start, 1 at
 * the end.
 */
public final class PathGeometry {
    private static final int SAMPLES_PER_PIECE = 64;

    /** One line or curve: a Bezier curve given by its control polygon. */
    private static final class Piece {
        final Point[] control;
        /** Which line or curve of the script this piece belongs to (a through-curve has several pieces). */
        final int segment;
        /** Arc length from the piece's start to sample i. */
        final double[] lengthAt = new double[SAMPLES_PER_PIECE + 1];
        double length;

        Piece(List<Point> polygon, int segment) {
            this.control = polygon.toArray(new Point[0]);
            this.segment = segment;
            Point previous = bezier(0);
            for (int i = 1; i <= SAMPLES_PER_PIECE; i++) {
                Point p = bezier((double) i / SAMPLES_PER_PIECE);
                length += previous.distanceTo(p);
                lengthAt[i] = length;
                previous = p;
            }
        }

        /** De Casteljau's algorithm: the point at curve parameter t. */
        Point bezier(double t) {
            double[] x = new double[control.length];
            double[] y = new double[control.length];
            for (int i = 0; i < control.length; i++) {
                x[i] = control[i].x;
                y[i] = control[i].y;
            }
            for (int n = control.length - 1; n > 0; n--) {
                for (int i = 0; i < n; i++) {
                    x[i] += (x[i + 1] - x[i]) * t;
                    y[i] += (y[i + 1] - y[i]) * t;
                }
            }
            return new Point(x[0], y[0]);
        }

        /** The curve parameter t at which the given distance along the piece has been covered. */
        double parameterAt(double distance) {
            if (distance <= 0 || length == 0) return 0;
            if (distance >= length) return 1;
            int low = 0;
            int high = SAMPLES_PER_PIECE;
            while (high - low > 1) {
                int mid = (low + high) / 2;
                if (lengthAt[mid] < distance) low = mid;
                else high = mid;
            }
            double span = lengthAt[high] - lengthAt[low];
            double within = span == 0 ? 0 : (distance - lengthAt[low]) / span;
            return (low + within) / SAMPLES_PER_PIECE;
        }

        /** Direction of travel at curve parameter t, in degrees. */
        double tangent(double t) {
            double step = 1e-4;
            Point a = bezier(Math.max(0, t - step));
            Point b = bezier(Math.min(1, t + step));
            return Math.toDegrees(Math.atan2(b.y - a.y, b.x - a.x));
        }
    }

    private final PathSpec spec;
    private final Point start;
    private final List<Piece> pieces = new ArrayList<>();
    /** The heading rule of each line or curve, in driving order. */
    private final List<HeadingSpec> segmentHeadings = new ArrayList<>();
    /** One rule for the whole path, or null when each line or curve has its own. */
    private final HeadingSpec wholeHeading;
    private final double length;
    private static final int NEAR_SAMPLES = 400;
    private Point[] nearSamples;

    private PathGeometry(PathSpec spec, Point start) {
        this.spec = spec;
        this.start = start;
        this.wholeHeading = spec.heading;
        addPieces(spec, start);
        double total = 0;
        for (Piece p : pieces) total += p.length;
        this.length = total;
    }

    /**
     * @param robot where the robot is now; used as the start when the path has no {@code from}
     */
    public static PathGeometry of(PathSpec spec, Point robot) {
        return new PathGeometry(spec, spec.from != null ? spec.from : robot);
    }

    private Point addPieces(PathSpec path, Point from) {
        if (path.isCompound()) {
            Point at = from;
            for (PathSpec segment : path.segments) at = addPieces(segment, at);
            return at;
        }
        int segment = segmentHeadings.size();
        segmentHeadings.add(path.heading != null ? path.heading : HeadingSpec.tangent(false));
        List<Point> polygon = new ArrayList<>();
        polygon.add(from);
        if (!path.through.isEmpty()) {
            List<Point> knots = new ArrayList<>();
            knots.add(from);
            knots.addAll(path.through);
            knots.add(path.to);
            pieces.add(new Piece(through(knots), segment));
            return path.to;
        }
        polygon.addAll(path.curve);
        polygon.add(path.to);
        pieces.add(new Piece(polygon, segment));
        return path.to;
    }

    /**
     * The control points of the one Bezier curve that passes through all the given points, reaching
     * them at evenly spaced curve parameters. This is how Pedro Pathing shapes a curve "through"
     * points, so a path drawn that way in the Visualizer is the same path here.
     */
    static List<Point> through(List<Point> points) {
        int n = points.size();
        // Row i says: the curve at parameter i / (n - 1) equals point i. Columns are the Bernstein weights.
        double[][] a = new double[n][n + 2];
        for (int i = 0; i < n; i++) {
            double t = (double) i / (n - 1);
            double binomial = 1;
            for (int j = 0; j < n; j++) {
                a[i][j] = binomial * Math.pow(t, j) * Math.pow(1 - t, n - 1 - j);
                binomial = binomial * (n - 1 - j) / (j + 1);
            }
            a[i][n] = points.get(i).x;
            a[i][n + 1] = points.get(i).y;
        }
        // Gauss-Jordan elimination with pivoting.
        for (int column = 0; column < n; column++) {
            int pivot = column;
            for (int row = column + 1; row < n; row++) {
                if (Math.abs(a[row][column]) > Math.abs(a[pivot][column])) pivot = row;
            }
            double[] swap = a[column];
            a[column] = a[pivot];
            a[pivot] = swap;
            for (int row = 0; row < n; row++) {
                if (row == column) continue;
                double factor = a[row][column] / a[column][column];
                for (int k = column; k < n + 2; k++) a[row][k] -= factor * a[column][k];
            }
        }
        List<Point> control = new ArrayList<>();
        for (int i = 0; i < n; i++) control.add(new Point(a[i][n] / a[i][i], a[i][n + 1] / a[i][i]));
        // The ends are exact by definition; keep them free of rounding.
        control.set(0, points.get(0));
        control.set(n - 1, points.get(n - 1));
        return control;
    }

    public PathSpec spec() {
        return spec;
    }

    public Point start() {
        return start;
    }

    public Point end() {
        return spec.to;
    }

    /** Total distance, in inches. */
    public double length() {
        return length;
    }

    /**
     * How far along the path a robot at {@code robot} is: the progress of the nearest point of the
     * path that is not behind {@code atLeast}. Pass the previous answer as {@code atLeast} (0 at
     * first) so the result never goes backwards, and so a path that crosses itself is not confused.
     */
    public double progressNear(Point robot, double atLeast) {
        if (nearSamples == null) {
            nearSamples = new Point[NEAR_SAMPLES + 1];
            for (int i = 0; i <= NEAR_SAMPLES; i++) nearSamples[i] = pointAt((double) i / NEAR_SAMPLES);
        }
        int first = (int) Math.floor(Math.max(0, Math.min(1, atLeast)) * NEAR_SAMPLES);
        int last = Math.min(NEAR_SAMPLES, first + NEAR_SAMPLES / 4);   // look at most a quarter of the path ahead
        int best = first;
        double bestDistance = Double.MAX_VALUE;
        for (int i = first; i <= last; i++) {
            double d = nearSamples[i].distanceTo(robot);
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        return Math.max(atLeast, (double) best / NEAR_SAMPLES);
    }

    /** Where the robot should be at this progress (0..1). */
    public Point pointAt(double progress) {
        double[] at = locate(progress);
        Piece piece = pieces.get((int) at[0]);
        return piece.bezier(piece.parameterAt(at[1]));
    }

    /** The direction of travel at this progress, in degrees. */
    public double tangentAt(double progress) {
        double[] at = locate(progress);
        Piece piece = pieces.get((int) at[0]);
        return piece.tangent(piece.parameterAt(at[1]));
    }

    /** The heading the robot should have at this progress, in degrees. */
    public double headingAt(double progress) {
        progress = Math.max(0, Math.min(1, progress));
        if (wholeHeading != null) return heading(wholeHeading, progress, progress);

        // A compound path without a heading of its own: each line or curve follows its own rule.
        int segment = pieces.get((int) locate(progress)[0]).segment;
        double before = 0;
        double within = 0;
        for (Piece piece : pieces) {
            if (piece.segment < segment) before += piece.length;
            else if (piece.segment == segment) within += piece.length;
        }
        double local = within == 0 ? 1 : (progress * length - before) / within;
        return heading(segmentHeadings.get(segment), Math.max(0, Math.min(1, local)), progress);
    }

    /**
     * @param local progress within the stretch the heading rule covers
     * @param overall progress along the whole path, for looking up position and direction
     */
    private double heading(HeadingSpec h, double local, double overall) {
        switch (h.kind) {
            case CONSTANT:
                return h.from;
            case LINEAR: {
                double value = h.from + Pose.turn(h.from, h.to) * local;
                return h.reverse ? value + 180 : value;
            }
            case FACING: {
                Point p = pointAt(overall);
                double value = Math.toDegrees(Math.atan2(h.target.y - p.y, h.target.x - p.x));
                return h.reverse ? value + 180 : value;
            }
            case PIECEWISE: {
                double from = 0;
                for (HeadingSpec.Piece piece : h.pieces) {
                    if (local <= piece.until || piece == h.pieces.get(h.pieces.size() - 1)) {
                        double span = piece.until - from;
                        return heading(piece.heading, span <= 0 ? 1 : (local - from) / span, overall);
                    }
                    from = piece.until;
                }
                return tangentAt(overall);
            }
            default: {
                double value = tangentAt(overall);
                return h.reverse ? value + 180 : value;
            }
        }
    }

    /** {piece index, distance into that piece} for a progress along the whole path. */
    private double[] locate(double progress) {
        double distance = Math.max(0, Math.min(1, progress)) * length;
        for (int i = 0; i < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            if (distance <= piece.length || i == pieces.size() - 1) {
                return new double[]{i, Math.min(distance, piece.length)};
            }
            distance -= piece.length;
        }
        return new double[]{0, 0};
    }
}

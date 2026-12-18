package io.github.wicrobotics.jitbrain.geometry;

/** A position on the field plus the direction the robot faces, in inches and degrees. */
public final class Pose {
    public final double x;
    public final double y;
    /** Degrees, counter-clockwise positive, 0 along the +x axis (Pedro Pathing convention). */
    public final double heading;

    public Pose(double x, double y, double heading) {
        this.x = x;
        this.y = y;
        this.heading = heading;
    }

    public Point point() {
        return new Point(x, y);
    }

    /** The smallest turn, in degrees, that takes heading {@code from} to heading {@code to} (-180..180). */
    public static double turn(double from, double to) {
        double d = (to - from) % 360.0;
        if (d > 180.0) d -= 360.0;
        if (d <= -180.0) d += 360.0;
        return d;
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + heading + "°)";
    }
}

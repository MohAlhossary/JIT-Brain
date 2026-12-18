package sample;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;

/** A drive class shaped like a team's: created from the Mercurial Context. Only compiled, never run. */
public class Drive implements DriveAdapter {
    public Drive(Context ctx) {
    }

    @Override
    public void setStartPose(Pose pose) {
    }

    @Override
    public Pose pose() {
        return new Pose(0, 0, 0);
    }

    @Override
    public void follow(PathGeometry path, boolean holdEnd) {
    }

    @Override
    public boolean isBusy() {
        return false;
    }

    @Override
    public double progress() {
        return 1;
    }

    @Override
    public void hold(Pose pose) {
    }

    @Override
    public void stop() {
    }
}

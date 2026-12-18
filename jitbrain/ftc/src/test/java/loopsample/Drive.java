package loopsample;

import com.qualcomm.robotcore.hardware.HardwareMap;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;
import io.github.wicrobotics.jitbrain.runtime.Periodic;

/** A drive class shaped like a team's without Mercurial: created from the HardwareMap. Only compiled. */
public class Drive implements DriveAdapter, Periodic {
    public Drive(HardwareMap hardwareMap) {
    }

    @Override
    public void update() {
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

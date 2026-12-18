package loopsample;

import com.qualcomm.robotcore.hardware.HardwareMap;

import io.github.wicrobotics.jitbrain.runtime.Periodic;

public class Shooter implements Periodic {
    public Shooter(HardwareMap hardwareMap) {
    }

    @Override
    public void update() {
    }

    public void spinTo(double rpm) {
    }

    public boolean atSpeed() {
        return true;
    }

    public boolean isJammed() {
        return false;
    }

    public void idle() {
    }
}

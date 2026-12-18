package io.github.wicrobotics.jitbrain.mercurial;

import com.qualcomm.robotcore.hardware.CRServo;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.HardwareMap;
import com.qualcomm.robotcore.hardware.Servo;

import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;

/** Finds {@code <servo>}, {@code <motor>} and {@code <crservo>} in the Robot Configuration. */
public final class FtcHardware implements DeviceRegistry.Hardware {
    private final HardwareMap hardwareMap;

    public FtcHardware(HardwareMap hardwareMap) {
        this.hardwareMap = hardwareMap;
    }

    @Override
    public Object get(DeviceDef def) {
        switch (def.kind) {
            case "servo":
                return hardwareMap.get(Servo.class, def.config);
            case "motor":
                return hardwareMap.get(DcMotorEx.class, def.config);
            case "crservo":
                return hardwareMap.get(CRServo.class, def.config);
            default:
                throw new IllegalArgumentException("<" + def.kind + "> is not a kind of hardware JIT Brain knows.");
        }
    }
}

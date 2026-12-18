package io.github.wicrobotics.jitbrain.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.plan.Plan;

/**
 * Runs a plan from a plain loop, with no scheduler library at all. This is the backend for a robot
 * that does not use Mercurial, and the one the desktop tests use with a simulated robot.
 */
public final class LoopBackend implements Backend {
    /** What the loop needs from the program it runs in (an FTC LinearOpMode, a simulator, a test). */
    public interface Host {
        /** Waits until PLAY. @return false when the program was stopped instead */
        boolean waitForStart();

        /** False once the program has been asked to stop. The loop runs until then, also after the last step. */
        boolean isActive();

        /** Called once per loop after the steps have been moved on: update sensors, drive, telemetry. */
        void loop(PlanRun run);
    }

    private final List<Object> services;
    private final DeviceRegistry.Hardware hardware;
    private final ClassLoader loader;
    private final Clock clock;
    private final PlanRun.Log log;
    private final Host host;

    public LoopBackend(List<Object> services, DeviceRegistry.Hardware hardware, ClassLoader loader,
                       Clock clock, PlanRun.Log log, Host host) {
        this.services = services;
        this.hardware = hardware;
        this.loader = loader;
        this.clock = clock;
        this.log = log;
        this.host = host;
    }

    @Override
    public void run(Plan plan, Mapping mapping) {
        DeviceRegistry robot = new DeviceRegistry(mapping, services, hardware, loader);
        PlanRun run = new PlanRun(plan, robot, clock, log);
        if (robot.drive() != null) robot.drive().setStartPose(plan.start);
        run(run, robot.devices(), host);
    }

    /**
     * The loop itself, for a run built some other way (from a {@code Routine}, say).
     *
     * It goes on until the host says stop, also after the last step: a drive that holds its
     * position, or a flywheel under speed control, still needs its {@link Periodic#update} calls.
     *
     * @param devices the robot's devices; those that are {@link Periodic} are updated on every loop
     */
    public static void run(PlanRun run, Collection<?> devices, Host host) {
        List<Periodic> periodic = new ArrayList<>();
        for (Object device : devices) {
            if (device instanceof Periodic && !periodic.contains(device)) periodic.add((Periodic) device);
        }
        if (!host.waitForStart()) return;
        run.begin();
        while (host.isActive()) {
            for (Periodic device : periodic) device.update();
            if (!run.isOver()) run.tick();
            host.loop(run);
        }
        run.abort();
    }
}

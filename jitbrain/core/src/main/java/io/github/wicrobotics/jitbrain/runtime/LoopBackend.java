package io.github.wicrobotics.jitbrain.runtime;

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

        /** False once the program has been asked to stop. */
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
        if (!host.waitForStart()) return;
        run.begin();
        while (host.isActive() && !run.isOver()) {
            run.tick();
            host.loop(run);
        }
        run.abort();
    }
}

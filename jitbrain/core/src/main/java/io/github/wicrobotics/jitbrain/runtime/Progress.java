package io.github.wicrobotics.jitbrain.runtime;

import java.util.Locale;

import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;

/** A run in three short lines, for a driver's display. The same on every backend. */
public final class Progress {
    /** "waiting for PLAY", "3.4 s" or "finished in 12.1 s". */
    public final String time;
    /** The steps running right now, such as "drive, spin", or "-". */
    public final String running;
    /** "4 done, 2 waiting", with skipped and failed steps counted in capitals when there are any. */
    public final String steps;

    private Progress(String time, String running, String steps) {
        this.time = time;
        this.running = running;
        this.steps = steps;
    }

    /** @param finishedAt the run time at which the run was first seen to be over, or a negative number */
    public static Progress of(Plan plan, PlanRun run, double finishedAt) {
        String time = !run.hasBegun() ? "waiting for PLAY"
                : run.isOver() ? String.format(Locale.US, "finished in %.1f s", finishedAt >= 0 ? finishedAt : run.time())
                : String.format(Locale.US, "%.1f s", run.time());
        int done = 0;
        int waiting = 0;
        int skipped = 0;
        int failed = 0;
        StringBuilder now = new StringBuilder();
        for (Step step : plan.steps) {
            if (step.isBlock()) continue;
            switch (run.status(step)) {
                case RUNNING:
                    if (now.length() > 0) now.append(", ");
                    now.append(step.idGiven ? step.id : step.command);
                    break;
                case DONE: done++; break;
                case CUT_SHORT: done++; break;
                case SKIPPED: skipped++; break;
                case FAILED: failed++; break;
                default: waiting++;
            }
        }
        return new Progress(time, now.length() == 0 ? "-" : now.toString(),
                done + " done, " + waiting + " waiting"
                        + (skipped > 0 ? ", " + skipped + " SKIPPED" : "")
                        + (failed > 0 ? ", " + failed + " FAILED" : ""));
    }
}

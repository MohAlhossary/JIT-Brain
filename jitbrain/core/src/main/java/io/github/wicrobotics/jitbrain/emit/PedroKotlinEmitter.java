package io.github.wicrobotics.jitbrain.emit;

/** Writes a plan as Kotlin for a plain FTC LinearOpMode (Pedro Pathing without Mercurial). */
public final class PedroKotlinEmitter extends SourceEmitter {
    /** @param packageName the package of the file to write */
    public PedroKotlinEmitter(String packageName) {
        super(Dialect.KOTLIN, Target.LOOP, packageName);
    }
}

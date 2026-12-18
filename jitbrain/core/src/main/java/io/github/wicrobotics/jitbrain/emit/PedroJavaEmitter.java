package io.github.wicrobotics.jitbrain.emit;

/** Writes a plan as Java for a plain FTC LinearOpMode (Pedro Pathing without Mercurial). */
public final class PedroJavaEmitter extends SourceEmitter {
    /** @param packageName the package of the file to write */
    public PedroJavaEmitter(String packageName) {
        super(Dialect.JAVA, Target.LOOP, packageName);
    }
}

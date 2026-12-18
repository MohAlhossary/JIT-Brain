package io.github.wicrobotics.jitbrain.emit;

/** Writes a plan as Java for a MercurialFTC program. */
public final class MercurialJavaEmitter extends SourceEmitter {
    /** @param packageName the package of the file to write */
    public MercurialJavaEmitter(String packageName) {
        super(Dialect.JAVA, Target.MERCURIAL, packageName);
    }
}
